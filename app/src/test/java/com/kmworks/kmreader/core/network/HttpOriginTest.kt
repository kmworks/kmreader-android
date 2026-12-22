package com.kmworks.kmreader.core.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpOriginTest {
    @Test
    fun `same scheme host and effective port allow scoped headers`() {
        assertTrue(allows("https://komga.example.com", "https://komga.example.com/api"))
        assertTrue(allows("https://komga.example.com", "https://komga.example.com:443/api"))
        assertTrue(allows("http://komga.example.com:80", "http://KOMGA.example.com/api"))
        assertTrue(allows("https://komga.example.com:25600", "https://komga.example.com:25600/other"))
    }

    @Test
    fun `host and port changes reject scoped headers`() {
        assertFalse(allows("https://komga.example.com", "https://other.example.com"))
        assertFalse(allows("https://komga.example.com", "https://sub.komga.example.com"))
        assertFalse(allows("https://komga.example.com", "https://komga.example.com:25600"))
        assertFalse(allows("http://komga.example.com:25600", "http://komga.example.com:25601"))
    }

    @Test
    fun `only same-host default-port HTTP to HTTPS upgrades are allowed`() {
        assertTrue(allows("http://komga.example.com", "https://komga.example.com"))
        assertTrue(allows("http://komga.example.com:80", "https://komga.example.com:443"))
        assertFalse(allows("http://komga.example.com:8080", "https://komga.example.com"))
        assertFalse(allows("http://komga.example.com", "https://komga.example.com:8443"))
    }

    @Test
    fun `HTTPS to HTTP downgrades reject scoped headers`() {
        assertFalse(allows("https://komga.example.com", "http://komga.example.com"))
        assertFalse(allows("https://komga.example.com:443", "http://komga.example.com:80"))
        assertFalse(allows("https://komga.example.com:25600", "http://komga.example.com:25600"))
    }

    @Test
    fun `IPv6 uses the same origin and port rules`() {
        assertTrue(allows("http://[::1]", "http://[::1]:80/api"))
        assertTrue(allows("http://[::1]", "https://[::1]/api"))
        assertFalse(allows("https://[::1]", "https://[::1]:25600/api"))
    }

    @Test
    fun `missing origin or target rejects scoped headers`() {
        assertFalse(HttpOrigin.allowsScopedHeaders(null, "https://komga.example.com".toHttpUrl()))
        assertFalse(HttpOrigin.allowsScopedHeaders("https://komga.example.com".toHttpUrl(), null))
    }

    private fun allows(origin: String, target: String): Boolean =
        HttpOrigin.allowsScopedHeaders(origin.toHttpUrl(), target.toHttpUrl())
}
