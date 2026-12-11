package com.kmworks.kmreader.core.epub

import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalEpubPositionEntity
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * The EPUB data channel for a book that lives on this device.
 *
 * `EpubRepository` answers a server book; this answers the same calls from the local catalog, so the
 * reader needs one branch per call and no second reading path. The WebPub manifest is rebuilt from
 * the file itself (`EpubZip`), positions are absent (there is no server to compute them), and
 * progression is written to `local_epub_positions` plus the same `local_reading_progress` row the
 * shelf reads.
 *
 * The zip file is resolved once per open ([prepare]) because resource requests arrive synchronously
 * on the WebView thread: resolving a linked document there could materialize a copy mid-frame.
 */
@Singleton
class LocalEpubContent @Inject constructor(
    private val dao: LocalCatalogDao,
    private val pages: LocalPageProvider,
    private val catalog: LocalCatalogRepository,
) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Open files by book id, so a resource request never touches the database. */
    private val openFiles = ConcurrentHashMap<String, File>()

    /** Resolves the file of [bookId] and keeps it for the resource interceptor. */
    suspend fun prepare(bookId: String): File? = withContext(Dispatchers.IO) {
        val file = pages.epubFile(bookId)
        if (file != null) openFiles[bookId] = file else openFiles.remove(bookId)
        file
    }

    suspend fun manifest(bookId: String): EpubManifestDto? = withContext(Dispatchers.IO) {
        val file = prepare(bookId) ?: return@withContext null
        runCatching { EpubZip.manifest(file) }.getOrNull()
    }

    /**
     * One resource, synchronously, from the file [prepare] resolved. Null when the book is not
     * prepared or the entry is missing — the reader then shows its "resource unavailable" state
     * instead of falling back to a server that does not own this book.
     */
    fun resourceBlocking(bookId: String, href: String): EpubResource? {
        val file = openFiles[bookId] ?: return null
        return runCatching { EpubZip.resource(file, href) }.getOrNull()
    }

    /** No per-position list exists without a server; the reader keeps its equal-weight estimate. */
    suspend fun positions(@Suppress("UNUSED_PARAMETER") bookId: String): EpubPositionsDto? = null

    /** Stored progression of [bookId], in the shape the reader restores. */
    suspend fun savedProgression(bookId: String): EpubProgressionDto? = withContext(Dispatchers.IO) {
        val row = dao.epubPosition(bookId) ?: return@withContext null
        runCatching { json.decodeFromString<EpubProgressionDto>(row.locatorJson) }.getOrNull()
            ?.takeIf { it.locator.href.isNotBlank() }
    }

    /**
     * Persists the reader's position: the locator for the EPUB reader, and the same progress row the
     * shelf and the reading stats read. The page is derived from the whole-book progression, so a
     * text EPUB still advances its read state.
     */
    suspend fun saveProgression(
        bookId: String,
        href: String,
        chapterFraction: Float,
        totalProgression: Float,
        completed: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext false
        val now = System.currentTimeMillis()
        val progression = EpubProgressionDto(
            modified = java.time.Instant.ofEpochMilli(now).toString(),
            device = EpubDeviceDto(),
            locator = EpubLocatorDto(
                href = href,
                type = "text/html",
                locations = EpubLocatorLocationsDto(
                    progression = chapterFraction,
                    totalProgression = totalProgression,
                ),
            ),
        )
        dao.upsertEpubPosition(
            LocalEpubPositionEntity(
                bookId = bookId,
                locatorJson = json.encodeToString(progression),
                totalProgression = totalProgression,
                updatedAtMs = now,
            ),
        )
        val page = (totalProgression.coerceIn(0f, 1f) * book.pageCount).roundToInt()
        catalog.updateProgress(bookId, page, completed)
    }

    /** Drops the cached file when the reader closes, so a later open resolves it again. */
    fun release(bookId: String) {
        openFiles.remove(bookId)
    }
}
