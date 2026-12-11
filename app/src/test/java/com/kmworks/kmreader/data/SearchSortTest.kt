package com.kmworks.kmreader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the search tab's relevance sort token: it is the tab's default, the first entry of its sort
 * card, and it never leaks into a catalogue panel (which sorts by a real field). Also pins the sort
 * vocabulary: only the series plain title field is gone, leaving metadata.titleSort as its sole
 * 标题 entry, while books keep 标题.
 */
class SearchSortTest {
    @Test
    fun searchDefaultsToRelevance() {
        assertEquals(SortRelevance, defaultSearchOptions(BrowseContentType.Series).sortField)
        assertEquals(SortRelevance, defaultSearchOptions(BrowseContentType.Books).sortField)
    }

    @Test
    fun catalogueDefaultsStayTheirOwnFirstField() {
        assertEquals("metadata.titleSort", defaultBrowseOptions(BrowseContentType.Series).sortField)
        assertEquals("series", defaultBrowseOptions(BrowseContentType.Books).sortField)
    }

    @Test
    fun searchSortCardStartsWithRelevance() {
        assertEquals(SortRelevance, searchSortFieldsFor(BrowseContentType.Series).first())
        assertEquals(SortRelevance, searchSortFieldsFor(BrowseContentType.Books).first())
        // The catalogue vocabularies themselves must not offer it
        assertFalse(SortRelevance in sortFieldsFor(BrowseContentType.Series))
        assertFalse(SortRelevance in sortFieldsFor(BrowseContentType.Books))
    }

    @Test
    fun relevanceHasNoDirection() {
        assertFalse(supportsSortDirection(SortRelevance, BrowseContentType.Series))
        assertFalse(supportsSortDirection(SortRelevance, BrowseContentType.Books))
        assertTrue(supportsSortDirection("metadata.titleSort", BrowseContentType.Series))
        assertFalse(supportsSortDirection("random", BrowseContentType.Series))
    }

    @Test
    fun normalizationKeepsRelevanceOnlyForTheSearchPanel() {
        assertEquals(SortRelevance, normalizeSortField(SortRelevance, BrowseContentType.Series, allowRelevance = true))
        assertEquals(SortRelevance, normalizeSortField(SortRelevance, BrowseContentType.Books, allowRelevance = true))
        // A catalogue panel falls back to its own default field instead of showing a dead chip
        assertEquals("metadata.titleSort", normalizeSortField(SortRelevance, BrowseContentType.Series))
        assertEquals("series", normalizeSortField(SortRelevance, BrowseContentType.Books))
    }

    @Test
    fun pickedFieldsSurviveNormalization() {
        assertEquals("random", normalizeSortField("random", BrowseContentType.Series))
        assertEquals("series", normalizeSortField("series", BrowseContentType.Books))
    }

    @Test
    fun resetReturnsThePanelToItsDefaultSort() {
        // The search panel resets to relevance, a catalogue panel to its own first field
        assertEquals(SortRelevance, resetOptionsFor(BrowseContentType.Series, searchSortFieldsFor(BrowseContentType.Series)).sortField)
        assertEquals(SortRelevance, resetOptionsFor(BrowseContentType.Books, searchSortFieldsFor(BrowseContentType.Books)).sortField)
        assertEquals("metadata.titleSort", resetOptionsFor(BrowseContentType.Series, sortFieldsFor(BrowseContentType.Series)).sortField)
        assertEquals("series", resetOptionsFor(BrowseContentType.Books, sortFieldsFor(BrowseContentType.Books)).sortField)

        // Reset clears the conditions and the direction together with the field
        val reset = resetOptionsFor(BrowseContentType.Series, searchSortFieldsFor(BrowseContentType.Series))
        assertTrue(reset.sortAscending)
        assertTrue(reset.authors.isEmpty())
    }

    @Test
    fun plainTitleFieldIsDroppedOnlyForSeries() {
        // The series vocabulary keeps just the sort key, shown as 标题.
        assertFalse("metadata.title" in sortFieldsFor(BrowseContentType.Series))
        assertFalse("metadata.title" in searchSortFieldsFor(BrowseContentType.Series))
        assertFalse("metadata.title" in listOrderSortFields(BrowseContentType.Series))
        // A series preset saved with the removed field resolves to the surviving title key.
        assertEquals("metadata.titleSort", normalizeSortField("metadata.title", BrowseContentType.Series))
        // Books still offer their own 标题 field everywhere, including legacy tokens.
        assertTrue("metadata.title" in sortFieldsFor(BrowseContentType.Books))
        assertTrue("metadata.title" in searchSortFieldsFor(BrowseContentType.Books))
        assertTrue("metadata.title" in listOrderSortFields(BrowseContentType.Books))
        assertEquals("metadata.title", normalizeSortField("metadata.title", BrowseContentType.Books))
        assertEquals("metadata.title", normalizeSortField("title", BrowseContentType.Books))
    }

    @Test
    fun presetSortFollowsThePanelItIsAppliedIn() {
        // Saved in the search panel with relevance, applied there again: still relevance
        val searchPreset = SavedFilter("s", BrowseContentType.Series, defaultSearchOptions(BrowseContentType.Series))
        assertEquals(
            SortRelevance,
            searchPreset.appliedTo(BrowseContentType.Series, searchSortFieldsFor(BrowseContentType.Series)).sortField,
        )
        // The same preset dropped into a catalogue panel: relevance is not on the menu, so its default field
        assertEquals(
            "metadata.titleSort",
            searchPreset.appliedTo(BrowseContentType.Series, sortFieldsFor(BrowseContentType.Series)).sortField,
        )
        // A preset carrying a real field keeps it
        val bookPreset = SavedFilter("b", BrowseContentType.Books, defaultBrowseOptions(BrowseContentType.Books))
        assertEquals(
            "series",
            bookPreset.appliedTo(BrowseContentType.Books, sortFieldsFor(BrowseContentType.Books)).sortField,
        )
    }
}
