package com.kmworks.kmreader.core.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 5-minute protected-access window (mirrors the iOS protectedAccessCacheDuration). */
class ProtectedAccessCacheTest {

    @Test
    fun `no access before the first grant`() {
        val cache = ProtectedAccessCache { 1_000L }
        assertFalse(cache.hasAccess)
    }

    @Test
    fun `grant opens the window and expiry closes it`() {
        var now = 1_000L
        val cache = ProtectedAccessCache(durationMs = 5 * 60 * 1000L) { now }

        cache.grant()
        assertTrue(cache.hasAccess)

        now += 4 * 60 * 1000L
        assertTrue(cache.hasAccess)

        now += 2 * 60 * 1000L
        assertFalse(cache.hasAccess)
    }

    @Test
    fun `a new grant renews the window`() {
        var now = 0L
        val cache = ProtectedAccessCache(durationMs = 100L) { now }
        cache.grant()
        now += 90L
        cache.grant()
        now += 90L
        assertTrue(cache.hasAccess)
        now += 20L
        assertFalse(cache.hasAccess)
    }

    @Test
    fun `clear revokes access immediately`() {
        val cache = ProtectedAccessCache { 1_000L }
        cache.grant()
        cache.clear()
        assertFalse(cache.hasAccess)
    }
}
