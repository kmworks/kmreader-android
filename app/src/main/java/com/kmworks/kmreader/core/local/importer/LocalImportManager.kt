package com.kmworks.kmreader.core.local.importer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.core.net.toUri
import androidx.work.workDataOf
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalComicPages
import com.kmworks.kmreader.core.local.content.LocalEpub
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.content.pageCountOf
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalImportJobDao
import com.kmworks.kmreader.core.local.db.LocalImportJobEntity
import com.kmworks.kmreader.core.local.db.LocalImportState
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesSourceEntity
import com.kmworks.kmreader.core.local.db.LocalSourceEntity
import com.kmworks.kmreader.core.local.db.LocalSourceKind
import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.local.reconcile.LocalLibraryReconciler
import com.kmworks.kmreader.core.local.session.LocalInstance
import com.kmworks.kmreader.core.local.storage.LocalStorageLayout
import com.kmworks.kmreader.core.logging.AppLog
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the shelf shows while imports are in flight. */
data class LocalImportProgress(
    val running: Boolean = false,
    val current: String? = null,
    val queued: Int = 0,
    val lastError: String? = null,
)

/** One import's outcome; [transient] failures are retried by WorkManager, the rest are final. */
sealed interface LocalImportOutcome {
    data object Imported : LocalImportOutcome
    data object Duplicate : LocalImportOutcome
    data class Failed(val code: String, val message: String, val transient: Boolean = false) : LocalImportOutcome
}

/**
 * What an external Open-In / share intent turned into.
 *
 * [duplicates] are documents already queued or copying, [unsupported] are files this app does not
 * read. The caller reports the three cases differently, so they cannot be folded into one count.
 */
data class LocalImportRequest(
    val queued: Int = 0,
    val duplicates: Int = 0,
    val unsupported: Int = 0,
)

/**
 * The managed import pipeline.
 *
 * A job row is written before any byte moves, and the file is copied into staging first, hashed while
 * it streams, and only then moved into the managed originals tree. The catalog row is committed last
 * (through [LocalLibraryReconciler]), so a kill at any point leaves either "no row, orphan staging"
 * or "file present, row present" — never a row pointing at bytes that were never written.
 *
 * WorkManager runs the job so an import survives the app being closed; the job row makes the outcome
 * visible (and retryable) after a process death instead of silently losing the file.
 */
@Singleton
class LocalImportManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val jobDao: LocalImportJobDao,
    private val catalog: LocalCatalogDao,
    private val reconciler: LocalLibraryReconciler,
    private val layout: LocalStorageLayout,
    private val pageProvider: LocalPageProvider,
    private val contentChangeBus: ContentChangeBus,
    private val appScope: CoroutineScope,
) {

    private val _progress = MutableStateFlow(LocalImportProgress())
    val progress: StateFlow<LocalImportProgress> = _progress.asStateFlow()

    private val workManager get() = WorkManager.getInstance(context)

    /**
     * Queue one content URI. The URI is read with a persisted read grant so the worker can still open
     * it after the activity that picked it is gone; the grant is released when the job finishes.
     */
    suspend fun enqueue(uri: Uri): String? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = displayName(uri) ?: return@withContext null
        if (LocalBookFormat.mediaTypeFor(name) == null) return@withContext null
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val jobId = UUID.randomUUID().toString()
        val job = LocalImportJobEntity(
            jobId = jobId,
            libraryId = LocalInstance.DEFAULT_LIBRARY_ID,
            sourceUri = uri.toString(),
            displayName = name,
            requestedAtMs = System.currentTimeMillis(),
        )
        jobDao.upsert(job)
        enqueueWork(jobId)
        jobId
    }

    /**
     * Queue the files of an external Open-In / share intent.
     *
     * A share sheet can name the same document more than once, and a second share while the first is
     * still copying is the same request: both are dropped here instead of being imported twice and
     * reported as duplicates afterwards. The caller gets the counts so it can say what happened —
     * "importing" is not the same answer as "that type is not supported".
     */
    suspend fun enqueueAll(uris: List<Uri>): LocalImportRequest = withContext(Dispatchers.IO) {
        val distinct = uris.distinctBy { it.toString() }
        val inFlight = jobDao.recent(IN_FLIGHT_WINDOW)
            .filter { it.state in UNFINISHED_STATES }
            .mapTo(mutableSetOf()) { it.sourceUri }
        var queued = 0
        var duplicates = 0
        var unsupported = 0
        for (uri in distinct) {
            if (uri.toString() in inFlight) {
                duplicates++
                continue
            }
            if (enqueue(uri) != null) queued++ else unsupported++
        }
        LocalImportRequest(queued = queued, duplicates = duplicates, unsupported = unsupported)
    }

    /** Re-queue every job that was interrupted (state persisted, work gone). */
    suspend fun recoverInterrupted(): Int = withContext(Dispatchers.IO) {
        val interrupted = jobDao.jobsInStates(
            listOf(LocalImportState.QUEUED, LocalImportState.COPYING, LocalImportState.VALIDATING, LocalImportState.COMMITTING),
        )
        interrupted.forEach { job -> enqueueWork(job.jobId) }
        interrupted.size
    }

    fun retry(jobId: String) {
        appScope.launch(Dispatchers.IO) {
            val job = jobDao.job(jobId) ?: return@launch
            jobDao.upsert(
                job.copy(
                    state = LocalImportState.QUEUED,
                    attempt = 0,
                    errorCode = null,
                    errorMessage = null,
                    finishedAtMs = null,
                ),
            )
            enqueueWork(jobId)
        }
    }

    private fun enqueueWork(jobId: String) {
        val request = OneTimeWorkRequestBuilder<LocalImportWorker>()
            .setInputData(workDataOf(LocalImportWorker.KEY_JOB_ID to jobId))
            .setConstraints(Constraints.NONE)
            .addTag(LocalImportWorker.TAG)
            .build()
        workManager.enqueueUniqueWork(
            "${LocalImportWorker.TAG}-$jobId",
            ExistingWorkPolicy.KEEP,
            request,
        )
        _progress.value = _progress.value.copy(queued = _progress.value.queued + 1)
    }

    /**
     * Run one job. Returns normally for final outcomes (success, duplicate, unusable file) and throws
     * [IOException] only for failures worth another attempt (the source is temporarily unreadable).
     */
    suspend fun runJob(jobId: String): LocalImportOutcome = withContext(Dispatchers.IO) {
        val job = jobDao.job(jobId) ?: return@withContext LocalImportOutcome.Failed("missing", "Job not found")
        val attempt = job.attempt + 1
        jobDao.upsert(
            job.copy(state = LocalImportState.COPYING, attempt = attempt, startedAtMs = System.currentTimeMillis()),
        )
        _progress.value = LocalImportProgress(running = true, current = job.displayName)
        try {
            val outcome = importOne(job)
            finish(job, outcome)
            outcome
        } catch (cancelled: CancellationException) {
            jobDao.upsert(job.copy(state = LocalImportState.CANCELLED, finishedAtMs = System.currentTimeMillis()))
            throw cancelled
        } catch (error: IOException) {
            // A full disk is not a transient I/O error: retrying would only copy the same bytes again.
            if (LocalStorageBudget.isOutOfSpace(error)) {
                val outcome = LocalImportOutcome.Failed("storage", "The device ran out of free space")
                finish(job.copy(attempt = attempt), outcome)
                return@withContext outcome
            }
            if (attempt >= MAX_ATTEMPTS) {
                finish(job.copy(attempt = attempt), LocalImportOutcome.Failed("io", error.message.orEmpty()))
                LocalImportOutcome.Failed("io", error.message.orEmpty())
            } else {
                jobDao.upsert(job.copy(attempt = attempt, state = LocalImportState.QUEUED))
                throw error
            }
        } catch (error: Exception) {
            AppLog.w(TAG, "import ${job.displayName} failed: ${error.message}")
            finish(job.copy(attempt = attempt), LocalImportOutcome.Failed("error", error.message.orEmpty()))
            LocalImportOutcome.Failed("error", error.message.orEmpty())
        } finally {
            _progress.value = LocalImportProgress()
        }
    }

    private suspend fun importOne(job: LocalImportJobEntity): LocalImportOutcome {
        val libraryId = job.libraryId ?: LocalInstance.DEFAULT_LIBRARY_ID
        // Pre-flight: the whole source is about to be copied into staging, so a device with less room
        // than that copy needs should fail now, not after writing hundreds of megabytes.
        val sourceSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(job.sourceUri.toUri(), "r")?.use { it.length }
        }.getOrNull()?.takeIf { it > 0 }
        if (!LocalStorageBudget.hasRoom(sourceSize, layout.availableBytes())) {
            return LocalImportOutcome.Failed("storage", "Not enough free space for this import")
        }
        val stagingDirectory = layout.createStagingDirectory(job.jobId)
        val staging = File(stagingDirectory, "source")
        val hash = copyToStaging(job.sourceUri.toUri(), staging)
        if (staging.length() <= 0) {
            return LocalImportOutcome.Failed("empty", "The selected file is empty")
        }

        jobDao.upsert(job.copy(state = LocalImportState.VALIDATING, stagingPath = staging.path))
        val mediaType = LocalBookFormat.mediaTypeFor(job.displayName)
            ?: return LocalImportOutcome.Failed("unsupported", "Unsupported file type")

        // Duplicate by content: the same bytes imported twice are the same book, whatever the name.
        if (catalog.fileByFullHash(libraryId, hash) != null) {
            stagingDirectory.deleteRecursively()
            return LocalImportOutcome.Duplicate
        }

        val epub = if (LocalBookFormat.isEpub(mediaType)) LocalEpub.parse(staging) else null
        if (LocalBookFormat.isEpub(mediaType) && epub == null) {
            return LocalImportOutcome.Failed("invalid", "The EPUB package cannot be read")
        }
        // Rights management fails closed: half-reading a protected book would import a book that
        // renders as blank pages and looks like a bug in the reader.
        if (epub?.drmProtected == true) {
            return LocalImportOutcome.Failed("drm", "This EPUB is protected by DRM")
        }
        val pageCount = epub?.pageCount ?: pageCountOf(staging, mediaType)
        if (pageCount <= 0) {
            return LocalImportOutcome.Failed("invalid", "The file has no readable pages")
        }

        val bookId = LocalIds.newBookId()
        val metadata = epub?.toLocalMetadata() ?: ComicInfoParser.parse(staging, mediaType) ?: LocalBookMetadata()
        val stem = job.displayName.substringBeforeLast('.', job.displayName).replace('_', ' ').trim()
        val title = metadata.title.ifBlank { stem }
        // Grouping, in the order the plan fixes it: an EPUB's own series metadata (Calibre
        // `calibre:series` / EPUB 3 collection) first, then ComicInfo's `<Series>` — the only signal a
        // managed archive has, because there is no folder to group by.
        val seriesTitle = metadata.seriesTitle.ifBlank { stem }
        val oneshot = metadata.seriesTitle.isBlank()
        val number = LocalBookNumber.resolve(metadata.number, job.displayName, metadata.seriesTitle.ifBlank { null })
        // A comic EPUB is DIVINA content (page images in the spine), exactly as a server book with
        // `epubDivinaCompatible` opens in the comic reader. One heuristic pass answers both the
        // routing flag and the page list the reader consumes, so neither re-parses the file.
        val comicPages = epub?.let { LocalEpub.comicPages(staging) } ?: emptyList()
        val epubDivinaCompatible = epub?.let { comicPages.isNotEmpty() }
        val now = System.currentTimeMillis()

        jobDao.upsert(job.copy(state = LocalImportState.COMMITTING, stagingPath = staging.path))
        val target = layout.managedOriginalFile(bookId, job.displayName, libraryId)
        target.parentFile?.mkdirs()
        if (!staging.renameTo(target)) {
            staging.copyTo(target, overwrite = true)
            if (!staging.delete()) AppLog.w(TAG, "staging ${staging.path} not deleted after copy")
        }
        val relativePath = layout.relativeOriginalPath(target)
            ?: return LocalImportOutcome.Failed("path", "The imported file left the managed tree")
        val fileSize = target.length()

        // A real series is keyed by its title (that is what makes two volumes the same series); a
        // one-shot is keyed by its book id, so two unrelated files that happen to share a name do not
        // become one series. Either way every local book has a series, like a Komga one-shot does.
        val seriesKey = if (oneshot) "managed:oneshot:$bookId" else "managed:$seriesTitle"
        val seriesId = LocalIds.seriesIdForKey(seriesKey)
        val book = LocalBookEntity(
            bookId = bookId,
            libraryId = libraryId,
            seriesId = seriesId,
            title = title,
            number = number,
            mediaType = mediaType,
            pageCount = pageCount,
            numberSort = number.toFloatOrNull() ?: 0f,
            oneshot = oneshot,
            mediaStatus = "READY",
            epubDivinaCompatible = epubDivinaCompatible,
            comicPagesJson = epub?.let { LocalComicPages.encode(comicPages) },
            createdAtMs = now,
            lastModifiedAtMs = now,
            metadataJson = LocalMetadataCodec.encode(
                metadata.copy(title = title, seriesTitle = seriesTitle, number = number),
            ),
            metadataParserVersion = PARSER_VERSION,
        )
        val file = LocalBookFileEntity(
            libraryId = libraryId,
            locationKey = "managed:$bookId",
            bookId = bookId,
            sourceKind = LocalSourceKind.MANAGED,
            displayPath = relativePath,
            displayName = job.displayName,
            sizeBytes = fileSize,
            lastModifiedMs = now,
            partialHash = hash,
            fullHash = hash,
            metadataParserVersion = PARSER_VERSION,
            recordedAtMs = now,
        )
        reconciler.commitManagedBook(book, file, metadataIndex(bookId, metadata, seriesTitle))
        ensureManagedSource(libraryId, now)
        reconciler.rebuildSeries(libraryId)
        // A new volume can be the first to declare a `<SeriesGroup>` or a `<StoryArc>`.
        reconciler.rebuildLists()
        catalog.upsertSeriesSource(
            LocalSeriesSourceEntity(
                libraryId = libraryId,
                sourceKey = seriesKey,
                seriesId = seriesId,
                sourceKind = if (epub != null) "epub-metadata" else "comicinfo",
                updatedAtMs = now,
            ),
        )
        // Cover is derived, so a failure here must not fail the import: the shelf falls back to the
        // placeholder and the next projection retries it.
        runCatching { pageProvider.coverFile(bookId) }
        stagingDirectory.deleteRecursively()
        // Any open shelf re-reads its page: a new book cannot be patched into a list that never had it.
        contentChangeBus.notify(
            ContentChange.Books(setOf(bookId), ContentChangeKind.Created, libraryId = libraryId),
        )
        return LocalImportOutcome.Imported
    }

    /**
     * Stream one source into staging, hashing as it goes. A source that cannot be opened right now
     * throws [IOException] (retry), because that is usually the provider, not a broken file.
     */
    private fun copyToStaging(uri: Uri, target: File): String {
        target.parentFile?.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open $uri")
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun finish(job: LocalImportJobEntity, outcome: LocalImportOutcome) {
        val now = System.currentTimeMillis()
        val updated = when (outcome) {
            LocalImportOutcome.Imported, LocalImportOutcome.Duplicate -> job.copy(
                state = LocalImportState.COMPLETED,
                errorCode = if (outcome == LocalImportOutcome.Duplicate) "duplicate" else null,
                errorMessage = null,
                finishedAtMs = now,
                stagingPath = null,
            )
            is LocalImportOutcome.Failed -> job.copy(
                state = LocalImportState.FAILED,
                errorCode = outcome.code,
                errorMessage = outcome.message,
                finishedAtMs = now,
            )
        }
        jobDao.upsert(updated)
        // The persisted grant is only needed while the job can still read the source.
        if (outcome !is LocalImportOutcome.Failed || !outcome.transient) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    job.sourceUri.toUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        layout.stagingDirectory(job.jobId).deleteRecursively()
    }

    private suspend fun ensureManagedSource(libraryId: String, now: Long) {
        if (catalog.source(libraryId) != null) return
        catalog.upsertSource(
            LocalSourceEntity(
                libraryId = libraryId,
                kind = LocalSourceKind.MANAGED,
                displayName = context.getString(R.string.local_title),
                createdAtMs = now,
                lastScanAtMs = now,
            ),
        )
    }

    private fun metadataIndex(
        bookId: String,
        metadata: LocalBookMetadata,
        seriesTitle: String,
    ): List<LocalMetadataIndexEntity> {
        fun entry(kind: String, value: String): LocalMetadataIndexEntity? {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return null
            return LocalMetadataIndexEntity(
                bookId = bookId,
                kind = kind,
                value = trimmed,
                normalizedValue = trimmed.lowercase(),
            )
        }
        return buildList {
            entry("title", metadata.title)?.let(::add)
            entry("series", seriesTitle)?.let(::add)
            metadata.writers.forEach { writer -> entry("author", writer)?.let(::add) }
            metadata.genres.forEach { genre -> entry("tag", genre)?.let(::add) }
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private companion object {
        const val TAG = "LocalImport"
        const val MAX_ATTEMPTS = 3

        /** Single source of truth: [LOCAL_METADATA_PARSER_VERSION]. */
        const val PARSER_VERSION = LOCAL_METADATA_PARSER_VERSION

        /**
         * How many recent jobs a share intent checks for the same document. A share re-sent while
         * the first copy is still running is the same request; older rows are history, not in flight.
         */
        const val IN_FLIGHT_WINDOW = 100

        private val UNFINISHED_STATES = listOf(
            LocalImportState.QUEUED,
            LocalImportState.COPYING,
            LocalImportState.VALIDATING,
            LocalImportState.COMMITTING,
        )
    }
}

/** The import's metadata shape, from an EPUB package document. */
internal fun LocalEpub.Package.toLocalMetadata(): LocalBookMetadata = LocalBookMetadata(
    title = title,
    seriesTitle = seriesTitle,
    number = seriesNumber,
    summary = summary,
    writers = authors,
    publisher = publisher,
    // The publication's own direction, so a right-to-left manga EPUB reaches the series metadata
    // (Komga `EpubProvider.getSeriesMetadataFromBook`).
    readingDirection = epubReadingDirection(readingProgression),
)

/** Hilt entry point for the worker (WorkManager is not Hilt-aware in this app). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface LocalImportEntryPoint {
    fun importManager(): LocalImportManager
}

/**
 * Runs one import job. Transient I/O failures are retried by WorkManager; a final outcome is already
 * recorded on the job row, so the worker itself always reports success for it.
 */
class LocalImportWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val manager = EntryPointAccessors
            .fromApplication(applicationContext, LocalImportEntryPoint::class.java)
            .importManager()
        return try {
            val outcome = manager.runJob(jobId)
            if (outcome is LocalImportOutcome.Failed && outcome.transient) Result.retry() else Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLog.w(TAG, "import worker retry: ${error.message}")
            Result.retry()
        }
    }

    companion object {
        const val TAG = "local-import"
        const val KEY_JOB_ID = "job_id"
    }
}
