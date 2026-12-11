package com.kmworks.kmreader.ui.lists

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.defaultListOrderOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadListBrowseContractTest {

    @Test
    fun listOrderSuppressesSortToPreserveManualOrder() {
        // The list's own sequence is an explicit sort choice now (like relevance on the search tab),
        // not a side effect of the untouched defaults.
        assertEquals(
            emptyList<String>(),
            readListSortOverride(defaultListOrderOptions(BrowseContentType.Books)),
        )
    }

    @Test
    fun explicitSortUsesBookSortMapping() {
        val custom = defaultBrowseOptions(BrowseContentType.Books).copy(
            sortField = "metadata.title",
            sortAscending = false,
        )

        assertNull(readListSortOverride(custom))
    }
}
