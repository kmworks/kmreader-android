package com.kmworks.kmreader.core.data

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
}
