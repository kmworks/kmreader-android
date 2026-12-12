package com.kmworks.kmreader.core.local.content

import com.kmworks.kmreader.core.logging.AppLog
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * RAR/CBR pages through libarchive — the same engine iOS uses (`ArchiveExtractionService`).
 *
 * libarchive exposes a C-style cursor: one handle per read, entries walked in archive order, and
 * every entry's data must be consumed or skipped before advancing. A handle is never kept across
 * calls, so a page request opens the archive once and extracts only the page it needs. Derived
 * pages are cached by [LocalPageProvider], so the extra walk happens once per page, not per frame.
 *
 * Encrypted RAR (especially RAR5) fails closed: a book that cannot be read is not imported, which
 * is the same answer iOS gives for a password-protected archive.
 */
internal class LocalRarArchive private constructor(
    private val file: File,
    override val entries: List<String>,
) : LocalArchive {

    override fun comicInfoBytes(limit: Int): ByteArray? = useArchive(file) { archive ->
        findEntry(archive, COMIC_INFO_NAME, ignoreCase = true) { readEntryBytes(archive, limit) }
    }

    override fun extract(pageNumber: Int, destination: File): Boolean {
        val name = entryName(pageNumber) ?: return false
        destination.parentFile?.mkdirs()
        val copied = useArchive(file) { archive ->
            findEntry(archive, name) { copyEntryData(archive, destination) }
        } ?: false
        if (!copied) destination.delete()
        return copied
    }

    /** No cursor is held between calls; every operation opens and frees its own handle. */
    override fun close() = Unit

    companion object {
        const val TAG = "LocalRar"
        const val BLOCK_SIZE = 64 * 1024L
        const val DATA_BUFFER_SIZE = 64 * 1024

        /** Larger than any comic page; a corrupt entry cannot fill the device. */
        const val MAX_PAGE_BYTES = 256 * 1024 * 1024L
        const val COMIC_INFO_NAME = "ComicInfo.xml"

        val charsetBytes = "UTF-8".toByteArray(StandardCharsets.UTF_8)

        fun open(file: File): LocalArchive? {
            val entries = readEntries(file) ?: return null
            if (entries.isEmpty()) return null
            return LocalRarArchive(file, entries)
        }

        private fun <T> useArchive(file: File, block: (Long) -> T?): T? {
            val archive = try {
                Archive.readNew()
            } catch (error: Exception) {
                AppLog.w(TAG, "create reader for ${file.name} failed: ${error.message}")
                return null
            }
            return try {
                Archive.setCharset(archive, charsetBytes)
                Archive.readSupportFilterAll(archive)
                Archive.readSupportFormatAll(archive)
                Archive.readOpenFileName(
                    archive,
                    file.path.toByteArray(StandardCharsets.UTF_8),
                    BLOCK_SIZE,
                )
                block(archive)
            } catch (error: ArchiveException) {
                AppLog.w(TAG, "read ${file.name} failed (${error.code}): ${error.message}")
                null
            } catch (error: Exception) {
                AppLog.w(TAG, "read ${file.name} failed: ${error.message}")
                null
            } finally {
                runCatching { Archive.free(archive) }
            }
        }

        private fun readEntries(file: File): List<String>? = useArchive(file) { archive ->
            val names = mutableListOf<String>()
            var entry = Archive.readNextHeader(archive)
            while (entry != 0L) {
                val path = normalizedArchiveName(ArchiveEntry.pathnameUtf8(entry))
                if (isFileEntry(entry) && path != null &&
                    LocalBookFormat.isImageEntry(path.substringAfterLast('/'))
                ) {
                    names += path
                }
                Archive.readDataSkip(archive)
                entry = Archive.readNextHeader(archive)
            }
            names.sortedWith(NaturalOrder)
        }

        /** Walk to [name] and hand its data to [consume]; other entries are skipped. */
        private fun <T> findEntry(
            archive: Long,
            name: String,
            ignoreCase: Boolean = false,
            consume: () -> T?,
        ): T? {
            var entry = Archive.readNextHeader(archive)
            while (entry != 0L) {
                if (isFileEntry(entry) &&
                    normalizedArchiveName(ArchiveEntry.pathnameUtf8(entry))
                        .equals(name, ignoreCase = ignoreCase)
                ) {
                    return consume()
                }
                Archive.readDataSkip(archive)
                entry = Archive.readNextHeader(archive)
            }
            return null
        }

        private fun isFileEntry(entry: Long): Boolean =
            ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT != ArchiveEntry.AE_IFDIR

        /** Streams one entry's data into [consume]; false means the consumer hit its byte cap. */
        private fun forEachEntryData(archive: Long, consume: (ByteBuffer) -> Boolean): Boolean {
            val buffer = ByteBuffer.allocateDirect(DATA_BUFFER_SIZE)
            while (true) {
                buffer.clear()
                try {
                    Archive.readData(archive, buffer)
                } catch (error: ArchiveException) {
                    if (error.code == Archive.ERRNO_EOF) return true
                    throw error
                }
                buffer.flip()
                if (!buffer.hasRemaining()) return true
                if (!consume(buffer)) return false
            }
        }

        private fun readEntryBytes(archive: Long, limit: Int): ByteArray? {
            val output = ByteArrayOutputStream()
            val complete = forEachEntryData(archive) { buffer ->
                if (output.size() + buffer.remaining() > limit) return@forEachEntryData false
                val chunk = ByteArray(buffer.remaining())
                buffer.get(chunk)
                output.write(chunk, 0, chunk.size)
                true
            }
            return if (complete && output.size() > 0) output.toByteArray() else null
        }

        private fun copyEntryData(archive: Long, destination: File): Boolean {
            var written = 0L
            val output: OutputStream = destination.outputStream()
            return try {
                val complete = forEachEntryData(archive) { buffer ->
                    written += buffer.remaining()
                    if (written > MAX_PAGE_BYTES) return@forEachEntryData false
                    val chunk = ByteArray(buffer.remaining())
                    buffer.get(chunk)
                    output.write(chunk)
                    true
                }
                complete && written > 0
            } finally {
                runCatching { output.close() }
            }
        }
    }
}
