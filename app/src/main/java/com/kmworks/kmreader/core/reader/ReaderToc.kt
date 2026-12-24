package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.epub.EpubLinkDto
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * One entry of the generic reader's in-book table of contents.
 * [pageIndex] is zero-based (mirrors iOS `ReaderTOCEntry.pageIndex`); [pageNumber] is its 1-based label.
 * [id] is a deterministic path key ("0", "0.2", …) so Compose keys and selection sets survive rebuilds.
 */
data class ReaderTocEntry(
    val id: String,
    val title: String,
    val pageIndex: Int,
    val children: List<ReaderTocEntry> = emptyList(),
) {
    val pageNumber: Int get() = pageIndex + 1
}

/** Media profile bucket used by iOS `ReaderContentService.loadTableOfContents`. */
enum class ReaderPageTocProfile { PDF, EPUB, DIVINA }

/** Maps a book media MIME type to the Komga mediaProfile (`PDF` / `EPUB` / `DIVINA`). */
fun readerPageTocProfile(mediaType: String): ReaderPageTocProfile {
    val normalized = mediaType.lowercase()
    return when {
        "pdf" in normalized -> ReaderPageTocProfile.PDF
        "epub" in normalized -> ReaderPageTocProfile.EPUB
        else -> ReaderPageTocProfile.DIVINA
    }
}

/** One visible row of a flattened tree for LazyColumn rendering. */
data class ReaderTocRow(
    val entry: ReaderTocEntry,
    val level: Int,
)

/**
 * Current-entry highlight and scroll target for the TOC sheet (mirrors iOS `ReaderTOCSelection`).
 * Every matched ancestor is included in [entryIds]; the outermost match is the [scrollTargetId].
 */
data class ReaderTocSelection(
    val entryIds: Set<String>,
    val scrollTargetId: String?,
) {
    companion object {
        val Empty = ReaderTocSelection(emptySet(), null)

        /**
         * Mirrors iOS `ReaderTOCSelection.resolve(in:currentPageIndex:)`: at each level a sibling
         * owns `[entry.pageIndex, nextSibling.pageIndex)`; on a match descend into its children.
         */
        fun resolve(entries: List<ReaderTocEntry>, currentPageIndex: Int): ReaderTocSelection {
            if (entries.isEmpty()) return Empty
            val selected = mutableSetOf<String>()
            var currentEntries = entries
            var scrollTargetId: String? = null
            while (currentEntries.isNotEmpty()) {
                var found = false
                for ((index, entry) in currentEntries.withIndex()) {
                    val nextPageIndex = currentEntries.getOrNull(index + 1)?.pageIndex ?: Int.MAX_VALUE
                    if (currentPageIndex >= entry.pageIndex && currentPageIndex < nextPageIndex) {
                        selected.add(entry.id)
                        if (scrollTargetId == null) scrollTargetId = entry.id
                        if (entry.children.isNotEmpty()) {
                            currentEntries = entry.children
                            found = true
                            break
                        }
                        return ReaderTocSelection(selected, scrollTargetId)
                    }
                }
                if (!found) break
            }
            return ReaderTocSelection(selected, scrollTargetId)
        }
    }
}

/** Flattens [entries] according to [expandedIds] in pre-order. */
fun flattenReaderToc(
    entries: List<ReaderTocEntry>,
    expandedIds: Set<String>,
): List<ReaderTocRow> {
    val rows = mutableListOf<ReaderTocRow>()
    fun append(list: List<ReaderTocEntry>, level: Int) {
        for (entry in list) {
            rows.add(ReaderTocRow(entry, level))
            if (entry.children.isNotEmpty() && entry.id in expandedIds) {
                append(entry.children, level + 1)
            }
        }
    }
    append(entries, 0)
    return rows
}

/**
 * Expands every matched ancestor so the deepest current entry is visible on first open
 * (equivalent to iOS `DivinaTOCSheetView.shouldExpand`, which expands when a descendant is selected).
 */
fun initialReaderTocExpanded(selection: ReaderTocSelection): Set<String> = selection.entryIds

/**
 * Pure outline node intermediate so the PDF outline → TOC rules can be unit-tested on the JVM without
 * loading PDFBox (mirrors the destination/action split of iOS `PdfReaderViewModel.pageIndex`).
 */
data class PdfOutlineNode(
    val label: String?,
    val pageIndex: Int?,
    val children: List<PdfOutlineNode> = emptyList(),
)

/**
 * Builds TOC entries from PDF outline nodes (mirrors iOS `PdfReaderViewModel.buildTOCEntry`):
 * - an item's page index is its own destination/action page, falling back to its first resolved child's;
 * - items with neither (or outside `[0, pageCount)`) are skipped;
 * - a blank label falls back to [fallbackPageTitle] with the 1-based page number.
 */
fun buildReaderTocFromPdfOutline(
    nodes: List<PdfOutlineNode>,
    pageCount: Int,
    fallbackPageTitle: (Int) -> String,
): List<ReaderTocEntry> {
    fun build(list: List<PdfOutlineNode>, parentPath: String): List<ReaderTocEntry> {
        val result = mutableListOf<ReaderTocEntry>()
        list.forEachIndexed { index, node ->
            val path = if (parentPath.isEmpty()) "$index" else "$parentPath.$index"
            val children = build(node.children, path)
            val ownPage = node.pageIndex?.takeIf { it >= 0 && (pageCount <= 0 || it < pageCount) }
            val pageIndex = ownPage ?: children.firstOrNull()?.pageIndex ?: return@forEachIndexed
            val trimmed = node.label.orEmpty().trim()
            val title = if (trimmed.isEmpty()) fallbackPageTitle(pageIndex + 1) else trimmed
            result.add(ReaderTocEntry(id = path, title = title, pageIndex = pageIndex, children = children))
        }
        return result
    }
    return build(nodes, "")
}

/**
 * Manifest `toc` → page-indexed TOC (mirrors iOS `ReaderManifestService.parseTOC`, plus the PDF
 * outline container rule that a childless-page parent inherits its first resolved child's page).
 */
object ReaderManifestToc {
    /**
     * Canonical lookup key for a manifest href: resolves relative links against [baseUrl], normalizes
     * dot segments and decodes percent-encoding so `a%20b.jpg` and `a b.jpg` match. Fragments are ignored
     * for page identity (page-level fragment parameters are handled separately by [pageFromParameters]).
     */
    fun canonicalHref(href: String?, baseUrl: String?): String? {
        val trimmed = href?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val withoutFragment = trimmed.substringBefore('#')
        if (withoutFragment.isEmpty()) return null
        val uri = runCatching {
            val parsed = URI(withoutFragment)
            when {
                parsed.isAbsolute -> parsed.normalize()
                !baseUrl.isNullOrBlank() -> {
                    val baseString = if (baseUrl.endsWith('/')) baseUrl else "$baseUrl/"
                    URI(baseString).resolve(parsed).normalize()
                }
                else -> URI(withoutFragment).normalize()
            }
        }.getOrNull()
        val rawPath = uri?.rawPath ?: withoutFragment.substringBefore('?').substringBefore('#')
        val path = decodePercent(rawPath).trimStart('/').let { decoded ->
            if (uri == null) decoded.removePrefix("./") else decoded
        }
        val query = uri?.rawQuery
        return if (query.isNullOrEmpty()) path else "$path?${decodePercent(query)}"
    }

    private val PAGE_PARAM_REGEX = Regex("""(?:[?#&]|^)(?:page|p)=(\d+)(?:&|$)""", RegexOption.IGNORE_CASE)

    /** Fallback page number for `#page=N` / `?page=N` links that do not appear in `readingOrder`. */
    fun pageFromParameters(href: String?, maxPage: Int): Int? {
        val trimmed = href?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val page = PAGE_PARAM_REGEX.find(trimmed)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        if (page < 1) return null
        if (maxPage > 0 && page > maxPage) return null
        return page - 1
    }

    fun parse(
        toc: List<EpubLinkDto>,
        readingOrder: List<EpubLinkDto>,
        baseUrl: String?,
        fallbackPageTitle: (Int) -> String,
    ): List<ReaderTocEntry> {
        if (toc.isEmpty()) return emptyList()
        val hrefToPageIndex = HashMap<String, Int>()
        readingOrder.forEachIndexed { index, link ->
            val key = canonicalHref(link.href, baseUrl)
            if (key != null) hrefToPageIndex.putIfAbsent(key, index)
        }
        fun pageIndexFor(link: EpubLinkDto): Int? {
            // Explicit ?page=N / #page=N must win: canonicalHref drops fragments, so a fragment-only
            // reading order (`file.pdf#page=1`, `#page=2`) would otherwise all map to page 1.
            pageFromParameters(link.href, readingOrder.size)?.let { return it }
            val key = canonicalHref(link.href, baseUrl)
            if (key != null && hrefToPageIndex.containsKey(key)) return hrefToPageIndex[key]
            return null
        }
        fun build(list: List<EpubLinkDto>, parentPath: String): List<ReaderTocEntry> {
            val result = mutableListOf<ReaderTocEntry>()
            list.forEachIndexed { index, link ->
                val path = if (parentPath.isEmpty()) "$index" else "$parentPath.$index"
                val children = build(link.children.orEmpty(), path)
                val pageIndex = pageIndexFor(link) ?: children.firstOrNull()?.pageIndex ?: return@forEachIndexed
                val trimmed = link.title.orEmpty().trim()
                val title = if (trimmed.isEmpty()) fallbackPageTitle(pageIndex + 1) else trimmed
                result.add(ReaderTocEntry(id = path, title = title, pageIndex = pageIndex, children = children))
            }
            return result
        }
        return build(toc, "")
    }

    private fun decodePercent(value: String): String =
        // URLDecoder uses form-encoding rules where '+' means space; in a URL path/query literal '+'
        // must stay '+' so `a+b.jpg` and `a%2Bb.jpg` both normalize to `a+b.jpg` instead of `a b.jpg`.
        runCatching {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(value)
}

/** Row label of `DivinaBookNavigationSheetView`: `#number - title`, or plain title for a oneshot. */
fun bookNavigationTitle(oneshot: Boolean, number: String, title: String): String =
    if (oneshot) title else "#$number - $title"

/**
 * Fallback selection of `ReaderContentService.loadBookNavigation` (mirrors iOS):
 * prefer [refreshed] when it contains the current book, otherwise [cached] when it does,
 * otherwise a single-item list holding [current].
 */
fun <T> pickBookNavigationList(
    refreshed: List<T>,
    cached: List<T>,
    fallback: T,
    isCurrent: (T) -> Boolean,
): List<T> = when {
    refreshed.any(isCurrent) -> refreshed
    cached.any(isCurrent) -> cached
    else -> listOf(fallback)
}
