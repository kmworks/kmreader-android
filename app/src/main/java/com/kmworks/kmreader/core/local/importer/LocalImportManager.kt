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
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.content.pageCountOf
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalImportJobDao
import com.kmworks.kmreader.core.local.db.LocalImportJobEntity
import com.kmworks.kmreader.core.local.db.LocalImportState
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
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

        val pageCount = pageCountOf(staging, mediaType)
        if (pageCount <= 0) {
            return LocalImportOutcome.Failed("invalid", "The file has no readable pages")
        }

        val bookId = LocalIds.newBookId()
        val metadata = ComicInfoParser.parse(staging, mediaType) ?: LocalBookMetadata()
        val stem = job.displayName.substringBeforeLast('.', job.displayName).replace('_', ' ').trim()
        val title = metadata.title.ifBlank { stem }
        val seriesTitle = metadata.seriesTitle.ifBlank { stem }
        val oneshot = metadata.seriesTitle.isBlank()
        val number = metadata.number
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

        val seriesId = LocalIds.seriesIdForKey("managed:$seriesTitle")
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
            createdAtMs = now,
            lastModifiedAtMs = now,
            metadataJson = LocalMetadataCodec.encode(metadata.copy(title = title, seriesTitle = seriesTitle)),
            metadataParserVersion = 1,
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
            metadataParserVersion = 1,
            recordedAtMs = now,
        )
        reconciler.commitManagedBook(book, file, metadataIndex(bookId, metadata, seriesTitle))
        ensureManagedSource(libraryId, now)
        upsertSeries(seriesId, libraryId, seriesTitle, now)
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
                displayName = MANAGED_LIBRARY_NAME,
                createdAtMs = now,
                lastScanAtMs = now,
            ),
        )
    }

    private suspend fun upsertSeries(seriesId: String, libraryId: String, title: String, now: Long) {
        val existing = catalog.series(seriesId)
        val books = catalog.booksForSeries(seriesId)
        val progress = catalog.allProgress()
        val read = books.count { book -> progress.any { it.bookId == book.bookId && it.completed } }
        catalog.upsertSeries(
            LocalSeriesEntity(
                seriesId = seriesId,
                libraryId = libraryId,
                title = title,
                readDirection = existing?.readDirection,
                bookCount = books.size,
                unreadCount = (books.size - read).coerceAtLeast(0),
                createdAtMs = existing?.createdAtMs ?: now,
                lastModifiedAtMs = now,
                metadataJson = existing?.metadataJson ?: "{}",
                metadataParserVersion = 1,
            ),
        )
        catalog.upsertSeriesSource(
            LocalSeriesSourceEntity(
                libraryId = libraryId,
                sourceKey = "managed:$title",
                seriesId = seriesId,
                sourceKind = "comicinfo",
                updatedAtMs = now,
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
        const val MANAGED_LIBRARY_NAME = "On My Device"
    }
}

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
