package com.kmworks.kmreader.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Endpoint bookkeeping contract:
 * - the same server reached through several addresses is ONE instance with one cache namespace,
 * - the cache anchor survives endpoint switches and stays backwards compatible with rows written
 *   before endpoints existed,
 * - blank and duplicate addresses never enter the list and priority order is preserved.
 */
class ServerEndpointTest {

    private val instance = ServerInstance(
        name = "Home",
        baseUrl = "https://komga.example.com",
        endpoints = listOf(
            ServerEndpoint(name = "Public", url = "https://komga.example.com"),
            ServerEndpoint(name = "Lan", url = "http://192.168.1.10:25600"),
            ServerEndpoint(name = "", url = "https://tail.example.net/komga"),
        ),
        username = "reader",
        password = "secret",
        cacheKeyUrl = "https://komga.example.com",
    )

    @Test
    fun `normalized drops blank addresses, duplicates and keeps priority order`() {
        val list = ServerEndpoint.normalized(
            listOf(
                ServerEndpoint(name = "  Public  ", url = "https://komga.example.com/"),
                ServerEndpoint(name = "Blank", url = "   "),
                ServerEndpoint(name = "Lan", url = "https://komga.example.com"),
                ServerEndpoint(name = " Tail ", url = "https://tail.example.net"),
            ),
        )
        assertEquals(2, list.size)
        assertEquals("Public", list[0].name)
        assertEquals("https://komga.example.com", list[0].url)
        assertEquals("Tail", list[1].name)
    }

    @Test
    fun `display url drops the scheme but keeps the path`() {
        assertEquals("192.168.1.10:25600", ServerEndpoint(name = "", url = "http://192.168.1.10:25600").displayUrl)
        assertEquals("tail.example.net/komga", ServerEndpoint(name = "", url = "https://tail.example.net/komga/").displayUrl)
    }

    @Test
    fun `switching address keeps one cache namespace`() {
        val public = instance.toConfig()
        val lan = instance.copy(baseUrl = "http://192.168.1.10:25600").toConfig()
        assertEquals(public.cacheNamespace, lan.cacheNamespace)
        // The token identity, by contrast, follows the address: a session token is host scoped.
        assertTrue(public.sessionIdentity != lan.sessionIdentity)
    }

    @Test
    fun `a row written before endpoints existed keeps its original cache key`() {
        val legacy = ServerInstance(baseUrl = "https://old.example.com/", username = "reader")
        val normalized = legacy.normalized()
        assertEquals("https://old.example.com", normalized.baseUrl)
        assertEquals("https://old.example.com", normalized.cacheKeyUrl)
        assertEquals(1, normalized.endpoints.size)
        // Exactly the namespace the caches already use, so no migration is needed.
        assertEquals(
            "https://old.example.com#reader",
            normalized.toConfig().cacheNamespace,
        )
    }

    @Test
    fun `containsUrl matches any saved address regardless of trailing slash`() {
        assertTrue(instance.containsUrl("http://192.168.1.10:25600/"))
        assertTrue(instance.containsUrl("https://tail.example.net/komga"))
        assertFalse(instance.containsUrl("http://192.168.1.11:25600"))
        assertFalse(instance.containsUrl(""))
    }

    @Test
    fun `the active address is always part of the endpoint list`() {
        // Rows can be edited into a state where baseUrl names an address the list no longer holds
        // (e.g. an older writer only touched baseUrl); the edit screen must still show it as a row.
        val stale = ServerInstance(
            baseUrl = "https://only.example.com",
            endpoints = listOf(ServerEndpoint(name = "Lan", url = "http://192.168.1.10:25600")),
            username = "reader",
            cacheKeyUrl = "https://only.example.com",
        )
        assertEquals(2, stale.allEndpoints.size)
        assertEquals("https://only.example.com", stale.allEndpoints.last().url)
        assertEquals(2, stale.normalized().endpoints.size)
    }

    @Test
    fun `logging in through a new address keeps the anchor and appends the address`() {
        val config = ServerConfig(
            baseUrl = "https://new.example.org",
            username = "reader",
            password = "secret",
        )
        val refreshed = ServerInstance.fromConfig(
            config,
            existingId = instance.id,
            createdAt = instance.createdAt,
            endpoints = instance.endpoints,
            cacheKeyUrl = instance.cacheKeyUrl,
        )
        assertEquals(instance.id, refreshed.id)
        assertEquals("https://komga.example.com", refreshed.cacheKeyUrl)
        // Login activates the upserted row, so the active config must not anchor caches to the new address.
        assertEquals("https://komga.example.com#reader", refreshed.toConfig().cacheNamespace)
        assertEquals("https://new.example.org", refreshed.baseUrl)
        assertEquals(4, refreshed.endpoints.size)
        assertEquals("https://new.example.org", refreshed.endpoints.last().url)
    }
}
