package com.kmworks.kmreader.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The id scheme is durable catalog data: these tests pin what may and may not change. */
class LocalIdsTest {

    @Test
    fun `only the local prefixes are treated as local`() {
        val book = LocalIds.newBookId()
        assertTrue(LocalIds.isBook(book))
        assertTrue(LocalIds.isLocal(book))
        // A Komga id is a UUID; it must never be routed to the local catalog.
        assertFalse(LocalIds.isLocal("8f14e45f-ceea-467a-9c4d-1b7f9b3a1c11"))
        assertFalse(LocalIds.isLocal(null))
        assertFalse(LocalIds.isLocal(""))
        // The two prefixes do not answer for each other.
        assertFalse(LocalIds.isSeries(book))
        assertTrue(LocalIds.isSeries(LocalIds.seriesIdForKey("Saga")))
        assertFalse(LocalIds.isBook(LocalIds.seriesIdForKey("Saga")))
    }

    @Test
    fun `book ids are unique per import`() {
        assertNotEquals(LocalIds.newBookId(), LocalIds.newBookId())
    }

    @Test
    fun `series ids are deterministic so a second volume joins the existing series`() {
        assertEquals(LocalIds.seriesIdForKey("Saga"), LocalIds.seriesIdForKey("Saga"))
        assertNotEquals(LocalIds.seriesIdForKey("Saga"), LocalIds.seriesIdForKey("Saga Deluxe"))
    }

    @Test
    fun `series ids are fixed width hex and never collide on case`() {
        val id = LocalIds.seriesIdForKey("Saga")
        val hash = id.removePrefix(LocalIds.SERIES_PREFIX)
        assertEquals(32, hash.length)
        assertTrue(hash.all { it in "0123456789abcdef" })
        // Case is part of the key: the digest must distinguish it, unlike String.hashCode folding.
        assertNotEquals(LocalIds.seriesIdForKey("saga"), LocalIds.seriesIdForKey("SAGA"))
    }
}
