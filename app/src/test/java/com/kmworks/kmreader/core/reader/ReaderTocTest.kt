package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.epub.EpubLinkDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTocTest {

    private fun entry(
        id: String,
        pageIndex: Int,
        children: List<ReaderTocEntry> = emptyList(),
    ) = ReaderTocEntry(id = id, title = "t$id", pageIndex = pageIndex, children = children)

    // ---- ReaderTOCSelection.resolve ----

    @Test
    fun selectionDescendsIntoNestedChildrenAndKeepsAncestors() {
        val entries = listOf(
            entry("0", 0, listOf(entry("0.0", 2, listOf(entry("0.0.0", 5))), entry("0.1", 10))),
            entry("1", 20),
        )

        val selection = ReaderTocSelection.resolve(entries, currentPageIndex = 6)

        assertEquals(setOf("0", "0.0", "0.0.0"), selection.entryIds)
        assertEquals("0", selection.scrollTargetId)
    }

    @Test
    fun selectionUsesNextSiblingPageAsUpperBound() {
        val entries = listOf(entry("0", 0), entry("1", 5), entry("2", 10))

        assertEquals(setOf("0"), ReaderTocSelection.resolve(entries, 4).entryIds)
        assertEquals(setOf("1"), ReaderTocSelection.resolve(entries, 5).entryIds)
        assertEquals("2", ReaderTocSelection.resolve(entries, 30).scrollTargetId)
    }

    @Test
    fun selectionBeforeFirstEntryIsEmpty() {
        val entries = listOf(entry("0", 3), entry("1", 9))

        val selection = ReaderTocSelection.resolve(entries, 1)

        assertEquals(ReaderTocSelection.Empty, selection)
    }

    @Test
    fun selectionStopsAtLeafWithoutChildren() {
        val entries = listOf(entry("0", 0, listOf(entry("0.0", 0, listOf(entry("deep", 2))))))

        // Page 1 falls between the leaf child (0) and nothing after it -> deep subtree is searched
        // but page 1 < 2 so "deep" does not match; the parent leaf-child is still selected.
        val selection = ReaderTocSelection.resolve(entries, 1)
        assertEquals(setOf("0", "0.0"), selection.entryIds)
    }

    // ---- Flatten + expansion ----

    @Test
    fun flattenRespectsExpandedSetAndLevels() {
        val entries = listOf(
            entry("0", 0, listOf(entry("0.0", 2, listOf(entry("0.0.0", 4))), entry("0.1", 8))),
            entry("1", 10),
        )
        val selection = ReaderTocSelection.resolve(entries, 4)
        val expanded = initialReaderTocExpanded(selection)
        val rows = flattenReaderToc(entries, expanded)

        assertEquals(listOf("0", "0.0", "0.0.0", "0.1", "1"), rows.map { it.entry.id })
        assertEquals(listOf(0, 1, 2, 1, 0), rows.map { it.level })

        val collapsed = flattenReaderToc(entries, expanded - "0.0")
        assertEquals(listOf("0", "0.0", "0.1", "1"), collapsed.map { it.entry.id })
    }

    // ---- PDF outline mapping (iOS PdfReaderViewModel.buildTOCEntry) ----

    @Test
    fun pdfOutlineParentWithoutOwnDestinationInheritsFirstChildPage() {
        val nodes = listOf(
            PdfOutlineNode(
                label = "  Volume  ",
                pageIndex = null,
                children = listOf(
                    PdfOutlineNode(label = "Chapter 1", pageIndex = 4, children = emptyList()),
                    PdfOutlineNode(label = "Chapter 2", pageIndex = 12, children = emptyList()),
                ),
            ),
            PdfOutlineNode(label = "   ", pageIndex = 19, children = emptyList()),
        )

        val toc = buildReaderTocFromPdfOutline(nodes, pageCount = 25, fallbackPageTitle = { "Page $it" })

        assertEquals(2, toc.size)
        assertEquals("Volume", toc[0].title)
        assertEquals(4, toc[0].pageIndex)
        assertEquals(5, toc[0].pageNumber)
        assertEquals(listOf("Chapter 1", "Chapter 2"), toc[0].children.map { it.title })
        assertEquals("Page 20", toc[1].title)
    }

    @Test
    fun pdfOutlineDropsUnresolvableItemsAndOutOfRangePages() {
        val nodes = listOf(
            PdfOutlineNode(label = "Missing", pageIndex = null, children = listOf(
                PdfOutlineNode(label = "BadChild", pageIndex = 999),
            )),
            PdfOutlineNode(label = "Negative", pageIndex = -3),
            PdfOutlineNode(label = "Valid", pageIndex = 7),
        )

        val toc = buildReaderTocFromPdfOutline(nodes, pageCount = 20, fallbackPageTitle = { "Page $it" })

        assertEquals(listOf("Valid"), toc.map { it.title })
        assertEquals("2", toc.first().id)
    }

    // ---- Manifest mapping (iOS ReaderManifestService.parseTOC) ----

    @Test
    fun canonicalHrefMatchesRelativeAbsoluteAndPercentEncodedForms() {
        val base = "https://komga.example.com"
        val fromRelative = ReaderManifestToc.canonicalHref("Text/chapter%201.xhtml", base)
        val fromAbsolute = ReaderManifestToc.canonicalHref(
            "https://komga.example.com/Text/chapter%201.xhtml",
            base,
        )
        val fromPlain = ReaderManifestToc.canonicalHref("/Text/chapter 1.xhtml", base)

        assertEquals(fromRelative, fromAbsolute)
        assertEquals(fromRelative, fromPlain)
        assertNull(ReaderManifestToc.canonicalHref("   ", base))
        assertNull(ReaderManifestToc.canonicalHref(null, base))
    }

    @Test
    fun canonicalHrefKeepsLiteralPlusAndDecodesPercentEncodedPlus() {
        val base = "https://komga.example.com"
        val literalPlus = ReaderManifestToc.canonicalHref("images/a+b.jpg", base)
        val encodedPlus = ReaderManifestToc.canonicalHref("images/a%2Bb.jpg", base)
        val encodedSpace = ReaderManifestToc.canonicalHref("images/a%20b.jpg", base)

        assertEquals(literalPlus, encodedPlus)
        assertEquals("images/a+b.jpg", literalPlus)
        assertFalse(literalPlus == encodedSpace)
    }

    @Test
    fun canonicalHrefResolvesRelativeAgainstSubPathBase() {
        val base = "https://example.com/komga"
        val tocKey = ReaderManifestToc.canonicalHref("./pages/2", base)
        val roKey = ReaderManifestToc.canonicalHref("pages/2", "https://example.com/komga/")

        assertEquals(tocKey, roKey)
        assertEquals("komga/pages/2", tocKey)
    }

    @Test
    fun manifestParseMapsReadingOrderAndIgnoresFragmentsForPageLookup() {
        val readingOrder = listOf(
            EpubLinkDto(href = "pages/1"),
            EpubLinkDto(href = "pages/2"),
            EpubLinkDto(href = "pages/3"),
        )
        val toc = listOf(
            EpubLinkDto(href = "pages/2#section", title = "  Part II  "),
            EpubLinkDto(href = null, title = "Container", children = listOf(
                EpubLinkDto(href = "pages/3", title = "Leaf"),
            )),
            EpubLinkDto(href = "unknown/page", title = "Skip me"),
        )

        val parsed = ReaderManifestToc.parse(
            toc = toc,
            readingOrder = readingOrder,
            baseUrl = "https://example.com",
            fallbackPageTitle = { "Page $it" },
        )

        assertEquals(2, parsed.size)
        assertEquals("Part II", parsed[0].title)
        assertEquals(1, parsed[0].pageIndex)
        assertEquals(2, parsed[0].pageNumber)
        assertEquals("Container", parsed[1].title)
        assertEquals(2, parsed[1].pageIndex)
        assertEquals(2, parsed[1].children.single().pageIndex)
        assertEquals(listOf("0", "1"), parsed.map { it.id })
    }

    @Test
    fun manifestParseUsesFallbackLabelAndPageParameterFallback() {
        val readingOrder = listOf(EpubLinkDto(href = "pages/1"), EpubLinkDto(href = "pages/2"))
        val toc = listOf(
            EpubLinkDto(href = "book.pdf#page=2", title = "  "),
            EpubLinkDto(href = "book.pdf#page=99", title = "Out of range"),
        )

        val parsed = ReaderManifestToc.parse(
            toc = toc,
            readingOrder = readingOrder,
            baseUrl = null,
            fallbackPageTitle = { "Page $it" },
        )

        assertEquals(1, parsed.size)
        assertEquals("Page 2", parsed[0].title)
        assertEquals(1, parsed[0].pageIndex)
        assertFalse(parsed.any { it.title == "Out of range" })
        assertEquals(1, ReaderManifestToc.pageFromParameters("a.pdf?p=2", maxPage = 5))
        assertNull(ReaderManifestToc.pageFromParameters("a.pdf?page=0", maxPage = 5))
        assertTrue(ReaderManifestToc.pageFromParameters("plain.jpg", maxPage = 5) == null)
    }

    @Test
    fun emptyManifestTocReturnsEmptyRatherThanPageListNoise() {
        val parsed = ReaderManifestToc.parse(
            toc = emptyList(),
            readingOrder = listOf(EpubLinkDto(href = "1"), EpubLinkDto(href = "2")),
            baseUrl = null,
            fallbackPageTitle = { "Page $it" },
        )
        assertTrue(parsed.isEmpty())
    }

    // ---- Book Navigation helpers ----

    @Test
    fun manifestFragmentOnlyReadingOrderResolvesDistinctPages() {
        val toc = listOf(
            EpubLinkDto(href = "doc.pdf#page=1", title = "One"),
            EpubLinkDto(href = "doc.pdf#page=3", title = "Three"),
        )
        val readingOrder = listOf(
            EpubLinkDto(href = "doc.pdf#page=1"),
            EpubLinkDto(href = "doc.pdf#page=2"),
            EpubLinkDto(href = "doc.pdf#page=3"),
        )
        val entries = ReaderManifestToc.parse(toc, readingOrder, "https://komga.local/", { "Page $it" })
        assertEquals(listOf(0, 2), entries.map { it.pageIndex })
    }

    @Test
    fun bookNavigationLabelFollowsIosFormatting() {
        assertEquals("#12 - Finale", bookNavigationTitle(oneshot = false, number = "12", title = "Finale"))
        assertEquals("Standalone", bookNavigationTitle(oneshot = true, number = "1", title = "Standalone"))
    }

    @Test
    fun bookNavigationFallbackKeepsCurrentBook() {
        assertEquals(listOf("b", "c"), pickBookNavigationList(listOf("b", "c"), listOf("a"), "b") { it == "b" })
        assertEquals(listOf("a", "b"), pickBookNavigationList(listOf("x"), listOf("a", "b"), "b") { it == "b" })
        assertEquals(listOf("c"), pickBookNavigationList(emptyList(), listOf("a"), "c") { it == "c" })
    }
}
