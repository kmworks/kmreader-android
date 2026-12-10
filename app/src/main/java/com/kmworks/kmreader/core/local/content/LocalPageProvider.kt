package com.kmworks.kmreader.core.local.content

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.storage.LocalStorageLayout
import com.kmworks.kmreader.core.api.model.PageDto
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Page and cover access for managed local books.
 *
 * Everything the readers need is derived on demand from the original file into
 * `local-derived/<bookId>/`, never next to the original: derived content is rebuildable, so a cache
 * wipe or a failed extraction can never damage a book. The provider is the only place that maps a
 * catalog row to bytes.
 */
@Singleton
class LocalPageProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: LocalCatalogDao,
    private val layout: LocalStorageLayout,
) {

    suspend fun book(bookId: String): LocalBookEntity? = dao.book(bookId)

    /** The managed original of [bookId], or null when the row/file is gone. */
    suspend fun sourceFile(bookId: String): File? = withContext(Dispatchers.IO) {
        val file = dao.fileForBook(bookId) ?: return@withContext null
        file.displayPath
            ?.let(layout::originalFileFromRelativePath)
            ?.takeIf { it.isFile }
    }

    /** Page list of a local book. Dimensions are unknown until a page is decoded (null = portrait). */
    suspend fun pages(bookId: String): List<PageDto> {
        val book = dao.book(bookId) ?: return emptyList()
        if (book.pageCount <= 0) return emptyList()
        return (1..book.pageCount).map { number ->
            PageDto(number = number, mediaType = book.mediaType)
        }
    }

    /**
     * Extract (archive) or rasterize (PDF) one page into the derived directory. Repeated calls reuse
     * the file already there, so a page is only produced once per install.
     */
    suspend fun pageFile(bookId: String, pageNumber: Int): File? = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext null
        if (pageNumber <= 0) return@withContext null
        val target = File(layout.derivedDirectory(bookId, PAGES_DIR), pageFileName(pageNumber))
        if (target.isFile && target.length() > 0) return@withContext target
        val source = sourceFile(bookId) ?: return@withContext null
        val ok = when {
            LocalBookFormat.isArchive(book.mediaType) ->
                LocalArchive.open(source)?.use { it.extract(pageNumber, target) } ?: false
            LocalBookFormat.isPdf(book.mediaType) ->
                LocalPdf.renderPage(source, pageNumber, target)
            else -> false
        }
        target.takeIf { ok && it.length() > 0 }
    }

    /**
     * Cover of a local book: page 1, downscaled to a thumbnail. Stored in the local cache directory
     * (rebuildable), so a cleared cache only costs one re-render and never the book.
     */
    suspend fun coverFile(bookId: String): File? = withContext(Dispatchers.IO) {
        val target = File(coverDirectory(), "$bookId.jpg")
        if (target.isFile && target.length() > 0) return@withContext target
        val page = pageFile(bookId, 1) ?: return@withContext null
        val bitmap = decodeScaled(page, COVER_WIDTH) ?: return@withContext null
        runCatching {
            target.parentFile?.mkdirs()
            target.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)
            }
        }.getOrNull()
        bitmap.recycle()
        target.takeIf { it.isFile && it.length() > 0 }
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
        Unit
    }

    private fun coverDirectory(): File = File(layout.localCacheRoot, COVERS_DIR)

    private fun pageFileName(pageNumber: Int): String = "%05d.img".format(pageNumber)

    private fun decodeScaled(file: File, targetWidth: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.path, options)
    }.getOrNull()

    private companion object {
        const val PAGES_DIR = "pages"
        const val COVERS_DIR = "covers"
        const val COVER_WIDTH = 480
    }
}
