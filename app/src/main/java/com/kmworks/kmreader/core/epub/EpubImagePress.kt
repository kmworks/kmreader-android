package com.kmworks.kmreader.core.epub

import org.json.JSONObject

/**
 * Long-press payload reported by the page JS when a finger rests on an image.
 *
 * The page sends the image's `currentSrc` — the URL the WebView actually resolved, i.e. the fake
 * origin the reader intercepts — plus its alt text. Only in-archive resources are accepted: a
 * `data:` URL or a remote image has no href this reader could re-fetch, and the menu would offer
 * two actions that both fail. Everything here is defensive, like [EpubFootnote]: the bridge is a
 * plain string channel and a malformed payload must never crash the reader.
 */
internal object EpubImagePress {

    /** Alt text is only a menu label; a hostile document could send megabytes of it. */
    const val MAX_ALT_CHARS = 160

    fun parse(
        json: String,
        /** Maps a page URL back to an archive href; injected so the parse stays testable off-device
         *  ([EpubWeb.hrefFromUrl] goes through `android.net.Uri`). */
        hrefOf: (String) -> String? = EpubWeb::hrefFromUrl,
    ): EpubImageTarget? {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return null
        }
        val src = root.optString("src").trim()
        if (src.isEmpty()) return null
        // Null for anything that is not this reader's fake origin (data:, blob:, http(s) elsewhere).
        val href = hrefOf(src) ?: return null
        return EpubImageTarget(
            href = href,
            alt = root.optString("alt").trim().take(MAX_ALT_CHARS),
        )
    }
}

/**
 * An in-archive image the user long-pressed.
 *
 * [href] is the normalized archive path (`chapter01/plate.jpg`), which is exactly what
 * [com.kmworks.kmreader.ui.reader.EpubReaderViewModel.fetchResource] takes: the viewer and the
 * save path read the same bytes the page itself was painted from, offline copy included.
 */
internal data class EpubImageTarget(val href: String, val alt: String) {

    /** File name part of the href, for the saved copy (`plate.jpg`). */
    val fileName: String get() = href.substringAfterLast('/').substringBefore('?')
}
