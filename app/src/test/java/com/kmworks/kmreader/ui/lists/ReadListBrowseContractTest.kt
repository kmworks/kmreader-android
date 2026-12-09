package com.kmworks.kmreader.ui.lists

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.defaultBrowseOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadListBrowseContractTest {

    @Test
    fun defaultOptionsSuppressSortToPreserveManualOrder() {
        assertEquals(emptyList<String>(), readListSortOverride(defaultBrowseOptions(BrowseContentType.Books)))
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
