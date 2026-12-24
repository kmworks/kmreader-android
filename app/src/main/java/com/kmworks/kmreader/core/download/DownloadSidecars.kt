package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.epub.EpubManifestDto
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Sidecar files saved beside the downloaded content for iOS-parity offline reading:
 * - [DownloadMeta.PAGES_FILE]: the `/api/v1/books/{id}/pages` metadata (`PageDto` list), whose
 *   `fileName` points directly at the page image inside a container such as `book.epub` (iOS
 *   `BookStorageLayout.writeArchivePagesSidecar` + `page.fileName` lookup).
 * - [DownloadMeta.DIVINA_MANIFEST_FILE]: the `divina+json` manifest whose `toc` and `readingOrder`
 *   feed the page reader's table of contents (iOS persisted book TOC via `updateBookTOC`).
 *
 * Pure JVM (File + kotlinx.serialization) so encoding/decoding is unit-testable without Android.
 */
object DownloadSidecars {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val pagesSerializer = ListSerializer(PageDto.serializer())

    /** Serializes `.part` writes: DownloadWorker and an online TOC cache fill can target one directory. */
    private val writeLock = Any()

    fun writePages(dir: File, pages: List<PageDto>): Boolean =
        writeAtomic(File(dir, DownloadMeta.PAGES_FILE), json.encodeToString(pagesSerializer, pages))

    fun readPages(dir: File): List<PageDto> {
        val file = File(dir, DownloadMeta.PAGES_FILE).takeIf { it.isFile } ?: return emptyList()
        return runCatching { json.decodeFromString(pagesSerializer, file.readText()) }.getOrDefault(emptyList())
    }

    fun writeDivinaManifest(dir: File, manifest: EpubManifestDto): Boolean =
        writeAtomic(File(dir, DownloadMeta.DIVINA_MANIFEST_FILE), json.encodeToString(EpubManifestDto.serializer(), manifest))

    fun readDivinaManifest(dir: File): EpubManifestDto? {
        val file = File(dir, DownloadMeta.DIVINA_MANIFEST_FILE).takeIf { it.isFile } ?: return null
        return runCatching { json.decodeFromString(EpubManifestDto.serializer(), file.readText()) }.getOrNull()
    }

    private fun writeAtomic(target: File, content: String): Boolean = synchronized(writeLock) {
        runCatching {
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, target.name + DownloadMeta.PART_SUFFIX)
            part.writeText(content)
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            true
        }.getOrDefault(false)
    }
}

/**
 * Maps saved `/pages` metadata (`PageDto.number` + `fileName`) to actual zip entry names, mirroring
 * iOS `BookContentStore.archivedPageData` (exact `fileName` first, then normalized archive path).
 */
internal fun resolveArchivePageEntries(
    pages: List<PageDto>,
    zipEntryNames: List<String>,
): Map<Int, String> {
    if (pages.isEmpty() || zipEntryNames.isEmpty()) return emptyMap()
    val exact = zipEntryNames.toSet()
    val byNormalized = LinkedHashMap<String, String>()
    val byLowerNormalized = LinkedHashMap<String, String>()
    val byLenient = LinkedHashMap<String, String>()
    val byLowerLenient = LinkedHashMap<String, String>()
    zipEntryNames.forEach { name ->
        normalizedEntryPath(name)?.let { key ->
            byNormalized.putIfAbsent(key, name)
            byLowerNormalized.putIfAbsent(key.lowercase(), name)
        }
        val lenientKey = lenientEntryPath(name)
        byLenient.putIfAbsent(lenientKey, name)
        byLowerLenient.putIfAbsent(lenientKey.lowercase(), name)
    }
    val result = LinkedHashMap<Int, String>()
    pages.sortedBy { it.number }.forEach { page ->
        val rawName = page.fileName
        if (rawName.isEmpty()) return@forEach
        val trimmed = rawName.trim()
        // iOS tries page.fileName verbatim first, then normalizeArchivePath. The URI/percent-decoded
        // lookup is only a last-resort fallback: using it first truncates real `#` in entry names and
        // would collapse entries such as `p#1.jpg` and `p#2.jpg` onto one key.
        val matched = rawName.takeIf { it in exact }
            ?: trimmed.takeIf { it in exact }
            ?: normalizedEntryPath(rawName)?.let(byNormalized::get)
            ?: normalizedEntryPath(trimmed)?.let { key -> byNormalized[key] ?: byLowerNormalized[key.lowercase()] }
            ?: byLenient[lenientEntryPath(rawName)] ?: byLowerLenient[lenientEntryPath(rawName).lowercase()]
            ?: byLenient[lenientEntryPath(trimmed)] ?: byLowerLenient[lenientEntryPath(trimmed).lowercase()]
        if (matched != null) result.putIfAbsent(page.number, matched)
    }
    return result
}

/**
 * iOS `BookStorageLayout.normalizeArchivePath`: replaces U+FFFD with `?`, treats `/` and `\` as
 * separators, skips empty/`.` segments, rejects paths escaping above root via `..`, and never
 * percent-decodes or strips `#`/`?` (zip entry names are literal strings, not URLs).
 */
private fun normalizedEntryPath(raw: String): String? {
    val parts = ArrayDeque<String>()
    for (part in raw.replace('\uFFFD', '?').split('/', '\\')) {
        when (part) {
            "", "." -> Unit
            ".." -> {
                if (parts.isEmpty()) return null
                parts.removeLast()
            }
            else -> parts.addLast(part)
        }
    }
    return if (parts.isEmpty()) null else parts.joinToString("/")
}

/** Extra leniency for server paths that were percent-encoded or carried a URL fragment/query. */
private fun lenientEntryPath(raw: String): String {
    val uriPath = runCatching { URI(raw).rawPath ?: raw }.getOrDefault(raw)
    val decoded = runCatching {
        URLDecoder.decode(uriPath.replace("+", "%2B"), StandardCharsets.UTF_8.name())
    }.getOrDefault(uriPath)
    val parts = ArrayDeque<String>()
    decoded.replace('\\', '/').split('/').forEach { part ->
        when (part) {
            "", "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts.addLast(part)
        }
    }
    return parts.joinToString("/")
}
