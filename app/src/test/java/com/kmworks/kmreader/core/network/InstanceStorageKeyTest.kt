package com.kmworks.kmreader.core.network

import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.local.session.LocalInstance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Per-instance preference keys. The Komga key must never change (existing scopes and pins live under
 * it), and On My Device must not share it: it preserves the Komga config while it is active.
 */
class InstanceStorageKeyTest {

    @Test
    fun `a Komga session keeps the key its configuration always had`() {
        val config = ServerConfig(baseUrl = "https://a.example", username = "alice")

        assertEquals(
            (config as ServerConfig?).instanceStorageKey(),
            ActiveSession.Komga(config).instanceStorageKey(),
        )
    }

    @Test
    fun `the local instance does not share the preserved server's namespace`() {
        val config = ServerConfig(baseUrl = "https://a.example", username = "alice")

        assertNotEquals(
            ActiveSession.Komga(config).instanceStorageKey(),
            ActiveSession.Local().instanceStorageKey(),
        )
    }

    @Test
    fun `the local key is stable and distinct per instance id`() {
        assertEquals(
            ActiveSession.Local().instanceStorageKey(),
            ActiveSession.Local().instanceStorageKey(),
        )
        assertNotEquals(
            ActiveSession.Local().instanceStorageKey(),
            ActiveSession.Local(instanceId = "other").instanceStorageKey(),
        )
        assertTrue(ActiveSession.Local().instanceStorageKey().startsWith("local"))
        assertTrue(LocalInstance.cacheNamespace().contains(LocalInstance.ID))
    }

    @Test
    fun `signed out has no instance key`() {
        assertEquals("", ActiveSession.SignedOut.instanceStorageKey())
    }
}
