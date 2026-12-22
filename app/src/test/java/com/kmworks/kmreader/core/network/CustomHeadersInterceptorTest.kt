package com.kmworks.kmreader.core.network

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Exercises OkHttp's actual redirect path: custom secrets must never follow a cross-host redirect. */
class CustomHeadersInterceptorTest {
    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer

    private val headers = listOf(
        CustomHttpHeader(name = "CF-Access-Client-Id", value = "client-id"),
        CustomHttpHeader(name = "CF-Access-Client-Secret", value = "client-secret"),
    )

    @Before
    fun setUp() {
        serverA = MockWebServer()
        serverB = MockWebServer()
        serverA.start()
        serverB.start()
    }

    @After
    fun tearDown() {
        serverA.close()
        serverB.close()
    }

    @Test
    fun `same-host request carries custom headers and preserves unrelated fields`() {
        serverA.enqueue(MockResponse(body = "ok"))

        client().newCall(
            Request.Builder()
                .url(serverA.url("/resource"))
                .header("X-Unrelated", "kept")
                .build(),
        ).execute().use { assertEquals(200, it.code) }

        val request = serverA.takeRequest()
        assertEquals("client-id", request.headers["CF-Access-Client-Id"])
        assertEquals("client-secret", request.headers["CF-Access-Client-Secret"])
        assertEquals("kept", request.headers["X-Unrelated"])
    }

    @Test
    fun `direct request to another host has no custom headers`() {
        serverB.enqueue(MockResponse(body = "ok"))

        client().newCall(
            Request.Builder().url(externalServerBUrl("/external")).header("X-Unrelated", "kept").build(),
        ).execute().use { assertEquals(200, it.code) }

        val request = serverB.takeRequest()
        assertNull(request.headers["CF-Access-Client-Id"])
        assertNull(request.headers["CF-Access-Client-Secret"])
        assertEquals("kept", request.headers["X-Unrelated"])
    }

    @Test
    fun `same-host redirect keeps custom headers on both requests`() {
        serverA.enqueue(
            MockResponse(
                code = 302,
                headers = Headers.headersOf("Location", serverA.url("/next").toString()),
            ),
        )
        serverA.enqueue(MockResponse(body = "ok"))

        client().newCall(Request.Builder().url(serverA.url("/start")).build()).execute().use {
            assertEquals(200, it.code)
        }

        repeat(2) {
            val request = serverA.takeRequest()
            assertEquals("client-id", request.headers["CF-Access-Client-Id"])
            assertEquals("client-secret", request.headers["CF-Access-Client-Secret"])
        }
    }

    @Test
    fun `cross-host redirect strips custom headers but keeps unrelated fields`() {
        serverA.enqueue(
            MockResponse(
                code = 302,
                headers = Headers.headersOf("Location", externalServerBUrl("/final").toString()),
            ),
        )
        serverB.enqueue(MockResponse(body = "ok"))

        client().newCall(
            Request.Builder().url(serverA.url("/start")).header("X-Unrelated", "kept").build(),
        ).execute().use { assertEquals(200, it.code) }

        assertEquals("client-id", serverA.takeRequest().headers["CF-Access-Client-Id"])
        val redirected = serverB.takeRequest()
        assertNull(redirected.headers["CF-Access-Client-Id"])
        assertNull(redirected.headers["CF-Access-Client-Secret"])
        assertEquals("kept", redirected.headers["X-Unrelated"])
    }

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .addNetworkInterceptor(CustomHeadersInterceptor(serverA.url("/").toString(), headers))
        .build()

    /** A second MockWebServer is still the same hostname; use the other loopback name for a real host change. */
    private fun externalServerBUrl(path: String) = serverB.url(path).newBuilder()
        .host(if (serverA.url("/").host == "localhost") "127.0.0.1" else "localhost")
        .build()
}
