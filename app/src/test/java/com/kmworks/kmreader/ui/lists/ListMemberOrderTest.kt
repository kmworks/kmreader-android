package com.kmworks.kmreader.ui.lists

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.SortListOrder
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.defaultListOrderOptions
import com.kmworks.kmreader.data.listOrderSortFields
import com.kmworks.kmreader.data.normalizeSortField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListMemberOrderTest {

    @Test
    fun `rows follow the membership sequence, not the query's sort`() {
        val ordered = listOf(3, 1, 2).inListOrder(
            memberIds = listOf("1", "2", "3"),
            idOf = { it },
            stableIdOf = { it.toInt() },
        )

        assertEquals(listOf(1, 2, 3), ordered)
    }

    @Test
    fun `a row outside the membership goes last without disturbing the others`() {
        val ordered = listOf(9, 3, 1, 2).inListOrder(
            memberIds = listOf("1", "2", "3"),
            idOf = { it },
            stableIdOf = { it.toInt() },
        )

        assertEquals(listOf(1, 2, 3, 9), ordered)
    }

    @Test
    fun `an ordered list defaults to list order, like search defaults to relevance`() {
        assertEquals(
            SortListOrder,
            defaultListOrderOptions(BrowseContentType.Books).sortField,
        )
        assertEquals(
            SortListOrder,
            listOrderSortFields(BrowseContentType.Series).first(),
        )
        assertEquals(emptyList<String>(), readListSortOverride(defaultListOrderOptions(BrowseContentType.Books)))
        assertEquals(null, readListSortOverride(defaultBrowseOptions(BrowseContentType.Books)))
    }

    @Test
    fun `the token is kept only by panels that offer it`() {
        assertEquals(
            SortListOrder,
            normalizeSortField(SortListOrder, BrowseContentType.Books, allowListOrder = true),
        )
        assertEquals(
            defaultBrowseOptions(BrowseContentType.Books).sortField,
            normalizeSortField(SortListOrder, BrowseContentType.Books),
        )
    }
}
