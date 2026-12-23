package com.kmworks.kmreader.core.local.content

import com.kmworks.kmreader.core.image.BundledImageDecoder
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.pdf.PdfDocumentHolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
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
    /** iOS' CBR media type; both `.cbr` and `.rar` project to it, exactly as on iOS. */
    const val MEDIA_TYPE_CBR = "application/vnd.comicbook-rar"
    const val MEDIA_TYPE_PDF = "application/pdf"
    const val MEDIA_TYPE_EPUB = "application/epub+zip"

    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic", "heif", "jxl",
    )

    /** Providers disagree on a RAR's MIME; the extension still wins, but a bare MIME can name one. */
    private val rarMimeTypes = setOf(
        MEDIA_TYPE_CBR,
        "application/vnd.rar",
        "application/x-rar-compressed",
        "application/x-rar",
        "application/rar",
        "application/x-cbr",
    )

    /** Media type the readers dispatch on; null when the file is not a supported book. */
    fun mediaTypeFor(fileName: String, fallbackMime: String? = null): String? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return when (extension) {
            "cbz" -> MEDIA_TYPE_CBZ
            "zip" -> MEDIA_TYPE_ZIP
            "cbr", "rar" -> MEDIA_TYPE_CBR
            "pdf" -> MEDIA_TYPE_PDF
            "epub" -> MEDIA_TYPE_EPUB
            else -> when (fallbackMime) {
                MEDIA_TYPE_CBZ, MEDIA_TYPE_ZIP, MEDIA_TYPE_PDF, MEDIA_TYPE_EPUB -> fallbackMime
                in rarMimeTypes -> MEDIA_TYPE_CBR
                else -> null
            }
        }
    }

    fun isArchive(mediaType: String): Boolean = isZip(mediaType) || isCbr(mediaType)

    fun isZip(mediaType: String): Boolean = mediaType == MEDIA_TYPE_CBZ || mediaType == MEDIA_TYPE_ZIP

    fun isCbr(mediaType: String): Boolean = mediaType == MEDIA_TYPE_CBR

    fun isPdf(mediaType: String): Boolean = mediaType == MEDIA_TYPE_PDF

    fun isEpub(mediaType: String): Boolean = mediaType == MEDIA_TYPE_EPUB

    fun isImageEntry(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in imageExtensions
}

/**
 * Normalizes an archive entry path for matching and display. RAR creators on Windows write `\`
 * separators and absolute paths; neither is a valid page name for the reader's lookup.
 * Returns null for hidden/system entries and for anything that tries to leave the archive.
 */
internal fun normalizedArchiveName(raw: String?): String? {
    val name = raw?.replace('\\', '/')?.removePrefix("./")?.trimStart('/') ?: return null
    if (name.isEmpty() || name == ".." || name.startsWith("../") || name.contains("/../")) return null
    val leaf = name.substringAfterLast('/')
    if (leaf.startsWith(".") || name.startsWith("__MACOSX/")) return null
    return name
}

/** A ComicInfo document is kilobytes; a bigger one is a payload, not metadata. */
internal const val MAX_COMIC_INFO_BYTES = 1024 * 1024

/** ComicInfo is metadata, not a page; a huge file pretending to be one is refused. */
internal fun InputStream.readBytesCapped(limit: Int): ByteArray? {
    val output = ByteArrayOutputStream()
    val chunk = ByteArray(16 * 1024)
    while (true) {
        val read = read(chunk)
        if (read < 0) break
        if (output.size() + read > limit) return null
        output.write(chunk, 0, read)
    }
    return output.toByteArray()
}

/**
 * One archive (CBZ/ZIP/CBR) opened for reading.
 *
 * Entries are sorted the way a reader expects ("page 2" before "page 10"), and hidden/system
 * entries (`__MACOSX`, dot files) are ignored: they are never pages and would otherwise shift every
 * page number on a macOS-made archive. ZIP keeps `ZipFile` (random access, no native dependency);
 * RAR goes through the same libarchive engine the iOS app uses.
 */
interface LocalArchive : AutoCloseable {
    /** Image entries in reading order. */
    val entries: List<String>
    val pageCount: Int get() = entries.size

    fun entryName(pageNumber: Int): String? = entries.getOrNull(pageNumber - 1)

    /** `ComicInfo.xml` bytes, or null when absent or unreasonably large. */
    fun comicInfoBytes(limit: Int): ByteArray?

    /** Copy one page to [destination]; false when the entry is missing or the copy fails. */
    fun extract(pageNumber: Int, destination: File): Boolean

    companion object {
        fun open(file: File, mediaType: String): LocalArchive? = when {
            LocalBookFormat.isCbr(mediaType) -> LocalRarArchive.open(file)
            LocalBookFormat.isZip(mediaType) -> ZipLocalArchive.open(file)
            else -> null
        }
    }
}

private class ZipLocalArchive(private val zip: ZipFile) : LocalArchive {

    override val entries: List<String> = zip.entries().asSequence()
        .filter { !it.isDirectory }
        .map { it.name }
        .filter { name ->
            val leaf = name.substringAfterLast('/')
            !leaf.startsWith(".") && !name.startsWith("__MACOSX/") && LocalBookFormat.isImageEntry(leaf)
        }
        .sortedWith(NaturalOrder)
        .toList()

    override fun comicInfoBytes(limit: Int): ByteArray? = runCatching {
        val entry = zip.entries().asSequence().firstOrNull { candidate ->
            !candidate.isDirectory &&
                candidate.name.substringAfterLast('/').equals("ComicInfo.xml", ignoreCase = true)
        } ?: return null
        zip.getInputStream(entry).use { it.readBytesCapped(limit) }
    }.getOrNull()

    override fun extract(pageNumber: Int, destination: File): Boolean {
        val name = entryName(pageNumber) ?: return false
        val entry = zip.getEntry(name) ?: return false
        destination.parentFile?.mkdirs()
        return runCatching {
            zip.getInputStream(entry).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            destination.length() > 0
        }.getOrElse { error ->
            AppLog.w(TAG, "extract page $pageNumber of ${zip.name} failed: ${error.message}")
            destination.delete()
            false
        }
    }

    override fun close() {
        runCatching { zip.close() }
    }

    companion object {
        private const val TAG = "LocalArchive"

        fun open(file: File): ZipLocalArchive? = runCatching { ZipLocalArchive(ZipFile(file)) }
            .getOrElse { error ->
                AppLog.w(TAG, "open ${file.name} failed: ${error.message}")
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

/**
 * Dimensions of an image file without decoding pixels. HEIF/AVIF / JXL use their bundled `getSize`
 * (which needs the file's bytes but only parses its header); other formats use `BitmapFactory` bounds.
 */
internal fun imageSize(file: File): Pair<Int, Int>? = runCatching {
    if (BundledImageDecoder.isSupported(file)) return@runCatching BundledImageDecoder.sizeOf(file)
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(file.path, options)
    if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
}.getOrNull()

/** Page count of a local book file; 0 when the file is unreadable (the caller fails closed). */
fun pageCountOf(file: File, mediaType: String): Int = when {
    LocalBookFormat.isArchive(mediaType) -> LocalArchive.open(file, mediaType)?.use { it.pageCount } ?: 0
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
