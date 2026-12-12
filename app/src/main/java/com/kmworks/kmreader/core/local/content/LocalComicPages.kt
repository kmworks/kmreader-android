package com.kmworks.kmreader.core.local.content

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * JSON codec for a local comic EPUB's page list (`local_books.comicPagesJson`).
 *
 * `null` means "not analysed yet"; `"[]"` means "analysed, not a comic". Keeping the two apart is
 * what lets the one-time backfill terminate: a novel EPUB is parsed once and never again, the same
 * sentinel iOS uses (`epubDivinaCompatible == nil`).
 *
 * The list is persisted at import/scan time so routing (`epubDivinaCompatible`) and reading
 * (`LocalPageProvider`) consume the same answer instead of re-running the heuristic on every open.
 */
object LocalComicPages {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Wire(val href: String, val mediaType: String)

    /** Serialized pages; an empty list is written as `"[]"`, never as `null`. */
    fun encode(pages: List<LocalEpub.ComicPage>): String =
        json.encodeToString(pages.map { Wire(it.href, it.mediaType) })

    /** Decoded pages; `null` and an empty list both answer empty. */
    fun decode(raw: String?): List<LocalEpub.ComicPage> =
        raw?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString<List<Wire>>(it) }.getOrNull() }
            ?.map { LocalEpub.ComicPage(href = it.href, mediaType = it.mediaType) }
            .orEmpty()
}
