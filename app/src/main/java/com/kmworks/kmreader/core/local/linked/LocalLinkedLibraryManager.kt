package com.kmworks.kmreader.core.local.linked

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.net.toUri
import android.provider.DocumentsContract
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.content.LocalArchive
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalComicPages
import com.kmworks.kmreader.core.local.content.LocalEpub
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.content.MAX_COMIC_INFO_BYTES
import com.kmworks.kmreader.core.local.content.NaturalOrder
import com.kmworks.kmreader.core.local.content.readBytesCapped
import com.kmworks.kmreader.core.local.importer.LOCAL_METADATA_PARSER_VERSION
import com.kmworks.kmreader.core.local.importer.LocalBookNumber
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesSourceEntity
import com.kmworks.kmreader.core.local.db.LocalSourceEntity
import com.kmworks.kmreader.core.local.db.LocalSourceKind
import com.kmworks.kmreader.core.local.db.LocalSourceScanState
import com.kmworks.kmreader.core.local.importer.ComicInfoParser
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import com.kmworks.kmreader.core.local.reconcile.LocalLibraryReconciler
import com.kmworks.kmreader.core.local.storage.LocalStorageLayout
import com.kmworks.kmreader.core.logging.AppLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Outcome of one folder scan, for the settings page to report. */
data class LocalScanResult(
    val libraryId: String,
    val added: Int = 0,
    val updated: Int = 0,
    val unchanged: Int = 0,
    val removed: Int = 0,
    val skipped: Int = 0,
    val failed: Boolean = false,
    val error: String? = null,
)

/**
 * A linked folder: books the user keeps where they are, read through SAF.
 *
 * The folder is its own library. Its first-level sub-directories are series and nothing deeper is
 * walked, so a folder of folders does not silently become a hundred series; files at the root are
 * one-shots unless their EPUB metadata names a series.
 *
 * A scan never prunes unless it walked the whole tree successfully: a revoked grant, a removed SD
 * card or one unreadable sub-directory is a *failure*, not evidence that the user deleted their
 * books. Originals are never modified or deleted — removing the library removes rows only.
 */
@Singleton
class LocalLinkedLibraryManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: LocalCatalogDao,
    private val reconciler: LocalLibraryReconciler,
    private val pages: LocalPageProvider,
    private val layout: LocalStorageLayout,
    private val contentChangeBus: ContentChangeBus,
) {

    private val _scanning = MutableStateFlow<Set<String>>(emptySet())
    val scanning: StateFlow<Set<String>> = _scanning.asStateFlow()

    /** [SystemClock.elapsedRealtime] of the last automatic foreground pass (0 = never). */
    private var lastForegroundScanAtMs = 0L

    suspend fun sources(): List<LocalSourceEntity> = withContext(Dispatchers.IO) { dao.sources() }

    /** Books currently catalogued under one library (managed shelf or a linked folder). */
    suspend fun bookCount(libraryId: String): Int = withContext(Dispatchers.IO) {
        dao.bookCountForLibrary(libraryId)
    }

    /** Stable id of a folder: the same tree picked twice is the same library, not a second copy. */
    fun libraryIdFor(treeUri: Uri): String = LINKED_PREFIX + LocalIds.shortHash(treeUri.toString())

    /**
     * Adds a folder (or rescans it when it was already added) and returns the scan outcome.
     *
     * The persisted read grant is what lets the catalog outlive the activity that picked the folder;
     * a provider that refuses it still works for this session, and the scan simply fails later with
     * an explicit "grant the folder again" state instead of dropping rows.
     */
    suspend fun addTree(treeUri: Uri): LocalScanResult = withContext(Dispatchers.IO) {
        // A picker that returns a file instead of a folder (some third-party providers do) cannot be
        // walked at all; say so in the user's language instead of letting getTreeDocumentId throw a
        // stack-trace-shaped message that the page would have to show verbatim.
        if (!DocumentsContract.isTreeUri(treeUri)) {
            return@withContext LocalScanResult(
                libraryId = libraryIdFor(treeUri),
                failed = true,
                error = context.getString(R.string.local_libraries_not_a_folder),
            )
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }.onFailure { error ->
            AppLog.w(TAG, "persist grant for $treeUri failed: ${error.message}")
        }
        val libraryId = libraryIdFor(treeUri)
        val existing = dao.source(libraryId)
        val name = existing?.displayName ?: rootDisplayName(treeUri) ?: "Linked folder"
        dao.upsertSource(
            LocalSourceEntity(
                libraryId = libraryId,
                kind = LocalSourceKind.LINKED,
                displayName = name,
                treeUri = treeUri.toString(),
                oneshotLibrary = existing?.oneshotLibrary ?: false,
                createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
                lastScanAtMs = existing?.lastScanAtMs,
                scanState = existing?.scanState ?: LocalSourceScanState.IDLE,
                scanError = existing?.scanError,
            ),
        )
        contentChangeBus.notify(
            ContentChange.Libraries(
                setOf(libraryId),
                if (existing == null) ContentChangeKind.Created else ContentChangeKind.MetadataChanged,
            ),
        )
        scan(libraryId)
    }

    /**
     * Marks a linked folder as a one-shot library — every file is its own book, sub-directories
     * included — or puts it back to folder grouping, and rewrites the rows that already exist.
     *
     * The toggle never re-reads a file: the catalog already knows which directory each file sits in
     * and the series id is derived from it, so a restructure only recomputes ids and the folder
     * source rows. A rescan would re-hash every archive and stage a copy of every EPUB to reach the
     * same answer.
     */
    suspend fun setOneshot(libraryId: String, oneshot: Boolean): LocalScanResult =
        withContext(Dispatchers.IO) {
            val source = dao.source(libraryId)
                ?: return@withContext LocalScanResult(
                    libraryId,
                    failed = true,
                    error = "Unknown library",
                )
            if (source.oneshotLibrary == oneshot) return@withContext LocalScanResult(libraryId)
            dao.upsertSource(source.copy(oneshotLibrary = oneshot))
            val result = restructure(libraryId)
            contentChangeBus.notify(
                ContentChange.Libraries(setOf(libraryId), ContentChangeKind.MetadataChanged),
            )
            result
        }

    /** Recomputes grouping for every file already catalogued; files new since the last scan wait. */
    private suspend fun restructure(libraryId: String): LocalScanResult =
        withContext(Dispatchers.IO) {
            val source = dao.source(libraryId)
                ?: return@withContext LocalScanResult(
                    libraryId,
                    failed = true,
                    error = "Unknown library",
                )
            val treeUri = source.treeUri?.let(Uri::parse)
                ?: return@withContext LocalScanResult(
                    libraryId,
                    failed = true,
                    error = "No folder is linked",
                )
            val grouping = !source.oneshotLibrary
            var updated = 0
            var skipped = 0
            try {
                dao.deleteSeriesSourcesForLibrary(libraryId, SERIES_SOURCE_FOLDER)
                val root = children(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
                for (entry in root) {
                    if (entry.isDirectory) {
                        if (entry.name.startsWith(".")) continue
                        val seriesTitle = entry.name.trim().takeIf { grouping }
                        val seriesKey = if (grouping) "folder:${entry.documentId}" else null
                        val seriesId = seriesKey?.let { LocalIds.seriesIdForKey("$libraryId:$it") }
                        for (child in children(treeUri, entry.documentId)) {
                            if (child.isDirectory) {
                                skipped++
                                continue
                            }
                            if (retarget(child, libraryId, seriesTitle, seriesKey, seriesId)) updated++
                        }
                    } else if (retarget(entry, libraryId, null, null, null)) {
                        updated++
                    }
                }
            } catch (error: Exception) {
                // Same rule as a scan: an unreadable tree is a failure, never evidence of deletion.
                AppLog.w(TAG, "restructure of $libraryId failed: ${error.message}")
                dao.upsertSource(
                    dao.source(libraryId)?.copy(
                        scanState = LocalSourceScanState.FAILED,
                        scanError = error.message ?: error.javaClass.simpleName,
                    ) ?: source,
                )
                return@withContext LocalScanResult(
                    libraryId,
                    failed = true,
                    error = error.message ?: error.javaClass.simpleName,
                )
            }
            reconciler.rebuildSeries(libraryId)
            // ComicInfo lists follow the rows: a restructure can move a volume to another series,
            // which changes the series a `<SeriesGroup>` collection holds.
            reconciler.rebuildLists()
            dao.upsertSource(
                dao.source(libraryId)?.copy(
                    scanState = LocalSourceScanState.IDLE,
                    scanError = null,
                ) ?: source,
            )
            LocalScanResult(libraryId, updated = updated, skipped = skipped)
        }

    /**
     * Moves one catalogued book to the grouping the folder now asks for, reproducing the ids a scan
     * would derive (folder key, EPUB metadata key, or the one-shot key). Returns true on a change.
     */
    private suspend fun retarget(
        entry: DocumentEntry,
        libraryId: String,
        seriesTitle: String?,
        seriesKey: String?,
        seriesId: String?,
    ): Boolean {
        val file = dao.file(libraryId, entry.uri.toString()) ?: return false
        val book = dao.book(file.bookId) ?: return false
        // A file's own metadata still matters when the folder groups: an EPUB that names its series
        // is keyed on that name, exactly as `ingest` does.
        val declaredSeries = LocalMetadataCodec.decode(book.metadataJson).seriesTitle
            .ifBlank { seriesTitle.orEmpty() }
        val resolvedSeries = if (seriesId == null && seriesKey == null) "" else declaredSeries
        val targetSeriesId = when {
            resolvedSeries.isBlank() -> LocalIds.seriesIdForKey("$libraryId:oneshot:${book.bookId}")
            seriesId != null && resolvedSeries == seriesTitle -> seriesId
            else -> LocalIds.seriesIdForKey("$libraryId:epub:$resolvedSeries")
        }
        val oneshot = resolvedSeries.isBlank()
        val changed = book.seriesId != targetSeriesId || book.oneshot != oneshot
        if (changed) dao.upsertBook(book.copy(seriesId = targetSeriesId, oneshot = oneshot))
        if (seriesKey != null && targetSeriesId != null && !oneshot) {
            dao.upsertSeriesSource(
                LocalSeriesSourceEntity(
                    libraryId = libraryId,
                    sourceKey = seriesKey,
                    seriesId = targetSeriesId,
                    sourceKind = SERIES_SOURCE_FOLDER,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }
        return changed
    }

    /**
     * The automatic pass: every linked folder is rescanned when the app comes back to the front,
     * at most once per [FOREGROUND_SCAN_INTERVAL_MS].
     *
     * This is the Android counterpart of iOS `LocalLibraryReconciler.reconcileOnForeground()`
     * (`automaticScanInterval = 30`): the app owns **no** periodic job, so a file dropped into a
     * linked folder is noticed on the next foreground instead of on a background schedule. Rapid
     * app-switcher round trips must not re-walk the tree each time — that is what the throttle is
     * for. An explicit rescan, a folder add and an import never pass through this gate.
     *
     * Only linked folders are walked: the managed shelf lives in app storage, where nothing but
     * this app can add a file (imports have their own job and already notify).
     *
     * A pass that could not finish (revoked grant, provider asleep) clears the stamp, so the next
     * foreground retries immediately rather than serving the failure for another interval.
     */
    suspend fun scanOnForeground(): Boolean = withContext(Dispatchers.IO) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastForegroundScanAtMs < FOREGROUND_SCAN_INTERVAL_MS) return@withContext false
        lastForegroundScanAtMs = now
        var completed = true
        for (source in dao.sources().filter { it.kind == LocalSourceKind.LINKED }) {
            if (scan(source.libraryId).failed) completed = false
        }
        if (!completed) lastForegroundScanAtMs = 0L
        completed
    }

    /** Rescans one folder. Also the retry path after a revoked grant. */
    suspend fun scan(libraryId: String): LocalScanResult = withContext(Dispatchers.IO) {
        // A second tap on "rescan" while the first walk is running would interleave two passes over
        // the same rows; the answer is the pass already in flight, not another one.
        if (libraryId in _scanning.value) {
            return@withContext LocalScanResult(libraryId)
        }
        val source = dao.source(libraryId)
            ?: return@withContext LocalScanResult(libraryId, failed = true, error = "Unknown library")
        val treeUri = source.treeUri?.let(Uri::parse)
            ?: return@withContext LocalScanResult(libraryId, failed = true, error = "No folder is linked")

        _scanning.value = _scanning.value + libraryId
        dao.upsertSource(source.copy(scanState = LocalSourceScanState.SCANNING, scanError = null))
        val seen = mutableSetOf<String>()
        var added = 0
        var updated = 0
        var unchanged = 0
        var skipped = 0
        // Real ids per outcome, so the change signal says what actually happened. A scan can add and
        // remove rows as well as refresh them; a blanket Touched only tells screens to re-read rows
        // they already show, which cannot bring a new book onto the shelf or take a removed one off.
        val addedIds = mutableSetOf<String>()
        val updatedIds = mutableSetOf<String>()
        try {
            val root = children(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            for (entry in root) {
                if (entry.isDirectory) {
                    if (entry.name.startsWith(".")) continue
                    // One level only: a sub-directory is a series, its sub-directories are not walked.
                    // A folder the user marked as one-shot keeps the walk but drops the grouping, so
                    // its sub-directories still contribute their files as individual books.
                    val seriesTitle = entry.name.trim().takeIf { !source.oneshotLibrary }
                    val seriesKey = if (source.oneshotLibrary) null else "folder:${entry.documentId}"
                    val seriesId = seriesKey?.let { LocalIds.seriesIdForKey("$libraryId:$it") }
                    val children = children(treeUri, entry.documentId)
                    for (child in children) {
                        if (child.isDirectory) {
                            skipped++
                            continue
                        }
                        val outcome = ingest(
                            treeUri, child, libraryId, seriesTitle, seriesKey, seriesId, seen,
                            forceOneshot = source.oneshotLibrary,
                        )
                        when (outcome.status) {
                            IngestStatus.ADDED -> { added++; outcome.bookId?.let { addedIds += it } }
                            IngestStatus.UPDATED -> { updated++; outcome.bookId?.let { updatedIds += it } }
                            IngestStatus.UNCHANGED -> unchanged++
                            IngestStatus.SKIPPED -> skipped++
                        }
                        outcome.bookId?.let { seen += it }
                    }
                } else {
                    val outcome = ingest(
                        treeUri, entry, libraryId,
                        seriesTitle = null, seriesKey = null, seriesId = null, seen = seen,
                        forceOneshot = source.oneshotLibrary,
                    )
                    when (outcome.status) {
                        IngestStatus.ADDED -> { added++; outcome.bookId?.let { addedIds += it } }
                        IngestStatus.UPDATED -> { updated++; outcome.bookId?.let { updatedIds += it } }
                        IngestStatus.UNCHANGED -> unchanged++
                        IngestStatus.SKIPPED -> skipped++
                    }
                    outcome.bookId?.let { seen += it }
                }
            }
        } catch (error: Exception) {
            // A failed walk is not a deletion. The rows stay exactly as they were, and the state says
            // what to do about it.
            AppLog.w(TAG, "scan of $libraryId failed: ${error.message}")
            dao.upsertSource(
                dao.source(libraryId)?.copy(
                    scanState = LocalSourceScanState.FAILED,
                    scanError = error.message ?: error.javaClass.simpleName,
                ) ?: source,
            )
            _scanning.value = _scanning.value - libraryId
            return@withContext LocalScanResult(
                libraryId = libraryId,
                added = added,
                updated = updated,
                unchanged = unchanged,
                skipped = skipped,
                failed = true,
                error = error.message ?: error.javaClass.simpleName,
            )
        }

        val removed = reconciler.pruneMissing(libraryId, seen)
        removed.forEach { pages.deleteDerived(it) }
        reconciler.rebuildSeries(libraryId)
        reconciler.rebuildLists()
        val now = System.currentTimeMillis()
        dao.upsertSource(
            dao.source(libraryId)?.copy(
                scanState = LocalSourceScanState.IDLE,
                scanError = null,
                lastScanAtMs = now,
            ) ?: source.copy(scanState = LocalSourceScanState.IDLE, lastScanAtMs = now),
        )
        _scanning.value = _scanning.value - libraryId
        // Name the real outcomes. A scan adds rows, removes rows and re-reads changed ones; `Touched` only asks
        // a screen to re-read rows it already shows, which cannot put a new book on the shelf or take a removed
        // one off it. Series aggregates are rebuilt for the whole library, so a touched Series event rides along
        // for every scan that found anything (including a pure re-read that first declares a list).
        if (addedIds.isNotEmpty()) {
            contentChangeBus.notify(
                ContentChange.Books(addedIds, ContentChangeKind.Created, libraryId = libraryId),
            )
        }
        if (removed.isNotEmpty()) {
            contentChangeBus.notify(
                ContentChange.Books(removed.toSet(), ContentChangeKind.Deleted, libraryId = libraryId),
            )
        }
        if (updatedIds.isNotEmpty()) {
            contentChangeBus.notify(
                ContentChange.Books(updatedIds, ContentChangeKind.Touched, libraryId = libraryId),
            )
        }
        if (added > 0 || updated > 0 || removed.isNotEmpty()) {
            contentChangeBus.notify(
                ContentChange.Series(dao.seriesForLibrary(libraryId).map { it.seriesId }.toSet(), ContentChangeKind.Touched, libraryId = libraryId),
            )
        }
        // A scan never changes library configuration (name, root, membership): those writes already emit their
        // own Libraries event from add/remove/setOneshot. Emitting Libraries(Touched) here made every foreground
        // pass look like a config change and, once coalesced, hid the real Books event from list screens.
        LocalScanResult(
            libraryId = libraryId,
            added = added,
            updated = updated,
            unchanged = unchanged,
            removed = removed.size,
            skipped = skipped,
        )
    }

    /** Forgets a folder. Rows go; the folder and every file in it stay exactly where they are. */
    suspend fun remove(libraryId: String) = withContext(Dispatchers.IO) {
        val source = dao.source(libraryId) ?: return@withContext
        val bookIds = dao.filesForLibrary(libraryId).map { it.bookId }.distinct()
        reconciler.deleteLinkedLibrary(libraryId)
        bookIds.forEach { pages.deleteDerived(it) }
        source.treeUri?.let { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    uri.toUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        contentChangeBus.notify(ContentChange.Libraries(setOf(libraryId), ContentChangeKind.Deleted))
        contentChangeBus.notify(
            ContentChange.Books(bookIds.toSet(), ContentChangeKind.Deleted, libraryId = libraryId),
        )
    }

    // ---- One file ----

    private enum class IngestStatus { ADDED, UPDATED, UNCHANGED, SKIPPED }

    private class Ingest(val status: IngestStatus, val bookId: String? = null)

    private suspend fun ingest(
        treeUri: Uri,
        entry: DocumentEntry,
        libraryId: String,
        seriesTitle: String?,
        seriesKey: String?,
        seriesId: String?,
        seen: Set<String>,
        /** A library the user marked one-shot: no file joins a series, not even by its own metadata. */
        forceOneshot: Boolean = false,
    ): Ingest {
        val mediaType = LocalBookFormat.mediaTypeFor(entry.name, entry.mimeType) ?: return Ingest(IngestStatus.SKIPPED)
        val locationKey = entry.uri.toString()
        val existing = dao.file(libraryId, locationKey)
        if (existing != null &&
            existing.sizeBytes == entry.sizeBytes &&
            existing.lastModifiedMs == entry.lastModifiedMs &&
            // A row parsed by an older build is not "unchanged": the parser may now read metadata the
            // row does not carry (`ComicInfo` list fields), and only a re-read can add it.
            existing.metadataParserVersion >= PARSER_VERSION
        ) {
            // Unchanged: the row is the answer, and the file is not read again.
            return Ingest(IngestStatus.UNCHANGED, existing.bookId)
        }

        val source = LocalBookFileEntity(
            libraryId = libraryId,
            locationKey = locationKey,
            bookId = existing?.bookId ?: LocalIds.newBookId(),
            sourceKind = LocalSourceKind.LINKED,
            documentId = entry.documentId,
            displayPath = entry.relativePath,
            displayName = entry.name,
            sizeBytes = entry.sizeBytes,
            lastModifiedMs = entry.lastModifiedMs,
            recordedAtMs = System.currentTimeMillis(),
        )
        // A file that cannot be read right now (provider asleep, revoked grant) keeps whatever row it
        // already had: an unreadable file is not a deleted one.
        val analysis = analyze(entry.uri, mediaType, source.bookId)
            ?: return Ingest(if (existing != null) IngestStatus.UNCHANGED else IngestStatus.SKIPPED, existing?.bookId)
        val hash = analysis.hash

        // Content identity survives a move or a rename: the same bytes under a new document id adopt
        // the existing book (and its progress) instead of becoming a second copy of it. A second copy
        // of a file already adopted in this same scan is just a duplicate and is skipped.
        val duplicate = hash?.let { dao.fileByFullHash(libraryId, it) }
        // A duplicate whose location differs is the same book under a new document id; a duplicate at
        // the same location is this very file, so there is nothing to adopt.
        val adoption = duplicate?.takeIf { it.locationKey != locationKey }
        if (adoption != null && adoption.locationKey in seen) {
            return Ingest(IngestStatus.SKIPPED)
        }
        val bookId = if (adoption != null) {
            dao.deleteFileRow(libraryId, adoption.locationKey)
            adoption.bookId
        } else {
            source.bookId
        }

        val now = System.currentTimeMillis()
        val stem = entry.name.substringBeforeLast('.', entry.name).replace('_', ' ').trim()
        val metadata = analysis.metadata
        // What the file itself declares stays in the metadata row: a one-shot library stops *grouping*
        // files, it does not erase what an EPUB or a ComicInfo says, so switching back restores it.
        val declaredSeries = analysis.seriesTitle.ifBlank { seriesTitle.orEmpty() }
        val resolvedSeries = if (forceOneshot) "" else declaredSeries
        val number = LocalBookNumber.resolve(analysis.number, entry.name, seriesTitle)
        val title = metadata.title.ifBlank { stem }
        val resolvedSeriesId = when {
            resolvedSeries.isBlank() ->
                // Every local book belongs to a series, exactly like a Komga one-shot: a file at the
                // folder root with no metadata series is a one-book series of its own, so the series
                // grid (the library tab's default browse) still shows it. Keyed on the book id, which
                // survives a rescan and an adoption, so the synthetic series is stable too.
                LocalIds.seriesIdForKey("$libraryId:oneshot:$bookId")
            seriesId != null && resolvedSeries == seriesTitle -> seriesId
            else -> LocalIds.seriesIdForKey("$libraryId:epub:$resolvedSeries")
        }
        val book = LocalBookEntity(
            bookId = bookId,
            libraryId = libraryId,
            seriesId = resolvedSeriesId,
            title = title,
            number = number,
            mediaType = mediaType,
            pageCount = analysis.pageCount,
            numberSort = number.toFloatOrNull() ?: 0f,
            oneshot = resolvedSeries.isBlank(),
            mediaStatus = "READY",
            epubDivinaCompatible = analysis.epubDivinaCompatible,
            comicPagesJson = analysis.comicPages?.let { LocalComicPages.encode(it) },
            createdAtMs = entry.lastModifiedMs.takeIf { it > 0 } ?: now,
            lastModifiedAtMs = entry.lastModifiedMs.takeIf { it > 0 } ?: now,
            // `copy`, not a fresh row: every field a file declared survives, the ComicInfo list
            // fields (`SeriesGroup` / `AlternateSeries` / `StoryArc`) included — they are what the
            // derived collections and read lists are built from.
            metadataJson = LocalMetadataCodec.encode(
                metadata.copy(
                    title = title,
                    seriesTitle = declaredSeries,
                    number = number,
                ),
            ),
            metadataParserVersion = PARSER_VERSION,
        )
        val file = source.copy(
            bookId = bookId,
            fullHash = hash,
            metadataParserVersion = PARSER_VERSION,
        )
        // A metadata edit made on device outranks the file: a rescan refreshes page counts, hashes
        // and formats, but never reverts what the user wrote (nor the searchable index built from it).
        val edited = dao.book(bookId)?.takeIf { it.metadataEdited }
        val commitBook = if (edited != null) {
            book.copy(
                title = edited.title,
                number = edited.number,
                numberSort = edited.numberSort,
                metadataJson = edited.metadataJson,
                metadataEdited = true,
            )
        } else {
            book
        }
        val indexMetadata = edited?.let { LocalMetadataCodec.decode(it.metadataJson) } ?: metadata
        val indexSeries = edited?.let { LocalMetadataCodec.decode(it.metadataJson).seriesTitle } ?: declaredSeries
        reconciler.commitLinkedBook(commitBook, file, metadataIndex(bookId, indexMetadata, indexSeries))
        // Only a folder-derived series gets a source row: an EPUB that declares its own series is
        // owned by its metadata, and a one-shot has no folder to remember.
        if (seriesKey != null && seriesTitle != null && resolvedSeries == seriesTitle) {
            dao.upsertSeriesSource(
                LocalSeriesSourceEntity(
                    libraryId = libraryId,
                    sourceKey = seriesKey,
                    seriesId = resolvedSeriesId,
                    sourceKind = "folder",
                    updatedAtMs = now,
                ),
            )
        }
        runCatching { pages.coverFile(bookId) }
        return Ingest(
            if (existing == null && duplicate == null) IngestStatus.ADDED else IngestStatus.UPDATED,
            bookId,
        )
    }

    /** What a scan can learn from one file, without copying it unless the format demands it. */
    private class Analysis(
        val hash: String?,
        val pageCount: Int,
        val metadata: LocalBookMetadata,
        val seriesTitle: String,
        val number: String,
        val epubDivinaCompatible: Boolean?,
        /** A comic EPUB's page list; null for every non-EPUB format. */
        val comicPages: List<LocalEpub.ComicPage>? = null,
    )

    private suspend fun analyze(uri: Uri, mediaType: String, bookId: String): Analysis? {
        return when {
            LocalBookFormat.isEpub(mediaType) -> analyzeEpub(uri, bookId)
            LocalBookFormat.isPdf(mediaType) -> {
                val hash = hashOf(uri) ?: return null
                val pageCount = openPdfPageCount(uri)
                if (pageCount <= 0) return null
                Analysis(hash, pageCount, LocalBookMetadata(), "", "", null)
            }
            LocalBookFormat.isCbr(mediaType) -> analyzeRar(uri, mediaType)

            LocalBookFormat.isArchive(mediaType) -> {
                val hash = hashOf(uri) ?: return null
                val scan = scanArchive(uri) ?: return null
                if (scan.pageCount <= 0) return null
                Analysis(hash, scan.pageCount, scan.metadata, "", "", null)
            }
            else -> null
        }
    }

    /**
     * An EPUB is parsed from a short-lived staging copy: the package document is spread across entries
     * that a stream cannot revisit, and the copy is deleted before this returns. The original is only
     * read.
     */
    private suspend fun analyzeEpub(uri: Uri, bookId: String): Analysis? {
        val stagingDirectory = layout.createStagingDirectory("scan-$bookId-${UUID.randomUUID()}")
        val staged = File(stagingDirectory, "source.epub")
        return try {
            val hash = copyAndHash(uri, staged) ?: return null
            val pkg = LocalEpub.parse(staged) ?: return null
            if (pkg.drmProtected) {
                AppLog.w(TAG, "refusing a DRM-protected EPUB: ${uri.lastPathSegment}")
                return null
            }
            if (pkg.pageCount <= 0) return null
            val comic = LocalEpub.comicPages(staged)
            Analysis(
                hash = hash,
                pageCount = pkg.pageCount,
                metadata = LocalBookMetadata(
                    title = pkg.title,
                    seriesTitle = pkg.seriesTitle,
                    number = pkg.seriesNumber,
                    summary = pkg.summary,
                    writers = pkg.authors,
                    genres = emptyList(),
                    publisher = pkg.publisher,
                    year = null,
                ),
                seriesTitle = pkg.seriesTitle,
                number = pkg.seriesNumber,
                epubDivinaCompatible = comic.isNotEmpty(),
                comicPages = comic,
            )
        } finally {
            stagingDirectory.deleteRecursively()
        }
    }

    private suspend fun openPdfPageCount(uri: Uri): Int {
        val descriptor = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (descriptor != null) {
            val count = runCatching {
                com.kmworks.kmreader.core.pdf.PdfDocumentHolder.open(descriptor).use { it.pageCount }
            }.getOrDefault(0)
            if (count > 0) return count
        }
        // A pipe provider cannot be rendered; the count then comes from the same copy the reader will
        // need anyway.
        val stagingDirectory = layout.createStagingDirectory("pdf-${UUID.randomUUID()}")
        return try {
            val staged = File(stagingDirectory, "source.pdf")
            val copied = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
                input.use { source -> staged.outputStream().use { source.copyTo(it) } }
                staged.length() > 0
            }.getOrDefault(false)
            if (copied) com.kmworks.kmreader.core.local.content.LocalPdf.pageCount(staged) else 0
        } finally {
            stagingDirectory.deleteRecursively()
        }
    }

    private fun hashOf(uri: Uri): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
        input.use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun copyAndHash(uri: Uri, target: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
        target.parentFile?.mkdirs()
        input.use { stream ->
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private class ArchiveScan(val pageCount: Int, val metadata: LocalBookMetadata)

    /**
     * A RAR is indexed from a short-lived staging copy: libarchive needs a seekable file, and a SAF
     * provider may only hand out a pipe. The copy is deleted before this returns; the original is
     * never touched. Hashing happens in the same pass, so a scan reads the document only once.
     */
    private suspend fun analyzeRar(uri: Uri, mediaType: String): Analysis? {
        val stagingDirectory = layout.createStagingDirectory("rar-${UUID.randomUUID()}")
        val staged = File(stagingDirectory, "source.rar")
        return try {
            val hash = copyAndHash(uri, staged) ?: return null
            val scan = scanArchiveFile(staged, mediaType) ?: return null
            if (scan.pageCount <= 0) return null
            Analysis(hash, scan.pageCount, scan.metadata, "", "", null)
        } finally {
            stagingDirectory.deleteRecursively()
        }
    }

    private fun scanArchiveFile(file: File, mediaType: String): ArchiveScan? =
        LocalArchive.open(file, mediaType)?.use { archive ->
            val comicInfo = archive.comicInfoBytes(MAX_COMIC_INFO_BYTES)
            ArchiveScan(archive.pageCount, comicInfo?.let(ComicInfoParser::parse) ?: LocalBookMetadata())
        }

    /**
     * One sequential pass over a ZIP archive: counts the pages a reader would see and picks up
     * `ComicInfo.xml`. No extraction, no copy — a linked CBZ is not duplicated just to be indexed.
     */
    private fun scanArchive(uri: Uri): ArchiveScan? = runCatching {
        val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
        var pages = 0
        var comicInfo: ByteArray? = null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val leaf = entry.name.substringAfterLast('/')
                when {
                    leaf.startsWith(".") || entry.name.startsWith("__MACOSX/") -> Unit
                    leaf.equals("ComicInfo.xml", ignoreCase = true) && comicInfo == null ->
                        comicInfo = zip.readBytesCapped(MAX_COMIC_INFO_BYTES)
                    LocalBookFormat.isImageEntry(leaf) -> pages++
                }
                zip.closeEntry()
            }
        }
        ArchiveScan(pages, comicInfo?.let(ComicInfoParser::parse) ?: LocalBookMetadata())
    }.getOrNull()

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

    // ---- SAF helpers ----

    private class DocumentEntry(
        val documentId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val uri: Uri,
        val relativePath: String,
    ) {
        val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private fun children(treeUri: Uri, parentDocumentId: String): List<DocumentEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val entries = mutableListOf<DocumentEntry>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val documentId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mimeType = cursor.getString(2) ?: "application/octet-stream"
                val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                val modified = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                entries += DocumentEntry(
                    documentId = documentId,
                    name = name,
                    mimeType = mimeType,
                    sizeBytes = size,
                    lastModifiedMs = modified,
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId),
                    relativePath = name,
                )
            }
        }
        return entries.sortedWith(compareBy(NaturalOrder) { it.name })
    }

    private fun rootDisplayName(treeUri: Uri): String? = runCatching {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        context.contentResolver.query(
            documentUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    private companion object {
        const val TAG = "LocalLinked"
        const val LINKED_PREFIX = "local-linked-"
        /** Single source of truth: [LOCAL_METADATA_PARSER_VERSION]. */
        const val PARSER_VERSION = LOCAL_METADATA_PARSER_VERSION

        /** `local_series_sources.sourceKind` for a series derived from a sub-directory. */
        const val SERIES_SOURCE_FOLDER = "folder"

        /**
         * `LocalLibraryReconciler.automaticScanInterval` on iOS. One value, both platforms: a return
         * to the foreground inside this window keeps the rows the last pass produced.
         */
        const val FOREGROUND_SCAN_INTERVAL_MS = 30_000L
    }
}
