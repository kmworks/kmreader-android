package com.kmworks.kmreader.core.local.content

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.image.BundledImageDecoder
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.storage.LocalStorageLayout
import com.kmworks.kmreader.core.logging.AppLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Page and cover access for local books.
 *
 * Everything the readers need is derived on demand from the source into `local-derived/<bookId>/`,
 * never next to the original: derived content is rebuildable, so a cache wipe or a failed extraction
 * can never damage a book. The provider is the only place that maps a catalog row to bytes, and it
 * goes through [LocalBinarySource] so a managed file and a linked SAF document behave the same.
 */
@Singleton
class LocalPageProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: LocalCatalogDao,
    private val layout: LocalStorageLayout,
    private val sources: LocalSourceResolver,
) {

    /** Comic-EPUB pages, keyed by source identity (parsing the package is not free). */
    private val comicPageCache = ConcurrentHashMap<String, List<LocalEpub.ComicPage>>()

    /** Recent "no cover could be derived" answers, so a shelf does not re-decode them on every pass. */
    private val coverMisses = CoverMissCache()

    suspend fun book(bookId: String): LocalBookEntity? = dao.book(bookId)

    /** The managed original of [bookId], or null when the row/file is gone. */
    suspend fun sourceFile(bookId: String): File? = withContext(Dispatchers.IO) {
        val file = dao.fileForBook(bookId) ?: return@withContext null
        file.displayPath
            ?.let(layout::originalFileFromRelativePath)
            ?.takeIf { it.isFile }
    }

    /** The bytes of a book, managed or linked; null when the source cannot be opened. */
    suspend fun source(bookId: String): LocalBinarySource? = withContext(Dispatchers.IO) {
        dao.fileForBook(bookId)?.let(sources::resolve)
    }

    /**
     * Page list of a local book. The catalog has no dimensions: the reader measures the derived
     * page headers on demand ([aspectRatio]) and fills the gap through `ReaderViewModel.reportDims`.
     * Deriving every page here would stall the first frame of a large shelf, so this stays a cheap
     * projection (the same rule as [existingCoverFile]).
     */
    suspend fun pages(bookId: String): List<PageDto> {
        val book = dao.book(bookId) ?: return emptyList()
        if (book.pageCount <= 0) return emptyList()
        // A comic EPUB answers with the page list persisted at import/scan time, so each page
        // carries its own image media type exactly like a server page DTO does. Falling back to the
        // book's `application/epub+zip` left the DIVINA reader with a type it cannot decode.
        val comic = comicPagesOf(book)
        if (comic.isNotEmpty()) {
            return comic.mapIndexed { index, page ->
                PageDto(number = index + 1, mediaType = page.mediaType)
            }
        }
        return (1..book.pageCount).map { number ->
            PageDto(number = number, mediaType = book.mediaType)
        }
    }

    /**
     * The persisted page list, or — for a row imported before the list was stored — one derivation
     * from the source. The backfill writes it back, so this runs at most once per old book.
     */
    private suspend fun comicPagesOf(book: LocalBookEntity): List<LocalEpub.ComicPage> {
        LocalComicPages.decode(book.comicPagesJson).takeIf { it.isNotEmpty() }?.let { return it }
        if (!LocalBookFormat.isEpub(book.mediaType) || book.epubDivinaCompatible != true) return emptyList()
        val file = source(book.bookId)?.randomAccessFile() ?: return emptyList()
        return LocalEpub.comicPages(file)
    }

    /**
     * Aspect ratio (width / height) of a derived page file, read from its header only — no decode.
     * HEIF/AVIF / JXL are inspected through the bundled decoder; formats whose dimensions cannot be
     * read answer null, and the reader's decoded-painter measurement is the fallback for those.
     * Applies to downloaded page files just as much as to local ones.
     */
    fun aspectRatio(file: File): Float? = imageSize(file)?.let { (width, height) ->
        width.toFloat() / height.toFloat()
    }

    /**
     * Extract (archive), rasterize (PDF) or pull from the spine (comic EPUB) one page into the
     * derived directory. Repeated calls reuse the file already there, so a page is produced once per
     * install; the file name carries no identity stamp because derived content is dropped whenever
     * the source row is re-recorded.
     */
    suspend fun pageFile(bookId: String, pageNumber: Int): File? = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext null
        if (pageNumber <= 0) return@withContext null
        val target = File(layout.derivedDirectory(bookId, PAGES_DIR), pageFileName(pageNumber))
        if (target.isFile && target.length() > 0) return@withContext target
        val source = source(bookId) ?: return@withContext null
        val ok = when {
            LocalBookFormat.isArchive(book.mediaType) ->
                source.randomAccessFile()?.let { file ->
                    LocalArchive.open(file, book.mediaType)?.use { it.extract(pageNumber, target) } ?: false
                } ?: false

            LocalBookFormat.isPdf(book.mediaType) ->
                renderPdfPage(source, pageNumber, target)

            LocalBookFormat.isEpub(book.mediaType) ->
                extractComicEpubPage(bookId, source, pageNumber, target)

            else -> false
        }
        target.takeIf { ok && it.length() > 0 }
    }

    /** The EPUB file a WebPub reader can open (a materialized copy for a linked document). */
    suspend fun epubFile(bookId: String): File? = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext null
        if (!LocalBookFormat.isEpub(book.mediaType)) return@withContext null
        source(bookId)?.randomAccessFile()?.takeIf { it.isFile && it.length() > 0 }
    }

    /**
     * Cover of a local book: the declared EPUB cover, else page 1, downscaled to a thumbnail. Stored
     * in the local cache directory (rebuildable), so a cleared cache only costs one re-render and
     * never the book.
     */
    suspend fun coverFile(bookId: String): File? = withContext(Dispatchers.IO) {
        val target = File(coverDirectory(), "$bookId.jpg")
        if (target.isFile && target.length() > 0) return@withContext target
        if (coverMisses.shouldSkip(bookId)) return@withContext null
        val book = dao.book(bookId) ?: return@withContext null
        val bitmap = if (LocalBookFormat.isEpub(book.mediaType)) {
            epubCoverBitmap(bookId) ?: pageFile(bookId, 1)?.let { decodeScaled(it, COVER_WIDTH) }
        } else {
            pageFile(bookId, 1)?.let { decodeScaled(it, COVER_WIDTH) }
        }
        if (bitmap == null) {
            coverMisses.recordMiss(bookId)
            return@withContext null
        }
        runCatching {
            target.parentFile?.mkdirs()
            target.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)
            }
        }.getOrNull()
        bitmap.recycle()
        val cover = target.takeIf { it.isFile && it.length() > 0 }
        if (cover == null) coverMisses.recordMiss(bookId) else coverMisses.recordHit(bookId)
        cover
    }

    /**
     * The cover file if it is already derived, without generating one.
     *
     * List projection asks this while mapping rows: rendering page 1 for every book there would
     * stall the first frame of a large shelf, so the actual render happens once, off the list path
     * ([coverFile]), and a missing cover simply keeps the placeholder until it exists.
     */
    fun existingCoverFile(bookId: String): File? {
        if (bookId.isBlank()) return null
        val target = File(coverDirectory(), "$bookId.jpg")
        return target.takeIf { it.isFile && it.length() > 0 }
    }

    /** Cover of a series: the first book that has one, in reading order. */
    suspend fun seriesCoverFile(seriesId: String): File? {
        val books = dao.booksForSeries(seriesId)
        for (book in books) {
            coverFile(book.bookId)?.let { return it }
        }
        return null
    }

    /** Drop every derived artifact of a deleted book (the original is removed by the reconciler). */
    suspend fun deleteDerived(bookId: String) = withContext(Dispatchers.IO) {
        runCatching { layout.derivedBookDirectory(bookId).deleteRecursively() }
        runCatching { File(coverDirectory(), "$bookId.jpg").delete() }
        coverMisses.clear(bookId)
        comicPageCache.keys.removeAll { it.startsWith("$bookId@") }
        Unit
    }

    // ---- Format-specific reads ----

    private suspend fun renderPdfPage(source: LocalBinarySource, pageNumber: Int, target: File): Boolean =
        runCatching {
            val holder = source.openPdf() ?: return@runCatching false
            holder.use {
                val bitmap = it.renderPage(pageNumber - 1, PDF_RENDER_WIDTH) ?: return@runCatching false
                try {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { output ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
                    }
                } finally {
                    bitmap.recycle()
                }
                target.length() > 0
            }
        }.getOrElse { error ->
            AppLog.w(TAG, "render pdf page $pageNumber of ${source.bookId} failed: ${error.message}")
            target.delete()
            false
        }

    /**
     * One page of a comic EPUB: the image its spine document points at, copied out of the archive.
     * The spine list is cached by source identity, so opening a 200-page book parses the package once.
     */
    private suspend fun extractComicEpubPage(
        bookId: String,
        source: LocalBinarySource,
        pageNumber: Int,
        target: File,
    ): Boolean = runCatching {
        val file = source.randomAccessFile() ?: return@runCatching false
        val key = "$bookId@${source.identity}"
        val pages = comicPageCache.getOrPut(key) { LocalEpub.comicPages(file) }
        val href = pages.getOrNull(pageNumber - 1)?.href ?: return@runCatching false
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(href) ?: zip.entries().asSequence().firstOrNull { candidate ->
                !candidate.isDirectory && candidate.name.equals(href, ignoreCase = true)
            } ?: return@runCatching false
            target.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        target.length() > 0
    }.getOrElse { error ->
        AppLog.w(TAG, "extract epub page $pageNumber of $bookId failed: ${error.message}")
        target.delete()
        false
    }

    /** Declared EPUB cover, else the first image in the archive (many EPUBs ship one either way). */
    private suspend fun epubCoverBitmap(bookId: String): Bitmap? {
        val row = dao.fileForBook(bookId) ?: return null
        val file = sources.resolve(row)?.randomAccessFile() ?: return null
        val pkg = LocalEpub.parse(file) ?: return null
        LocalEpub.coverBytes(file, pkg)?.let { bytes -> decodeScaled(bytes, COVER_WIDTH)?.let { return it } }
        val firstImage = runCatching {
            ZipFile(file).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && LocalBookFormat.isImageEntry(it.name) }
                    .minWithOrNull(compareBy(NaturalOrder) { it.name })?.name
            }
        }.getOrNull() ?: return null
        val bytes = runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry(firstImage) ?: return@use null
                if (entry.size > MAX_COVER_BYTES) return@use null
                zip.getInputStream(entry).use { it.readBytes() }
            }
        }.getOrNull() ?: return null
        return decodeScaled(bytes, COVER_WIDTH)
    }

    private fun coverDirectory(): File = File(layout.localCacheRoot, COVERS_DIR)

    private fun pageFileName(pageNumber: Int): String = "%05d.img".format(pageNumber)

    private fun decodeScaled(file: File, targetWidth: Int): Bitmap? = runCatching {
        if (BundledImageDecoder.isSupported(file)) return@runCatching BundledImageDecoder.decode(file, targetWidth, 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        BitmapFactory.decodeFile(file.path, sampleOptions(bounds.outWidth, targetWidth))
    }.getOrNull()

    private fun decodeScaled(bytes: ByteArray, targetWidth: Int): Bitmap? = runCatching {
        if (BundledImageDecoder.isSupported(bytes)) return@runCatching BundledImageDecoder.decode(bytes, targetWidth, 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampleOptions(bounds.outWidth, targetWidth))
    }.getOrNull()

    private fun sampleOptions(width: Int, targetWidth: Int): BitmapFactory.Options {
        var sample = 1
        while (width / (sample * 2) >= targetWidth) sample *= 2
        return BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    }

    private companion object {
        const val TAG = "LocalPages"
        const val PAGES_DIR = "pages"
        const val COVERS_DIR = "covers"
        const val COVER_WIDTH = 480
        const val PDF_RENDER_WIDTH = 1600

        /** A cover is a thumbnail; a bigger declared "cover" is not worth decoding into memory. */
        const val MAX_COVER_BYTES = 24 * 1024 * 1024
    }
}
