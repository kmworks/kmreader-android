package com.kmworks.kmreader.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StableIdsTest {

    @Test
    fun reservedRestoredBookIdIsNotTakenByCollidingSibling() {
        // "Aa" and "BB" share the same Java String hashCode, the original collision cause.
        val restoredDto = "Aa"
        val siblingDto = "BB"
        assertEquals(restoredDto.hashCode(), siblingDto.hashCode())

        val savedStableId = siblingDto.hashCode()
        assertTrue(StableIds.reserveBook(savedStableId, restoredDto))
        assertEquals(savedStableId, StableIds.book(restoredDto))
        assertNotEquals(savedStableId, StableIds.book(siblingDto))
        assertEquals(savedStableId, StableIds.book(restoredDto))
    }

    @Test
    fun reservedReadListIdIsStableAndCannotBeStolen() {
        val savedStableId = 987_123
        assertTrue(StableIds.reserveReadList(savedStableId, "readlist-restored"))
        assertEquals(savedStableId, StableIds.readList("readlist-restored"))
        assertFalse(StableIds.reserve("book", savedStableId, "another"))
        assertTrue(StableIds.reserve(StableIds.KIND_READLIST, savedStableId, "readlist-restored"))
    }

    @Test
    fun claimEvictsCollidingOwnerInsteadOfSharingItsId() {
        // "Aa" and "BB" share the same Java String hashCode: the sibling allocates the saved id
        // first (as a sibling list projected before the restored reader), then the restored route
        // claims that saved stable id and the sibling must move to a fresh id.
        // Unique suffix keeps these DTOs apart from the pair the other test reserves in the shared
        // allocator while preserving the hashCode collision (equal hashes + same suffix still collide).
        val restoredDto = "Aa#claim"
        val siblingDto = "BB#claim"
        assertEquals(restoredDto.hashCode(), siblingDto.hashCode())
        val savedStableId = restoredDto.hashCode()
        assertEquals(savedStableId, StableIds.book(siblingDto))

        StableIds.claimBook(savedStableId, restoredDto)
        assertEquals(savedStableId, StableIds.book(restoredDto))
        assertNotEquals(savedStableId, StableIds.book(siblingDto))
        assertEquals(savedStableId, StableIds.book(restoredDto))
    }
}
