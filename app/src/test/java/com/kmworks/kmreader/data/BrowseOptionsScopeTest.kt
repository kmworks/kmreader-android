package com.kmworks.kmreader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Persisted filter panels: their defaults and the sort tokens a restore may bring back. */
class BrowseOptionsScopeTest {

    @Test
    fun `only standing catalogue panels have a persistence scope`() {
        // The search tab, dashboard section details and a metadata-chip jump stay transient.
        assertEquals(
            setOf(
                "LibrarySeries", "LibraryBooks", "CollectionDetail", "ReadListDetail",
                "SeriesDetail", "SmartListSeries", "SmartListBooks",
            ),
            BrowseOptionsScope.entries.map { it.name }.toSet(),
        )
    }

    @Test
    fun `list detail panels default to list order, catalogues to their own first field`() {
        BrowseOptionsScope.entries.forEach { scope ->
            val expected = if (scope.allowsListOrder) {
                listOrderTokenFor(scope.contentType)
            } else {
                sortFieldsFor(scope.contentType).first()
            }
            assertEquals("scope=$scope", expected, scope.defaultOptions.sortField)
            assertEquals("scope=$scope", expected, scope.sortFields.first())
        }
    }

    @Test
    fun `a stored series token is kept by a series panel and normalized by a book panel`() {
        val options = BrowseOptions(sortField = "metadata.titleSort", authors = listOf("Ada"))

        assertEquals(
            "metadata.titleSort",
            options.normalizedFor(BrowseOptionsScope.LibrarySeries).sortField,
        )
        assertEquals("Ada", options.normalizedFor(BrowseOptionsScope.LibrarySeries).authors.single())
        assertEquals(
            BookSortFields.first(),
            options.normalizedFor(BrowseOptionsScope.LibraryBooks).sortField,
        )
    }

    @Test
    fun `relevance and search-only tokens never reach a catalogue query`() {
        assertEquals(
            sortFieldsFor(BrowseContentType.Series).first(),
            BrowseOptions(sortField = SortRelevance).normalizedFor(BrowseOptionsScope.LibrarySeries).sortField,
        )
        assertEquals(
            BookSortFields.first(),
            BrowseOptions(sortField = SortReadListOrder).normalizedFor(BrowseOptionsScope.LibraryBooks).sortField,
        )
    }

    @Test
    fun `a list-order token survives only in the panels that offer it`() {
        val collection = BrowseOptions(sortField = SortCollectionOrder)
        assertEquals(
            SortCollectionOrder,
            collection.normalizedFor(BrowseOptionsScope.CollectionDetail).sortField,
        )
        assertEquals(
            SeriesSortFields.first(),
            collection.normalizedFor(BrowseOptionsScope.SmartListSeries).sortField,
        )
        val readList = BrowseOptions(sortField = SortReadListOrder)
        assertEquals(
            SortReadListOrder,
            readList.normalizedFor(BrowseOptionsScope.ReadListDetail).sortField,
        )
        assertFalse(BrowseOptionsScope.SeriesDetail.sortFields.contains(SortReadListOrder))
    }

    @Test
    fun `a legacy token is mapped instead of being printed as a raw sort chip`() {
        assertEquals(
            "metadata.titleSort",
            BrowseOptions(sortField = "titleSort").normalizedFor(BrowseOptionsScope.LibrarySeries).sortField,
        )
        assertEquals(
            "series",
            BrowseOptions(sortField = "number").normalizedFor(BrowseOptionsScope.LibraryBooks).sortField,
        )
    }
}
