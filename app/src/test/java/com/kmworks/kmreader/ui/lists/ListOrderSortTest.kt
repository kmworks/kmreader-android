package com.kmworks.kmreader.ui.lists

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BookSortFields
import com.kmworks.kmreader.data.SeriesSortFields
import com.kmworks.kmreader.data.SortCollectionOrder
import com.kmworks.kmreader.data.SortReadListOrder
import com.kmworks.kmreader.data.TriState
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.defaultListOrderOptions
import com.kmworks.kmreader.data.defaultUnorderedListSortField
import com.kmworks.kmreader.data.listOptionsAfterOrderedChange
import com.kmworks.kmreader.data.listOptionsFor
import com.kmworks.kmreader.data.listOrderSortFields
import com.kmworks.kmreader.data.listOrderTokenFor
import com.kmworks.kmreader.data.listSortFields
import com.kmworks.kmreader.data.normalizeSortField
import com.kmworks.kmreader.data.resetOptionsFor
import com.kmworks.kmreader.data.supportsSortDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** List order is a real Komga sort property, with a direction, like the kmrs webui uses it. */
class ListOrderSortTest {

    @Test
    fun `each list detail has its own sort property`() {
        assertEquals(SortCollectionOrder, listOrderTokenFor(BrowseContentType.Series))
        assertEquals(SortReadListOrder, listOrderTokenFor(BrowseContentType.Books))
    }

    @Test
    fun `list order is the default and leads the panel vocabulary`() {
        assertEquals(
            SortCollectionOrder,
            defaultListOrderOptions(BrowseContentType.Series).sortField,
        )
        assertEquals(SortReadListOrder, listOrderSortFields(BrowseContentType.Books).first())
    }

    @Test
    fun `list order supports a direction`() {
        assertTrue(supportsSortDirection(SortCollectionOrder, BrowseContentType.Series))
        assertTrue(supportsSortDirection(SortReadListOrder, BrowseContentType.Books))
    }

    @Test
    fun `the token is kept only by panels that offer it`() {
        assertEquals(
            SortReadListOrder,
            normalizeSortField(SortReadListOrder, BrowseContentType.Books, allowListOrder = true),
        )
        assertEquals(
            defaultBrowseOptions(BrowseContentType.Books).sortField,
            normalizeSortField(SortReadListOrder, BrowseContentType.Books),
        )
    }

    @Test
    fun `an unordered list does not offer its sequence`() {
        assertEquals(SeriesSortFields, listSortFields(BrowseContentType.Series, ordered = false))
        assertEquals(BookSortFields, listSortFields(BrowseContentType.Books, ordered = false))
        // An ordered list keeps the sequence in front of its fields.
        assertEquals(
            listOrderSortFields(BrowseContentType.Series),
            listSortFields(BrowseContentType.Series, ordered = true),
        )
    }

    @Test
    fun `an unordered list defaults to title or release date`() {
        val series = listOptionsFor(BrowseContentType.Series, orderedOptions(BrowseContentType.Series), ordered = false)
        assertEquals("metadata.titleSort", series.sortField)
        assertTrue(series.sortAscending)

        val books = listOptionsFor(BrowseContentType.Books, orderedOptions(BrowseContentType.Books), ordered = false)
        assertEquals("metadata.releaseDate", books.sortField)
        assertTrue(books.sortAscending)
    }

    @Test
    fun `the narrowed default is a field the page can actually sort by`() {
        assertTrue(defaultUnorderedListSortField(BrowseContentType.Series) in SeriesSortFields)
        assertTrue(defaultUnorderedListSortField(BrowseContentType.Books) in BookSortFields)
    }

    @Test
    fun `an ordered list keeps its sequence and direction`() {
        val descending = orderedOptions(BrowseContentType.Series).copy(sortAscending = false)
        assertEquals(descending, listOptionsFor(BrowseContentType.Series, descending, ordered = true))
    }

    @Test
    fun `a field choice on an unordered list is left alone`() {
        val books = BrowseOptions(sortField = "metadata.title", sortAscending = false, tags = listOf("x"))
        assertEquals(books, listOptionsFor(BrowseContentType.Books, books, ordered = false))
    }

    @Test
    fun `narrowing keeps the conditions the panel collected`() {
        val stored = orderedOptions(BrowseContentType.Books).copy(tags = listOf("ongoing"), oneshot = TriState.Include)
        val narrowed = listOptionsFor(BrowseContentType.Books, stored, ordered = false)

        assertEquals(listOf("ongoing"), narrowed.tags)
        assertEquals(TriState.Include, narrowed.oneshot)
    }

    @Test
    fun `toggling ordered shows the sequence, toggling it off falls back to a field`() {
        val fieldSort = BrowseOptions(sortField = "metadata.releaseDate", tags = listOf("x"))
        val on = listOptionsAfterOrderedChange(BrowseContentType.Books, fieldSort, ordered = true)
        assertEquals(SortReadListOrder, on.sortField)
        assertTrue(on.sortAscending)
        assertEquals(listOf("x"), on.tags)

        val off = listOptionsAfterOrderedChange(BrowseContentType.Books, on, ordered = false)
        assertEquals("metadata.releaseDate", off.sortField)
    }

    @Test
    fun `a list panel resets to its own default sort`() {
        assertEquals(
            "metadata.releaseDate",
            resetOptionsFor(BrowseContentType.Books, BookSortFields, defaultSortField = "metadata.releaseDate").sortField,
        )
        // A catalogue panel keeps resetting to the first entry of its vocabulary.
        assertEquals(
            BookSortFields.first(),
            resetOptionsFor(BrowseContentType.Books, BookSortFields).sortField,
        )
    }

    private fun orderedOptions(contentType: BrowseContentType): BrowseOptions =
        defaultBrowseOptions(contentType).copy(sortField = listOrderTokenFor(contentType))
}
