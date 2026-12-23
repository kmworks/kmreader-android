package com.kmworks.kmreader.core.epub

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.kmworks.kmreader.core.logging.AppLog
import java.io.File

/**
 * Writes a page image into the device gallery (`Pictures/KMReader`).
 *
 * Two paths, because the app still supports API 28: from Android 10 the scoped MediaStore accepts
 * a write through RELATIVE_PATH and needs no permission at all, while API 28 has no RELATIVE_PATH
 * and therefore needs a real file behind the DATA column — plus the legacy write grant, which the
 * caller must have asked for ([requiresLegacyPermission]). Both paths go through MediaStore so the
 * copy shows up in the gallery instead of an app-private folder the user cannot find.
 */
object EpubImageSaver {

    private const val ALBUM = "KMReader"

    /** API 28 needs WRITE_EXTERNAL_STORAGE for a MediaStore insert; Android 10+ needs nothing. */
    fun requiresLegacyPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /**
     * Saves [bytes] as an image. Runs on the caller's IO dispatcher (MediaStore + disk).
     *
     * Returns false on any failure — a missing resolver row, a full disk, a non-image mime — and
     * leaves no half-written entry behind.
     */
    fun save(context: Context, bytes: ByteArray, mimeType: String, fileName: String): Boolean {
        if (bytes.isEmpty()) return false
        val mime = mimeType.lowercase()
        // SVG is deliberately included: MediaStore accepts it and a colour plate saved from a
        // technical book is usually an SVG. Browsers cannot open it, file managers can.
        if (!mime.startsWith("image/")) return false
        val name = displayName(fileName, mime)
        val resolver = context.contentResolver

        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
            }
            val collection: Uri
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$ALBUM",
                )
                values.put(MediaStore.MediaColumns.IS_PENDING, 1)
                collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    ALBUM,
                )
                if (!dir.isDirectory && !dir.mkdirs()) return false
                @Suppress("DEPRECATION")
                values.put(MediaStore.MediaColumns.DATA, File(dir, name).absolutePath)
                collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val uri = resolver.insert(collection, values) ?: return false
            val written = runCatching {
                val stream = resolver.openOutputStream(uri) ?: return@runCatching false
                stream.use {
                    it.write(bytes)
                    it.flush()
                }
                true
            }.getOrDefault(false)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Publish the pending row, or drop it: an IS_PENDING entry left behind is
                // invisible to the gallery and never cleaned up.
                if (written) {
                    val publish = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(uri, publish, null, null)
                } else {
                    resolver.delete(uri, null, null)
                }
            } else if (!written) {
                resolver.delete(uri, null, null)
            }
            written
        }.onFailure { AppLog.e(TAG, "save failed for $fileName: ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * Display name for the saved copy: the archive file name with the extension the mime type
     * implies. The href's own extension is dropped first — EPUBs are full of `.jpeg`/`.JPG`
     * spellings, and a name whose extension disagrees with the stored bytes confuses galleries.
     */
    internal fun displayName(fileName: String, mimeType: String): String {
        val base = fileName.substringAfterLast('/').substringBeforeLast('.').trim()
        val safe = base.filter { it.isLetterOrDigit() || it in "-_ .()" }.trim().trim('.')
        return "${safe.ifEmpty { "image" }}.${extensionFor(mimeType)}"
    }

    /** Extension for a supported image mime; unknown image types fall back to `.jpg`. */
    internal fun extensionFor(mimeType: String): String = when (mimeType.lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        "image/avif" -> "avif"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/jxl" -> "jxl"
        "image/svg+xml" -> "svg"
        else -> "jpg"
    }

    private const val TAG = "EpubImage"
}
