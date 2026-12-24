package com.kmworks.kmreader.core.download

import java.io.File

/**
 * `meta.txt` of one download directory.
 *
 * Layout (`key=value` per line): `title`, `pageCount`, and — for downloads created since the
 * kind-aware downloader — `kind` and `format`. Directories written by older versions only have
 * `title`/`pageCount`; they parse as [DownloadKind.Pages] with [DownloadSpec.FORMAT_IMAGES].
 *
 * A completed download also keeps its book cover as [COVER_FILE] and its metadata as [SNAPSHOT_FILE]
 * next to the content, so neither the offline list nor the detail page has to ask whichever server
 * happens to be active for a book downloaded from another one.
 */
data class DownloadMeta(
    val title: String?,
    val pageCount: Int,
    val kind: DownloadKind,
    val format: String,
    /** Owning session namespace; blank for directories written before instance ownership was recorded. */
    val cacheNamespace: String = "",
) {
    /** Container extension of a single-file download (`pdf`, `epub`, `cbz`); unused for page downloads. */
    val fileFormat: String
        get() = format.ifBlank { if (kind == DownloadKind.Pages) DownloadSpec.FORMAT_IMAGES else "bin" }

    /** The downloaded container of a single-file download, when present and non-empty. */
    fun contentFile(dir: File): File? =
        if (kind == DownloadKind.Pages) {
            null
        } else {
            File(dir, fileName(fileFormat)).takeIf { it.isFile && it.length() > 0 }
        }

    /** All page images on disk (legacy directories keep them in the download directory root). */
    fun pageFiles(dir: File): List<File> =
        dir.listFiles().orEmpty().filter { it.isPageFile() }

    /** The locally saved cover, when the download has one. */
    fun coverFile(dir: File): File? =
        File(dir, COVER_FILE).takeIf { it.isFile && it.length() > 0L }

    /** Legacy unowned directories retain the old best-effort behavior; owned ones never cross instances. */
    fun isUsableWith(cacheNamespace: String): Boolean =
        this.cacheNamespace.isBlank() || this.cacheNamespace == cacheNamespace

    /** A download is complete when every page is present, or the single file is present. */
    fun isComplete(dir: File): Boolean = when (kind) {
        DownloadKind.Pages -> pageCount > 0 && pageFiles(dir).size >= pageCount
        else -> contentFile(dir) != null
    }

    companion object {
        const val PART_SUFFIX = ".part"

        /** Cover image saved with the download; not a page and not part of the content file. */
        const val COVER_FILE = "cover.img"

        /**
         * Cached book metadata (a serialized `BookDto`) saved with the download. Not content either:
         * a page scan that counted it would let an incomplete download look one page fuller.
         */
        const val SNAPSHOT_FILE = "book.json"

        /** Saved `/pages` metadata (`PageDto` list) used to map page numbers into a container. */
        const val PAGES_FILE = "pages.json"

        /** Saved `divina+json` manifest (TOC + readingOrder) mirroring iOS's persisted book TOC. */
        const val DIVINA_MANIFEST_FILE = "divina-manifest.json"

        private fun File.isPageFile(): Boolean =
            isFile &&
                name.substringBefore('.').toIntOrNull() != null &&
                name != COVER_FILE &&
                name != SNAPSHOT_FILE &&
                name != PAGES_FILE &&
                name != DIVINA_MANIFEST_FILE &&
                !name.endsWith(PART_SUFFIX) &&
                name != DownloadWorker.META_FILE

        fun read(dir: File): DownloadMeta? {
            val file = File(dir, DownloadWorker.META_FILE).takeIf { it.isFile } ?: return null
            val props = file.readLines().mapNotNull { line ->
                val index = line.indexOf('=')
                if (index > 0) line.substring(0, index) to line.substring(index + 1) else null
            }.toMap()
            val pageCount = props["pageCount"]?.toIntOrNull() ?: return null
            return DownloadMeta(
                title = props["title"],
                pageCount = pageCount,
                kind = DownloadKind.fromMeta(props["kind"]),
                format = props["format"].orEmpty(),
                cacheNamespace = props["cacheNamespace"].orEmpty(),
            )
        }

        fun write(
            dir: File,
            title: String,
            pageCount: Int,
            kind: DownloadKind,
            format: String,
            cacheNamespace: String = "",
        ) {
            File(dir, DownloadWorker.META_FILE).writeText(
                buildString {
                    append("title=").append(title).append('\n')
                    append("pageCount=").append(pageCount).append('\n')
                    append("kind=").append(kind.metaValue).append('\n')
                    append("format=").append(format).append('\n')
                    if (cacheNamespace.isNotBlank()) {
                        append("cacheNamespace=").append(cacheNamespace).append('\n')
                    }
                },
            )
        }

        /** Container file name of a single-file download. */
        fun fileName(format: String): String = "book.$format"

        /** Number of fully written page files in a download directory (partials, cover and meta excluded). */
        fun pageFileCount(dir: File): Int =
            dir.listFiles().orEmpty().count { it.isPageFile() }
    }
}
