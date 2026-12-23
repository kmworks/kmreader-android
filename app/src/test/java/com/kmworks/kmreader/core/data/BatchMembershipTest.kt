package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.ReadStatus
import com.kmworks.kmreader.data.TriState
import com.kmworks.kmreader.data.hasActiveConditions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchMembershipTest {

    @Test
    fun `append keeps selection order and removes duplicates and existing members`() {
        assertEquals(
            listOf("book-3", "book-2"),
            memberIdsToAppend(
                existingIds = listOf("book-1"),
                selectedIds = listOf("book-3", "book-1", "book-2", "book-3"),
            ),
        )
    }

    @Test
    fun `removal guard rejects emptying the full membership`() {
        val members = listOf("one", "two", "three")

        assertFalse(canRemoveSelectedMembers(members, members))
        assertFalse(canRemoveSelectedMembers(members, members + "not-in-list"))
    }

    @Test
    fun `removal guard compares with full membership rather than a loaded page`() {
        val members = listOf("one", "two", "three")

        assertTrue(canRemoveSelectedMembers(members, listOf("one", "two")))
        assertTrue(canRemoveSelectedMembers(members, listOf("three")))
    }

    @Test
    fun `removal guard rejects empty input`() {
        assertFalse(canRemoveSelectedMembers(emptyList(), listOf("one")))
        assertFalse(canRemoveSelectedMembers(listOf("one"), emptyList()))
    }

    @Test
    fun `filtered candidates contain only loaded matches`() {
        val candidates = batchCandidateIds(
            fullMemberIds = listOf(1, 2, 3, 4),
            loadedIds = listOf(2, 4, 4),
            isFiltered = true,
        )

        assertEquals(listOf(2, 4), candidates)
        assertEquals(listOf(2, 4), selectedIdsInDisplayOrder(candidates, setOf(1, 2, 3, 4)))
    }

    @Test
    fun `unfiltered candidates merge full membership with newly loaded members`() {
        val candidates = batchCandidateIds(
            fullMemberIds = listOf(1, 2, 3),
            loadedIds = listOf(2, 4),
            isFiltered = false,
        )

        assertEquals(listOf(1, 2, 3, 4), candidates)
    }

    @Test
    fun `active conditions detect filters independently of sort`() {
        val sortedOnly = BrowseOptions(sortField = "metadata.title", sortAscending = false)
        assertFalse(sortedOnly.hasActiveConditions(BrowseContentType.Books))

        val readFilter = sortedOnly.copy(readStatuses = mapOf(ReadStatus.Read to TriState.Include))
        assertTrue(readFilter.hasActiveConditions(BrowseContentType.Books))

        val excludedDeleted = sortedOnly.copy(deleted = TriState.Exclude)
        assertTrue(excludedDeleted.hasActiveConditions(BrowseContentType.Books))

        val downloadFilter = sortedOnly.copy(downloadFilter = BrowseDownloadFilter.Downloaded)
        assertTrue(downloadFilter.hasActiveConditions(BrowseContentType.Books))

        val seriesOnlyFilter = sortedOnly.copy(publishers = listOf("Publisher"))
        assertFalse(seriesOnlyFilter.hasActiveConditions(BrowseContentType.Books))
        assertTrue(seriesOnlyFilter.hasActiveConditions(BrowseContentType.Series))
    }
}
