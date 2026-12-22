package com.kmworks.kmreader.core.auth

import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gate rendering predicates (mirrors the iOS ProtectedAccessController.canRender / cover rules). */
class ProtectedAccessGateTest {

    @Test
    fun `unlocked locked and unlocking render only their own instance`() {
        assertTrue(ProtectedAccessGate.Unlocked("a").canRender("a"))
        assertTrue(ProtectedAccessGate.Locked("a", promptsOnReturn = true).canRender("a"))
        assertTrue(ProtectedAccessGate.Unlocking("a").canRender("a"))
        assertFalse(ProtectedAccessGate.Unlocked("a").canRender("b"))
        assertFalse(ProtectedAccessGate.Locked("a", promptsOnReturn = true).canRender("b"))
    }

    @Test
    fun `checking and switching never render`() {
        assertFalse(ProtectedAccessGate.Checking("a").canRender("a"))
        assertFalse(ProtectedAccessGate.Checking(null).canRender("a"))
        assertFalse(ProtectedAccessGate.Switching.canRender("a"))
    }

    @Test
    fun `cover is presented for locked unlocking and switching only`() {
        assertTrue(ProtectedAccessGate.Locked("a", promptsOnReturn = false).isCoverPresented)
        assertTrue(ProtectedAccessGate.Unlocking("a").isCoverPresented)
        assertTrue(ProtectedAccessGate.Switching.isCoverPresented)
        assertFalse(ProtectedAccessGate.Unlocked("a").isCoverPresented)
        assertFalse(ProtectedAccessGate.Checking("a").isCoverPresented)
    }

    @Test
    fun `local instance maps to the empty key and signed out to null`() {
        assertEquals("", ActiveSession.Local("local#test").protectedGateKey)
        assertNull(ActiveSession.SignedOut.protectedGateKey)
    }

    @Test
    fun `komga session is named by its cache namespace`() {
        val config = ServerConfig(
            baseUrl = "https://komga.example.com/",
            username = "alice",
            password = "pw",
            cacheKeyUrl = "https://komga.example.com",
        )
        assertEquals(config.cacheNamespace, ActiveSession.Komga(config).protectedGateKey)
        // The key survives endpoint failover: the cache anchor, not the active address, names it.
        val failedOver = config.copy(baseUrl = "https://lan.example.com")
        assertEquals(
            ActiveSession.Komga(config).protectedGateKey,
            ActiveSession.Komga(failedOver).protectedGateKey,
        )
    }
}
