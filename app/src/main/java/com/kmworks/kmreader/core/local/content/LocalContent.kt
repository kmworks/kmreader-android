package com.kmworks.kmreader.core.local.content

import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.pdf.PdfDocumentHolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlin.math.roundToInt

/**
 * Format sniffing and page enumeration for the files a managed import can produce.
 *
 * Deliberately a plain object with no Android state: the importer validates a file before it is
 * committed and the readers enumerate it later, and both must agree on what a page is.
 */
object LocalBookFormat {
    const val MEDIA_TYPE_CBZ = "application/vnd.comicbook+zip"
    const val MEDIA_TYPE_ZIP = "application/zip"
    const val MEDIA_TYPE_PDF = "application/pdf"
    const val MEDIA_TYPE_EPUB = "application/epub+zip"

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "jxl")

    /** Media type the readers dispatch on; null when the file is not a supported book. */
    fun mediaTypeFor(fileName: String, fallbackMime: String? = null): String? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return when (extension) {
            "cbz", "zip" -> if (extension == "cbz") MEDIA_TYPE_CBZ else MEDIA_TYPE_ZIP
            "pdf" -> MEDIA_TYPE_PDF
            "epub" -> MEDIA_TYPE_EPUB
            else -> when (fallbackMime) {
                MEDIA_TYPE_CBZ, MEDIA_TYPE_ZIP, MEDIA_TYPE_PDF, MEDIA_TYPE_EPUB -> fallbackMime
                else -> null
            }
        }
    }

    fun isArchive(mediaType: String): Boolean =
        mediaType == MEDIA_TYPE_CBZ || mediaType == MEDIA_TYPE_ZIP

    fun isPdf(mediaType: String): Boolean = mediaType == MEDIA_TYPE_PDF

    fun isEpub(mediaType: String): Boolean = mediaType == MEDIA_TYPE_EPUB

    fun isImageEntry(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in imageExtensions
}

/**
 * One archive (CBZ/ZIP) opened for reading.
 *
 * Entries are sorted the way a reader expects ("page 2" before "page 10"), and hidden/system
 * entries (`__MACOSX`, dot files) are ignored: they are never pages and would otherwise shift every
 * page number on a macOS-made CBZ.
 */
class LocalArchive private constructor(private val zip: ZipFile) : AutoCloseable {

    val entries: List<String> = zip.entries().asSequence()
        .filter { !it.isDirectory }
        .map { it.name }
        .filter { name ->
            val leaf = name.substringAfterLast('/')
            !leaf.startsWith(".") && !name.startsWith("__MACOSX/") && LocalBookFormat.isImageEntry(leaf)
        }
        .sortedWith(NaturalOrder)
        .toList()

    val pageCount: Int get() = entries.size

    fun entryName(pageNumber: Int): String? = entries.getOrNull(pageNumber - 1)

    /** Copy one page to [destination]; false when the entry is missing or the copy fails. */
    fun extract(pageNumber: Int, destination: File): Boolean {
        val name = entryName(pageNumber) ?: return false
        val entry = zip.getEntry(name) ?: return false
        destination.parentFile?.mkdirs()
        return runCatching {
            zip.getInputStream(entry).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            destination.length() > 0
        }.getOrElse { error ->
            AppLog.w("LocalArchive", "extract page $pageNumber of ${zip.name} failed: ${error.message}")
            destination.delete()
            false
        }
    }

    override fun close() {
        runCatching { zip.close() }
    }

    companion object {
        fun open(file: File): LocalArchive? = runCatching { LocalArchive(ZipFile(file)) }
            .getOrElse { error ->
                AppLog.w("LocalArchive", "open ${file.name} failed: ${error.message}")
                null
            }
    }
}

/** PDF page access: `PdfRenderer` per operation, because the native renderer is not shareable. */
object LocalPdf {
    fun pageCount(file: File): Int = runCatching {
        PdfDocumentHolder(file).use { it.pageCount }
    }.getOrElse { error ->
        AppLog.w("LocalPdf", "page count of ${file.name} failed: ${error.message}")
        0
    }

    /**
     * Rasterize [pageNumber] into [destination] as a JPEG. A fresh holder per page keeps no native
     * file descriptor alive between pages; the cost is one open per rendered page, which is the same
     * trade the offline PDF path already makes.
     */
    fun renderPage(file: File, pageNumber: Int, destination: File, targetWidth: Int = 1600): Boolean =
        runCatching {
            PdfDocumentHolder(file).use { holder ->
                val bitmap = holder.renderPage(pageNumber - 1, targetWidth) ?: return@use false
                try {
                    destination.parentFile?.mkdirs()
                    destination.outputStream().use { output ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, output)
                    }
                } finally {
                    bitmap.recycle()
                }
                destination.length() > 0
            }
        }.getOrElse { error ->
            AppLog.w("LocalPdf", "render page $pageNumber of ${file.name} failed: ${error.message}")
            destination.delete()
            false
        }
}

/**
 * Page ordering for archive entries: compares digit runs numerically, everything else
 * case-insensitively. `chapter 2/10.jpg` therefore sorts after `chapter 2/9.jpg`, not before it.
 */
internal object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var endA = i
                while (endA < a.length && a[endA].isDigit()) endA++
                var endB = j
                while (endB < b.length && b[endB].isDigit()) endB++
                val numberA = a.substring(i, endA).trimStart('0')
                val numberB = b.substring(j, endB).trimStart('0')
                val byLength = numberA.length.compareTo(numberB.length)
                if (byLength != 0) return byLength
                val byValue = numberA.compareTo(numberB)
                if (byValue != 0) return byValue
                i = endA
                j = endB
                continue
            }
            val lowerA = ca.lowercaseChar()
            val lowerB = cb.lowercaseChar()
            if (lowerA != lowerB) return lowerA.compareTo(lowerB)
            i++
            j++
        }
        return (a.length - i).compareTo(b.length - j)
    }
}

/** Aspect ratio of an image file, read from its header only (no full decode). */
internal fun imageSize(file: File): Pair<Int, Int>? = runCatching {
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(file.path, options)
    if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
}.getOrNull()

/** Page count of a local book file; 0 when the file is unreadable (the caller fails closed). */
fun pageCountOf(file: File, mediaType: String): Int = when {
    LocalBookFormat.isArchive(mediaType) -> LocalArchive.open(file)?.use { it.pageCount } ?: 0
    LocalBookFormat.isPdf(mediaType) -> LocalPdf.pageCount(file)
    LocalBookFormat.isEpub(mediaType) -> LocalEpub.parse(file)?.pageCount ?: 0
    else -> 0
}

/** Rounded page width for a cover, so a small import does not store a full-size page. */
internal fun coverWidth(original: Pair<Int, Int>?, fallback: Int = 480): Int =
    original?.first?.takeIf { it in 1..fallback } ?: fallback

internal fun scaledHeight(width: Int, height: Int, targetWidth: Int): Int =
    (targetWidth * height.toFloat() / width).roundToInt().coerceAtLeast(1)

/** IOException wrapper so the worker can tell "retry later" from "this file is unusable". */
class LocalContentException(message: String, cause: Throwable? = null) : IOException(message, cause)
