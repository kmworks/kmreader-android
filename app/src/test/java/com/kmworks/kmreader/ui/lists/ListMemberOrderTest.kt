package com.kmworks.kmreader.ui.lists

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.SortListOrder
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.isListOrder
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
    fun `default options mean list order on a list detail page`() {
        assertTrue(defaultBrowseOptions(BrowseContentType.Books).isListOrder(BrowseContentType.Books))
        assertTrue(defaultBrowseOptions(BrowseContentType.Books).copy(sortField = SortListOrder)
            .isListOrder(BrowseContentType.Books))
        assertFalse(
            defaultBrowseOptions(BrowseContentType.Books).copy(sortField = "random")
                .isListOrder(BrowseContentType.Books),
        )
    }
}
