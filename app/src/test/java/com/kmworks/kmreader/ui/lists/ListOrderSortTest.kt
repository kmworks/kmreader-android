package com.kmworks.kmreader.ui.lists

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.SortCollectionOrder
import com.kmworks.kmreader.data.SortReadListOrder
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.defaultListOrderOptions
import com.kmworks.kmreader.data.listOrderSortFields
import com.kmworks.kmreader.data.listOrderTokenFor
import com.kmworks.kmreader.data.normalizeSortField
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
}
