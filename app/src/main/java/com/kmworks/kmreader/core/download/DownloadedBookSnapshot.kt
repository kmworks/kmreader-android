package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.logging.AppLog
import java.io.File
import kotlinx.serialization.json.Json

/**
 * Book metadata saved next to a download (`book.json`).
 *
 * A downloaded book keeps its Komga DTO id, so its detail page stayed a pure network read: offline the
 * single-book GET degraded to null and the page fell back to whatever shell it was opened from — no
 * summary, no authors, and a read button that could not say where the reader had left off. The DTO is
 * small, is already `@Serializable`, and is the exact shape the screens speak, so it is stored verbatim:
 * the detail paints this first and the live answer overwrites it whenever the server responds.
 *
 * The snapshot lives with the download (not in the disposable cache database) for the same reason the
 * cover does: it belongs to the book's files and must survive a server switch or a cache wipe.
 */
object DownloadedBookSnapshot {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun read(dir: File): BookDto? {
        val file = File(dir, DownloadMeta.SNAPSHOT_FILE).takeIf { it.isFile } ?: return null
        return runCatching { decode(file.readText()) }.getOrNull()
    }

    /**
     * Stores [dto] unless the same metadata is already there. Returns true when the file changed, so a
     * caller can tell "the server agreed with the cache" from "the cache was refreshed".
     */
    fun write(dir: File, dto: BookDto): Boolean {
        val target = File(dir, DownloadMeta.SNAPSHOT_FILE)
        val encoded = runCatching { encode(dto) }.getOrNull() ?: return false
        if (target.isFile && runCatching { target.readText() }.getOrNull() == encoded) return false
        return runCatching {
            val part = File(dir, target.name + DownloadMeta.PART_SUFFIX)
            part.writeText(encoded)
            // renameTo replacing an existing file is not guaranteed on every file system.
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            true
        }.getOrElse {
            AppLog.w("Download", "book snapshot failed: ${dir.name} (${it.message})")
            false
        }
    }

    fun encode(dto: BookDto): String = json.encodeToString(BookDto.serializer(), dto)

    /** Null when the document is unreadable (a half-written file, or a shape this build does not know). */
    fun decode(raw: String): BookDto? =
        runCatching { json.decodeFromString(BookDto.serializer(), raw) }.getOrNull()
}
