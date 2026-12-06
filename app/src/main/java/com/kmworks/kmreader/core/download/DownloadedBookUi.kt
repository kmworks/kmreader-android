package com.kmworks.kmreader.core.download

import java.io.File

/** Downloaded-book UI model (file scan + meta file). */
data class DownloadedBookUi(
    val bookDtoId: String,
    val title: String,
    val pageCount: Int,
    val sizeBytes: Long,
    /** Owning library id (recorded at enqueue time; null for historical downloads without a record — those show only under "All Libraries"). */
    val libraryId: String? = null,
    /** What was downloaded (legacy directories without a kind read as [DownloadKind.Pages]). */
    val kind: DownloadKind = DownloadKind.Pages,
    /** Container format of a single-file download (`pdf`/`epub`/`cbz`); `images` for page downloads. */
    val format: String = DownloadSpec.FORMAT_IMAGES,
    /** Owning series DTO id (recorded at enqueue time when the call site knew it); lets the row open the series detail. */
    val seriesDtoId: String? = null,
    /** Cover saved with the download; shown instead of the active server's thumbnail so a server switch cannot blank it. */
    val coverFile: File? = null,
) {
    /**
     * Media type rebuilt for an offline [com.kmworks.kmreader.data.Book] shell. The reader route is
     * chosen before another server lookup, so a whole-file EPUB must not fall back to DIVINA merely
     * because its DTO is unreachable. Page downloads keep an unknown type: their original container
     * is not persisted and DIVINA is their intended reader anyway.
     */
    val mediaType: String
        get() = when (kind) {
            DownloadKind.Epub -> "application/epub+zip"
            DownloadKind.Pdf -> "application/pdf"
            DownloadKind.Archive -> if (format.equals("cbz", ignoreCase = true)) {
                "application/vnd.comicbook+zip"
            } else {
                "application/zip"
            }
            DownloadKind.Pages -> ""
        }
}
