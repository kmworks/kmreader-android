package com.kmworks.kmreader.core.local.content

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverMissCacheTest {

    private var now = 0L
    private val cache = CoverMissCache(ttlMs = 1_000L) { now }

    @Test
    fun `a miss is skipped until it expires`() {
        cache.recordMiss("book")

        assertTrue(cache.shouldSkip("book"))

        now += 999
        assertTrue(cache.shouldSkip("book"))

        now += 2
        assertFalse(cache.shouldSkip("book"))
    }

    @Test
    fun `a success clears the miss`() {
        cache.recordMiss("book")
        cache.recordHit("book")

        assertFalse(cache.shouldSkip("book"))
    }

    @Test
    fun `deleting a book clears only its own entry`() {
        cache.recordMiss("book")
        cache.recordMiss("other")

        cache.clear("book")

        assertFalse(cache.shouldSkip("book"))
        assertTrue(cache.shouldSkip("other"))
    }
}
