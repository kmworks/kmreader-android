package com.kmworks.kmreader.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Session-token contract (iOS `APIClient.applyAuthHeaders` parity):
 * a stored `X-Auth-Token` replaces per-request Basic auth, API-key instances keep their key beside
 * the token so Komga can fall back to it, and the token is scoped to the host + account that issued
 * it — a second address of the same server is a different identity.
 */
class KomgaAuthHeadersTest {

    private val basic = ServerConfig(
        baseUrl = "https://komga.example.com",
        username = "reader",
        password = "secret",
    )
    private val key = ServerConfig(baseUrl = "https://komga.example.com", apiKey = "api-key")

    @Test
    fun `a session token replaces basic auth`() {
        val headers = komgaAuthHeaders(basic, "session")
        assertEquals("session", headers["X-Auth-Token"])
        assertNull(headers["Authorization"])
        assertNull(headers["X-API-Key"])
    }

    @Test
    fun `an api key instance keeps its key beside the token`() {
        // Komga skips re-authenticating the key while the session is valid and falls back to it once
        // the token expires, which only works when the key rides along (iOS does the same).
        val headers = komgaAuthHeaders(key, "session")
        assertEquals("session", headers["X-Auth-Token"])
        assertEquals("api-key", headers["X-API-Key"])
        assertNull(headers["Authorization"])
    }

    @Test
    fun `without a token the request carries the credential`() {
        val basicHeaders = komgaAuthHeaders(basic, "")
        assertEquals(1, basicHeaders.size)
        assertNotNull(basicHeaders["Authorization"])
        assertNull(basicHeaders["X-Auth-Token"])

        val keyHeaders = komgaAuthHeaders(key, "")
        assertEquals("api-key", keyHeaders["X-API-Key"])
        assertNull(keyHeaders["X-Auth-Token"])
    }

    @Test
    fun `a token belongs to one host and one account`() {
        assertEquals(basic.sessionIdentity, basic.copy().sessionIdentity)
        assertNotEquals(basic.sessionIdentity, basic.copy(username = "other").sessionIdentity)
        // Another address of the same server must not reuse this token.
        assertNotEquals(
            basic.sessionIdentity,
            basic.copy(baseUrl = "https://lan.komga.local:25600").sessionIdentity,
        )
        // A trailing slash is the same host, so it resolves to the same stored token.
        assertEquals(
            basic.sessionIdentity,
            basic.copy(baseUrl = "https://komga.example.com/").sessionIdentity,
        )
    }

    @Test
    fun `a late response is only trusted for the address it came from`() {
        assertTrue(targetsBaseUrl("https://komga.example.com", "https://komga.example.com"))
        assertTrue(targetsBaseUrl("https://komga.example.com/api/v2/users/me", "https://komga.example.com"))
        assertTrue(targetsBaseUrl("https://komga.example.com:25600/api/v2/users/me", "https://komga.example.com:25600"))
        // A different port, scheme or a look-alike host is a different address.
        assertFalse(targetsBaseUrl("https://komga.example.com:25600/api", "https://komga.example.com"))
        assertFalse(targetsBaseUrl("http://komga.example.com/api", "https://komga.example.com"))
        assertFalse(targetsBaseUrl("https://komga.example.com.evil.io/api", "https://komga.example.com"))
        assertFalse(targetsBaseUrl("https://komga.example.com/api", ""))
    }
}
