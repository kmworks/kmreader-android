package com.kmworks.kmreader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Geometry fallback contract (webui's `isLandscape` / `measuredDims`): only the effective aspect
 * ratio decides a spread, server metadata wins, and a measured ratio regenerates the same cells
 * the app already generates for a Komga book with `analyze_dimensions` on.
 */
class ReaderPageGeometryTest {

    private fun page(
        number: Int,
        width: Int = 0,
        height: Int = 0,
        measuredRatio: Float? = null,
    ) = ReaderPage(
        id = number,
        number = number,
        width = width,
        height = height,
        measuredRatio = measuredRatio,
    )

    private fun cells(
        pages: List<ReaderPage>,
        splitWidePages: Boolean = false,
    ): List<ReaderViewItem> = ReaderViewItemGenerator.generate(
        pages = pages,
        noCover = true,
        allowDualPairs = true,
        forceDualPairs = true,
        splitWidePages = splitWidePages,
    )

    @Test
    fun `unknown and square pages are not wide`() {
        assertNull(page(1).aspectRatio)
        assertFalse(page(1).isLandscape)
        assertFalse(page(2, width = 1000, height = 1000).isLandscape)
        assertFalse(page(3, measuredRatio = 1f).isLandscape)
        assertFalse(page(4, measuredRatio = 2f / 3f).isLandscape)
    }

    @Test
    fun `server dimensions win over a measured ratio`() {
        val portrait = page(1, width = 800, height = 1200, measuredRatio = 2f)
        assertEquals(800f / 1200f, portrait.aspectRatio!!, 0.0001f)
        assertFalse(portrait.isLandscape)
        val wide = page(2, width = 2400, height = 1200, measuredRatio = 0.5f)
        assertTrue(wide.isLandscape)
    }

    @Test
    fun `measured ratio turns a dimensionless page into a spread`() {
        val wide = page(1, measuredRatio = 2f)
        assertTrue(wide.isLandscape)
        val portrait = page(2, measuredRatio = 0.7f)
        assertFalse(portrait.isLandscape)
    }

    @Test
    fun `a measured spread stops pairing with its neighbour`() {
        val before = cells(listOf(page(1), page(2), page(3)))
        assertEquals(
            listOf(listOf(1, 2), listOf(3)),
            before.map { it.pages },
        )
        val after = cells(listOf(page(1), page(2, measuredRatio = 2f), page(3)))
        assertEquals(
            listOf(listOf(1), listOf(2), listOf(3)),
            after.map { it.pages },
        )
        assertTrue(after[1] is ReaderViewItem.Single)
    }

    @Test
    fun `a measured spread splits into two halves under split wide pages`() {
        val before = cells(listOf(page(1), page(2), page(3)), splitWidePages = true)
        assertEquals(listOf(listOf(1, 2), listOf(3)), before.map { it.pages })
        val after = cells(
            listOf(page(1), page(2, measuredRatio = 2f), page(3)),
            splitWidePages = true,
        )
        assertEquals(
            listOf(listOf(1), listOf(2), listOf(2), listOf(3)),
            after.map { it.pages },
        )
        assertEquals(false, (after[1] as ReaderViewItem.Half).secondHalf)
        assertEquals(true, (after[2] as ReaderViewItem.Half).secondHalf)
    }

    @Test
    fun `anchor keeps the page when cells regenerate`() {
        val before = cells(listOf(page(1), page(2), page(3), page(4))) + ReaderViewItem.End
        val after = cells(listOf(page(1), page(2, measuredRatio = 2f), page(3), page(4))) +
            ReaderViewItem.End
        // The old cell 0 was Dual(1,2); after the measurement it becomes Single(1), still index 0.
        assertEquals(0, ReaderViewItemAnchor.indexOf(after, before[0]))
        // The old cell 1 was Dual(3,4); the new cell 2 is the one holding page 3. (The reader passes
        // the page it is showing first; this fallback starts from the old cell's first page.)
        assertEquals(2, ReaderViewItemAnchor.indexOf(after, before[1]))
        assertEquals(after.lastIndex, ReaderViewItemAnchor.indexOf(after, ReaderViewItem.End))
    }

    @Test
    fun `the current page of a cell is its last page`() {
        // webui's spreadCurrentPage: a real pair reports its second page, so the capsule, the
        // progress write and the resume position all agree on the same number.
        assertEquals(11, ReaderViewItem.Dual(page(10), page(11)).currentPage)
        assertEquals(7, ReaderViewItem.Single(page(7)).currentPage)
        assertEquals(4, ReaderViewItem.Half(page(4), secondHalf = false).currentPage)
        assertEquals(4, ReaderViewItem.Half(page(4), secondHalf = true).currentPage)
        assertNull(ReaderViewItem.End.currentPage)
        assertNull(ReaderViewItem.PreviousEnd.currentPage)
    }

    @Test
    fun `a cell keeps the page already on screen`() {
        val pair = ReaderViewItem.Dual(page(10), page(11))
        // Resuming on the wide page 10 while the pair is still unmeasured stays on 10.
        assertEquals(10, pair.pageKeeping(10))
        // A real turn into the pair reports its last page, like the webui's spreadCurrentPage.
        assertEquals(11, pair.pageKeeping(9))
        assertEquals(11, pair.pageKeeping(null))
        assertEquals(20, ReaderViewItem.Single(page(20)).pageKeeping(20))
        assertNull(ReaderViewItem.End.pageKeeping(3))
    }

    @Test
    fun `fallback only accepts a finite positive ratio for a dimensionless page`() {
        val pages = listOf(page(1), page(2, width = 800, height = 1200))
        assertEquals(2f, PageDimensionFallback.accept(pages, 1, 2f, emptyMap()))
        assertNull(PageDimensionFallback.accept(pages, 1, Float.NaN, emptyMap()))
        assertNull(PageDimensionFallback.accept(pages, 1, Float.POSITIVE_INFINITY, emptyMap()))
        assertNull(PageDimensionFallback.accept(pages, 1, 0f, emptyMap()))
        assertNull(PageDimensionFallback.accept(pages, 1, -2f, emptyMap()))
        // Server dimensions and a page that is not in this book's list are both out of scope.
        assertNull(PageDimensionFallback.accept(pages, 2, 2f, emptyMap()))
        assertNull(PageDimensionFallback.accept(pages, 9, 2f, emptyMap()))
        // A previous measurement wins; clearing the map on a book change reopens the page.
        assertNull(PageDimensionFallback.accept(pages, 1, 2f, mapOf(1 to 0.7f)))
        assertEquals(0.7f, PageDimensionFallback.accept(pages, 1, 0.7f, emptyMap()))
    }

    @Test
    fun `fallback merge keeps the list instance when nothing applies`() {
        val pages = listOf(page(1), page(2, width = 800, height = 1200))
        assertTrue(PageDimensionFallback.merge(pages, 2, 2f) === pages)
        assertTrue(PageDimensionFallback.merge(pages, 9, 2f) === pages)
        val merged = PageDimensionFallback.merge(pages, 1, 2f)
        assertEquals(2f, merged[0].measuredRatio!!, 0.0001f)
        assertTrue(merged[0].isLandscape)
        assertTrue(merged[1] === pages[1])
        assertTrue(PageDimensionFallback.merge(merged, 1, 0.7f) === merged)
    }

    @Test
    fun `portrait measurement does not request cell regeneration`() {
        val before = listOf(page(1), page(2))
        val after = PageDimensionFallback.merge(before, 1, 2f / 3f)

        assertFalse(PageDimensionFallback.changesCellLayout(before, after))
    }

    @Test
    fun `wide measurement requests cell regeneration`() {
        val before = listOf(page(1), page(2))
        val after = PageDimensionFallback.merge(before, 1, 2f)

        assertTrue(PageDimensionFallback.changesCellLayout(before, after))
    }

    @Test
    fun `anchor keeps the side of a split spread`() {
        val before = cells(
            listOf(page(1), page(2, measuredRatio = 2f), page(3)),
            splitWidePages = true,
        ) + ReaderViewItem.End
        val withPreviousEnd = listOf(ReaderViewItem.PreviousEnd) + before
        assertEquals(2, ReaderViewItemAnchor.indexOf(withPreviousEnd, before[1]))
        assertEquals(3, ReaderViewItemAnchor.indexOf(withPreviousEnd, before[2]))
        assertEquals(0, ReaderViewItemAnchor.indexOf(withPreviousEnd, ReaderViewItem.PreviousEnd))
        // A spread that is no longer split falls back to the first cell holding that page.
        val unsplit = cells(listOf(page(1), page(2, measuredRatio = 2f), page(3)))
        assertEquals(1, ReaderViewItemAnchor.indexOf(unsplit, before[2]))
    }

    @Test
    fun `cell keys separate ratio-only updates from structure changes`() {
        val original = listOf(ReaderViewItem.Single(page(1)))
        val ratioOnly = listOf(ReaderViewItem.Single(page(1, measuredRatio = 2f / 3f)))
        val wide = listOf(ReaderViewItem.Single(page(1, measuredRatio = 2f)))

        assertEquals(original.cellKeys(), ratioOnly.cellKeys())
        assertEquals(original.cellKeys(), wide.cellKeys())
        val split = listOf(
            ReaderViewItem.Half(page(1, measuredRatio = 2f), secondHalf = false),
            ReaderViewItem.Half(page(1, measuredRatio = 2f), secondHalf = true),
        )
        assertFalse(original.cellKeys() == split.cellKeys())
    }

    @Test
    fun `previous end insertion preserves every existing cell key`() {
        val before = cells(listOf(page(1), page(2), page(3))) + ReaderViewItem.End
        val after = listOf(ReaderViewItem.PreviousEnd) + before

        assertTrue(isReaderPreviousEndInsertion(before, after))
        assertFalse(isReaderPreviousEndInsertion(after, before))
        assertFalse(isReaderPreviousEndInsertion(before, before))
    }

    @Test
    fun `previous end insertion does not hide a simultaneous regrouping`() {
        val before = cells(listOf(page(1), page(2), page(3))) + ReaderViewItem.End
        val regrouped = listOf(ReaderViewItem.PreviousEnd) +
            cells(listOf(page(1, measuredRatio = 2f), page(2), page(3))) +
            ReaderViewItem.End

        assertFalse(isReaderPreviousEndInsertion(before, regrouped))
    }

    @Test
    fun `orientation change resolves the captured landscape pair in the portrait list`() {
        val pages = (1..8).map { page(it, measuredRatio = 2f / 3f) }
        val landscape = ReaderViewItemGenerator.generate(
            pages = pages,
            noCover = true,
            allowDualPairs = true,
            forceDualPairs = true,
            splitWidePages = false,
        ) + ReaderViewItem.End
        val portrait = ReaderViewItemGenerator.generate(
            pages = pages,
            noCover = true,
            allowDualPairs = false,
            forceDualPairs = false,
            splitWidePages = false,
        ) + ReaderViewItem.End
        val oldIndex = 3
        val captured = landscape[oldIndex]

        // Before rotation the user is on page 8 in Dual(7,8). In the new portrait list the same
        // numeric index already means page 4; treating that cell as the source would jump backwards.
        assertEquals(listOf(7, 8), captured.pages)
        assertEquals(listOf(4), portrait[oldIndex].pages)
        val position = captured.readerPosition(preferredPage = 8)!!
        assertEquals(ReaderPosition(8), position)
        assertEquals(7, portrait.indexOfPosition(position))
    }

    @Test
    fun `logical position keeps the current page and split half`() {
        val pair = ReaderViewItem.Dual(page(10), page(11))
        assertEquals(ReaderPosition(10), pair.readerPosition(preferredPage = 10))
        assertEquals(ReaderPosition(11), pair.readerPosition(preferredPage = 9))

        val secondHalf = ReaderViewItem.Half(page(12), secondHalf = true)
        val position = secondHalf.readerPosition()
        val regenerated = listOf(
            ReaderViewItem.Single(page(11)),
            ReaderViewItem.Half(page(12), secondHalf = false),
            secondHalf,
            ReaderViewItem.End,
        )
        assertEquals(ReaderPosition(12, secondHalf = true), position)
        assertEquals(2, regenerated.indexOfPosition(position!!))
        assertEquals(1, regenerated.indexOfPosition(ReaderPosition(12)))
    }

    @Test
    fun `backward turn keeps the captured cell instead of reading the same index in the new list`() {
        val before = listOf(
            ReaderViewItem.Dual(page(38), page(39)),
            ReaderViewItem.Single(page(40)),
            ReaderViewItem.Single(page(41)),
        )
        val after = listOf(
            ReaderViewItem.Single(page(38)),
            ReaderViewItem.Single(page(39)),
            ReaderViewItem.Single(page(40)),
            ReaderViewItem.Single(page(41)),
        )
        val settledIndex = 1
        val captured = before[settledIndex]

        assertEquals(listOf(40), captured.pages)
        assertEquals(listOf(39), after[settledIndex].pages)
        val position = captured.readerPosition(preferredPage = 40)!!
        assertEquals(ReaderPosition(40), position)
        assertEquals(2, after.indexOfPosition(position))
    }

    @Test
    fun `ordinary turns keep using the active navigation index`() {
        val items = listOf(
            ReaderViewItem.Single(page(1)),
            ReaderViewItem.Single(page(2)),
            ReaderViewItem.Single(page(3)),
        )
        val unrelatedOverlay = ReaderViewItem.Single(page(99))

        assertEquals(
            2,
            resolveReaderPageTurnTarget(
                items = items,
                navigationIndex = 1,
                direction = 1,
                anchorPending = false,
                visibleItem = unrelatedOverlay,
            ),
        )
        assertEquals(
            0,
            resolveReaderPageTurnTarget(
                items = items,
                navigationIndex = 1,
                direction = -1,
                anchorPending = false,
                visibleItem = unrelatedOverlay,
            ),
        )
    }

    @Test
    fun `pending forward turn starts from the visible cell after a seam disappears`() {
        val items = listOf(
            ReaderViewItem.Single(page(1)),
            ReaderViewItem.Single(page(2)),
            ReaderViewItem.Single(page(3)),
            ReaderViewItem.End,
        )
        val visible = ReaderViewItem.Single(page(2))

        // The outgoing list had PreviousEnd before these cells, so its raw index 2 would target End
        // after +1. The visible page 2 maps to index 1 and must instead turn exactly to page 3.
        val target = resolveReaderPageTurnTarget(
            items = items,
            navigationIndex = 2,
            direction = 1,
            anchorPending = true,
            visibleItem = visible,
            preferredPage = 2,
        )

        assertEquals(2, target)
        assertEquals(listOf(3), items[target!!].pages)
    }

    @Test
    fun `pending backward turn does not skip a page when a pair splits`() {
        val before = listOf(
            ReaderViewItem.Dual(page(38), page(39)),
            ReaderViewItem.Single(page(40)),
            ReaderViewItem.Single(page(41)),
        )
        val after = listOf(
            ReaderViewItem.Single(page(38)),
            ReaderViewItem.Single(page(39)),
            ReaderViewItem.Single(page(40)),
            ReaderViewItem.Single(page(41)),
        )

        val target = resolveReaderPageTurnTarget(
            items = after,
            navigationIndex = 1,
            direction = -1,
            anchorPending = true,
            visibleItem = before[1],
            preferredPage = 40,
        )

        // Raw index 1 - 1 would land on page 38, skipping the immediately preceding page 39.
        assertEquals(1, target)
        assertEquals(listOf(39), after[target!!].pages)
    }

    @Test
    fun `pending turn respects the current dual page and split half`() {
        val pair = ReaderViewItem.Dual(page(10), page(11))
        val singles = listOf(
            ReaderViewItem.Single(page(10)),
            ReaderViewItem.Single(page(11)),
            ReaderViewItem.Single(page(12)),
        )
        assertEquals(
            1,
            resolveReaderPageTurnTarget(
                items = singles,
                navigationIndex = 0,
                direction = 1,
                anchorPending = true,
                visibleItem = pair,
                preferredPage = 10,
            ),
        )
        assertEquals(
            2,
            resolveReaderPageTurnTarget(
                items = singles,
                navigationIndex = 0,
                direction = 1,
                anchorPending = true,
                visibleItem = pair,
                preferredPage = 11,
            ),
        )

        val secondHalf = ReaderViewItem.Half(page(12), secondHalf = true)
        val halves = listOf(
            ReaderViewItem.Single(page(11)),
            ReaderViewItem.Half(page(12), secondHalf = false),
            secondHalf,
            ReaderViewItem.Single(page(13)),
        )
        assertEquals(
            1,
            resolveReaderPageTurnTarget(
                items = halves,
                navigationIndex = 0,
                direction = -1,
                anchorPending = true,
                visibleItem = secondHalf,
                preferredPage = 12,
            ),
        )
        assertEquals(
            3,
            resolveReaderPageTurnTarget(
                items = halves,
                navigationIndex = 0,
                direction = 1,
                anchorPending = true,
                visibleItem = secondHalf,
                preferredPage = 12,
            ),
        )
    }

    @Test
    fun `pending turn without a resolvable visible cell is ignored`() {
        val items = listOf(ReaderViewItem.Single(page(1)), ReaderViewItem.End)
        assertNull(
            resolveReaderPageTurnTarget(
                items = items,
                navigationIndex = 1,
                direction = 1,
                anchorPending = true,
                visibleItem = null,
            ),
        )
        assertNull(
            resolveReaderPageTurnTarget(
                items = items,
                navigationIndex = 1,
                direction = 1,
                anchorPending = true,
                visibleItem = ReaderViewItem.Single(page(99)),
            ),
        )
    }
}
