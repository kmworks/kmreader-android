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
    /** Original server media type, or a kind/format fallback for downloads that predate its persistence. */
    val mediaType: String = "",
    /** Original Komga flag; required to keep comic EPUBs in DIVINA while WebPub EPUBs use the book reader. */
    val epubDivinaCompatible: Boolean = false,
    /** Owning series DTO id (recorded at enqueue time when the call site knew it); lets the row open the series detail. */
    val seriesDtoId: String? = null,
    /** Cover saved with the download; shown instead of the active server's thumbnail so a server switch cannot blank it. */
    val coverFile: File? = null,
)
