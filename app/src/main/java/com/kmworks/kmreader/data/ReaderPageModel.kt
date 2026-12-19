package com.kmworks.kmreader.data

/**
 * Page geometry: width/height come from Komga's `PageDto.width/height` (nullable; unknown sizes are
 * treated as portrait).
 *
 * How the original decides a wide (spread) page: `height > width` is portrait, otherwise landscape /
 * spread (KMReader/Features/Reader/Models/Divina/ReaderViewItemGenerator.swift).
 *
 * [measuredRatio] is the fallback when the server left the dimensions null (On My Device books,
 * offline downloads, or a Komga library with `analyze_dimensions` off). It mirrors the webui's
 * `measuredDims`: only the ratio is kept, never a stand-in for pixel dimensions, because a decoded
 * page may have been border-cropped or upscaled. Server metadata always wins.
 */
data class ReaderPage(
    val id: Int,
    val number: Int,
    val width: Int,
    val height: Int,
    /** Width / height measured from the image header or the decoded painter; null until measured. */
    val measuredRatio: Float? = null,
) {
    /** Effective width / height; null when neither the server nor a measurement knows the geometry. */
    val aspectRatio: Float? get() = when {
        width > 0 && height > 0 -> width.toFloat() / height.toFloat()
        else -> measuredRatio
    }

    val isLandscape: Boolean get() = (aspectRatio ?: 0f) > 1f
}

/** One display cell of the reader, mirroring the original `ReaderViewItem`. */
sealed interface ReaderViewItem {
    /** Page numbers covered by this cell (a dual pair covers two pages). */
    val pages: List<Int>

    /**
     * The page this cell is "on": the last page it covers, so a dual pair reports its second page.
     *
     * The webui names the same value `spreadCurrentPage` (`spread[1].number` for a real pair) and
     * drives the page capsule, the progress write and the resume position from it. Using the first
     * page here made the UI disagree with the progress report by one page on every dual cell:
     * leaving at `Dual(10,11)` stored 11 while the capsule showed 10, so reopening landed one
     * page ahead of what the reader had seen.
     */
    val currentPage: Int? get() = pages.lastOrNull()

    /**
     * The page to stay on when the settled cell becomes this one.
     *
     * A spread whose dimensions are still unknown is paired with its neighbour, so the cell that
     * holds a resumed wide page also holds the page after it. Taking [currentPage] there moved the
     * reader onto the neighbour, and the measurement that then split the pair anchored on it: the
     * book reopened one page past the wide image. Keeping [previous] whenever the cell already
     * shows it fixes that, while a real turn into a fresh cell still reports its last page like
     * the webui's `spreadCurrentPage`.
     */
    fun pageKeeping(previous: Int?): Int? =
        if (previous != null && pages.contains(previous)) previous else currentPage

    /** Single page. */
    data class Single(val page: ReaderPage) : ReaderViewItem {
        override val pages: List<Int> = listOf(page.number)
    }

    /** Dual pair shown side by side. */
    data class Dual(val first: ReaderPage, val second: ReaderPage) : ReaderViewItem {
        override val pages: List<Int> = listOf(first.number, second.number)
    }

    /** A wide spread page cut into two halves, each turned separately. */
    data class Half(val page: ReaderPage, val secondHalf: Boolean) : ReaderViewItem {
        override val pages: List<Int> = listOf(page.number)
    }

    /**
     * End-of-book cell: covers no pages. Appended after the last page of the book, mirroring the
     * original `ReaderViewItem.end`, which sits between a finished segment and its next sibling.
     */
    data object End : ReaderViewItem {
        override val pages: List<Int> = emptyList()
    }

    /**
     * End-of-book cell of the previous book: covers no pages. Prepended before the first page of the
     * book on screen, so turning back past the first page lands on it. It is the same seam [End]
     * provides forwards: the original appends `.end` after every segment, so the item in front of a
     * segment's first page is always the previous segment's end page.
     */
    data object PreviousEnd : ReaderViewItem {
        override val pages: List<Int> = emptyList()
    }
}

/**
 * Rules for generating display cells, 1:1 with the original
 * `ReaderViewItemGenerator.generateViewItems` (Models/Divina/ReaderViewItemGenerator.swift).
 *
 * Original branches (pageCurl is not implemented on Android, so it counts as false):
 * - forceDualPairs (page layout = dual, outside the landscape gate): portrait cover → single page;
 *   splittable wide page → halves; landscape page → single page; last page / solo page /
 *   unpairable next page → single page; otherwise → dual pair.
 * - not forced (auto layout, allowDualPairs gated by landscape): landscape not splittable → single
 *   page; non-wide cover → single page; solo page → single page; last page → single page;
 *   allowDualPairs and the next page is portrait and not solo → dual pair; otherwise → single page.
 * - Wide pages only participate in splitting when "split wide pages" is on: ltr/rtl cut them in two
 *   halves. The caller gates this on a portrait screen and an upright page, so a landscape screen or
 *   a 90°/270° rotation yields a single page.
 * - Solo cover is forced only when soloCover=true (mirrors the original noCover=!shouldSoloCover).
 */
object ReaderViewItemGenerator {

    fun generate(
        pages: List<ReaderPage>,
        noCover: Boolean,
        allowDualPairs: Boolean,
        forceDualPairs: Boolean,
        splitWidePages: Boolean,
        soloPages: Set<Int> = emptySet(),
    ): List<ReaderViewItem> {
        if (pages.isEmpty()) return emptyList()
        val items = mutableListOf<ReaderViewItem>()
        var index = 0

        fun isSolo(page: ReaderPage): Boolean = page.number in soloPages
        fun pairable(page: ReaderPage?): Boolean =
            page != null && !page.isLandscape && !isSolo(page)

        while (index < pages.size) {
            val page = pages[index]
            val isCoverPage = index == 0
            val coverShouldSolo = isCoverPage && !noCover
            val coverPairable = coverShouldSolo && !page.isLandscape
            val wideEligibleForSplit = splitWidePages && page.isLandscape
            val isLast = index == pages.lastIndex
            val next = pages.getOrNull(index + 1)

            if (forceDualPairs) {
                when {
                    coverPairable -> {
                        items += ReaderViewItem.Single(page)
                        index += 1
                    }
                    wideEligibleForSplit -> {
                        items += ReaderViewItem.Half(page, secondHalf = false)
                        items += ReaderViewItem.Half(page, secondHalf = true)
                        index += 1
                    }
                    page.isLandscape -> {
                        items += ReaderViewItem.Single(page)
                        index += 1
                    }
                    isLast || isSolo(page) || !pairable(next) -> {
                        items += ReaderViewItem.Single(page)
                        index += 1
                    }
                    else -> {
                        items += ReaderViewItem.Dual(page, next!!)
                        index += 2
                    }
                }
                continue
            }

            when {
                wideEligibleForSplit -> {
                    items += ReaderViewItem.Half(page, secondHalf = false)
                    items += ReaderViewItem.Half(page, secondHalf = true)
                    index += 1
                }
                page.isLandscape -> {
                    items += ReaderViewItem.Single(page)
                    index += 1
                }
                coverShouldSolo -> {
                    items += ReaderViewItem.Single(page)
                    index += 1
                }
                isSolo(page) -> {
                    items += ReaderViewItem.Single(page)
                    index += 1
                }
                isLast -> {
                    items += ReaderViewItem.Single(page)
                    index += 1
                }
                allowDualPairs && next != null && !next.isLandscape && !isSolo(next) -> {
                    items += ReaderViewItem.Dual(page, next)
                    index += 2
                }
                else -> {
                    items += ReaderViewItem.Single(page)
                    index += 1
                }
            }
        }
        return items
    }
}

/** A logical reading position, independent of the Pager/Cover index used to display it. */
data class ReaderPosition(val page: Int, val secondHalf: Boolean? = null)

/** Identity used to distinguish a real cell-structure change from a ratio-only content update. */
data class ReaderCellKey(val kind: String, val pages: List<Int>, val secondHalf: Boolean? = null)

val ReaderViewItem.cellKey: ReaderCellKey
    get() = ReaderCellKey(
        kind = when (this) {
            is ReaderViewItem.Single -> "single"
            is ReaderViewItem.Dual -> "dual"
            is ReaderViewItem.Half -> "half"
            ReaderViewItem.End -> "end"
            ReaderViewItem.PreviousEnd -> "previousEnd"
        },
        pages = pages,
        secondHalf = (this as? ReaderViewItem.Half)?.secondHalf,
    )

fun List<ReaderViewItem>.cellKeys(): List<ReaderCellKey> = map { it.cellKey }

/**
 * True only when the asynchronous previous-book lookup prepends its seam and leaves every existing
 * cell's identity untouched. Ratio-only page updates are allowed; a simultaneous regrouping is not.
 */
fun isReaderPreviousEndInsertion(
    before: List<ReaderViewItem>,
    after: List<ReaderViewItem>,
): Boolean =
    before.isNotEmpty() &&
        before.first() != ReaderViewItem.PreviousEnd &&
        after.firstOrNull() == ReaderViewItem.PreviousEnd &&
        after.size == before.size + 1 &&
        before.cellKeys() == after.drop(1).cellKeys()

/** Resolve a cell to a logical position without ever inventing a page from an unrelated cell. */
fun ReaderViewItem.readerPosition(preferredPage: Int? = null): ReaderPosition? {
    val selected = preferredPage?.takeIf { pages.contains(it) } ?: pages.lastOrNull() ?: return null
    return ReaderPosition(selected, (this as? ReaderViewItem.Half)?.secondHalf)
}

/** Find the same logical page and, when it exists, the same half in a regenerated structure. */
fun List<ReaderViewItem>.indexOfPosition(position: ReaderPosition): Int {
    position.secondHalf?.let { secondHalf ->
        indexOfFirst { item ->
            item is ReaderViewItem.Half && item.page.number == position.page && item.secondHalf == secondHalf
        }.takeIf { it >= 0 }?.let { return it }
    }
    return indexOfFirst { it.pages.contains(position.page) }
}

/**
 * Pure rules behind `ReaderViewModel.reportDims` (the webui's `recordMeasured`): a measurement
 * only ever fills a gap, never overrides server metadata or another measurement.
 */
object PageDimensionFallback {
    /** The ratio worth recording, or null when the value, the page or the state rules it out. */
    fun accept(
        pages: List<ReaderPage>,
        number: Int,
        ratio: Float,
        measured: Map<Int, Float>,
    ): Float? {
        if (!ratio.isFinite() || ratio <= 0f) return null
        if (number in measured) return null
        val page = pages.firstOrNull { it.number == number } ?: return null
        if (page.aspectRatio != null) return null
        return ratio
    }

    /** Returns the same list instance when nothing changed, so Compose skips a needless re-layout. */
    fun merge(pages: List<ReaderPage>, number: Int, ratio: Float): List<ReaderPage> {
        var changed = false
        val merged = pages.map { page ->
            if (page.number == number && page.aspectRatio == null) {
                changed = true
                page.copy(measuredRatio = ratio)
            } else {
                page
            }
        }
        return if (changed) merged else pages
    }

    /**
     * A ratio refines the painted page on every answer, but only a portrait/landscape classification
     * change can regenerate Single/Dual/Half cells. Keeping those signals separate prevents ordinary
     * portrait measurements from re-anchoring the pager underneath an active gesture.
     */
    fun changesCellLayout(before: List<ReaderPage>, after: List<ReaderPage>): Boolean =
        before.size != after.size || before.zip(after).any { (old, new) ->
            old.number != new.number || old.isLandscape != new.isLandscape
        }
}

/**
 * Keeps the reader in place when a measured dimension regenerates the cells (the webui re-navigates
 * by page number for the same reason). A split half keeps its side: landing on the other half of the
 * same wide page would read as the page turning backwards under the user's finger.
 */
object ReaderViewItemAnchor {
    fun indexOf(items: List<ReaderViewItem>, previous: ReaderViewItem): Int = when (previous) {
        is ReaderViewItem.Half ->
            items.indexOfFirst { candidate ->
                candidate is ReaderViewItem.Half &&
                    candidate.page.number == previous.page.number &&
                    candidate.secondHalf == previous.secondHalf
            }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it.pages.contains(previous.page.number) }

        is ReaderViewItem.End -> items.indexOfFirst { it is ReaderViewItem.End }
        is ReaderViewItem.PreviousEnd -> items.indexOfFirst { it is ReaderViewItem.PreviousEnd }
        // Fallback only: the reader passes the page it is showing when the old cell still holds it
        // (`pageKeeping`), and this is used when it cannot. The first page of the old cell is the
        // conservative choice — a pair that stops pairing lands on its own start, not its neighbour.
        else -> previous.pages.firstOrNull()?.let { number ->
            items.indexOfFirst { it.pages.contains(number) }
        } ?: -1
    }
}

/**
 * Resolve one logical page turn without interpreting an outgoing cell's index in a regenerated list.
 * Ordinary turns keep using the navigation index so quick repeated taps retain their existing behavior.
 * While an anchor overlay owns the screen, its logical position is the only safe turn origin.
 */
fun resolveReaderPageTurnTarget(
    items: List<ReaderViewItem>,
    navigationIndex: Int,
    direction: Int,
    anchorPending: Boolean,
    visibleItem: ReaderViewItem? = null,
    preferredPage: Int? = null,
): Int? {
    if (!anchorPending) return navigationIndex + direction
    val visible = visibleItem ?: return null
    val origin = when (visible) {
        is ReaderViewItem.End, is ReaderViewItem.PreviousEnd ->
            ReaderViewItemAnchor.indexOf(items, visible)
        else -> visible.readerPosition(preferredPage)?.let(items::indexOfPosition) ?: -1
    }
    if (origin < 0) return null
    return origin + direction
}
