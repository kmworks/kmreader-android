package com.kmworks.kmreader.core.network

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Real OkHttp redirect coverage for origin-scoped custom headers and Komga credentials. */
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
    fun `same-origin request preserves scoped and unrelated fields`() {
        serverA.enqueue(MockResponse(body = "ok"))

        client().newCall(testRequest(serverA.url("/resource"))).execute().use {
            assertEquals(200, it.code)
        }

        val request = serverA.takeRequest()
        assertEquals("client-id", request.headers["CF-Access-Client-Id"])
        assertEquals("client-secret", request.headers["CF-Access-Client-Secret"])
        assertEquals("session", request.headers["X-Auth-Token"])
        assertEquals("api-key", request.headers["X-API-Key"])
        assertEquals("kept", request.headers["X-Unrelated"])
    }

    @Test
    fun `direct request to another origin keeps only safe fields`() {
        serverB.enqueue(MockResponse(body = "ok"))

        client().newCall(testRequest(externalServerBUrl("/external"))).execute().use {
            assertEquals(200, it.code)
        }

        val request = serverB.takeRequest()
        assertSensitiveHeadersAbsent(request)
        assertSafeHeadersRetained(request)
    }

    @Test
    fun `same-origin redirect keeps custom and auth headers on both requests`() {
        serverA.enqueue(
            MockResponse(
                code = 302,
                headers = Headers.headersOf("Location", serverA.url("/next").toString()),
            ),
        )
        serverA.enqueue(MockResponse(body = "ok"))

        client().newCall(testRequest(serverA.url("/start"))).execute().use {
            assertEquals(200, it.code)
        }

        repeat(2) {
            val request = serverA.takeRequest()
            assertEquals("client-id", request.headers["CF-Access-Client-Id"])
            assertEquals("client-secret", request.headers["CF-Access-Client-Secret"])
            assertEquals("session", request.headers["X-Auth-Token"])
            assertEquals("api-key", request.headers["X-API-Key"])
            assertEquals("kept", request.headers["X-Unrelated"])
        }
    }

    @Test
    fun `cross-host redirect strips all sensitive and non-allowlisted fields`() {
        enqueueRedirectTo(serverBUrl = externalServerBUrl("/final"))

        client().newCall(testRequest(serverA.url("/start"))).execute().use {
            assertEquals(200, it.code)
        }

        assertEquals("client-id", serverA.takeRequest().headers["CF-Access-Client-Id"])
        val redirected = serverB.takeRequest()
        assertSensitiveHeadersAbsent(redirected)
        assertSafeHeadersRetained(redirected)
    }

    @Test
    fun `same-host port change strips scoped headers`() {
        // Both MockWebServers use localhost: only the port differs, which is still another origin.
        enqueueRedirectTo(serverBUrl = serverB.url("/final"))

        client().newCall(testRequest(serverA.url("/start"))).execute().use {
            assertEquals(200, it.code)
        }

        assertEquals("client-id", serverA.takeRequest().headers["CF-Access-Client-Id"])
        val redirected = serverB.takeRequest()
        assertSensitiveHeadersAbsent(redirected)
        assertSafeHeadersRetained(redirected)
    }

    @Test
    fun `empty custom headers still strip Komga credentials on another origin`() {
        serverB.enqueue(MockResponse(body = "ok"))

        client(scopedHeaders = emptyList()).newCall(testRequest(externalServerBUrl("/external")))
            .execute().use { assertEquals(200, it.code) }

        val request = serverB.takeRequest()
        assertSensitiveHeadersAbsent(request)
        assertSafeHeadersRetained(request)
    }

    private fun enqueueRedirectTo(serverBUrl: HttpUrl) {
        serverA.enqueue(
            MockResponse(
                code = 302,
                headers = Headers.headersOf("Location", serverBUrl.toString()),
            ),
        )
        serverB.enqueue(MockResponse(body = "ok"))
    }

    private fun testRequest(url: HttpUrl): Request = Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("Range", "bytes=0-100")
        .header("Last-Event-ID", "event-1")
        .header("X-Unrelated", "kept")
        .header("X-Auth-Token", "session")
        .header("X-API-Key", "api-key")
        .header("Authorization", "Basic credentials")
        .header("Cookie", "komga=secret")
        .build()

    private fun assertSensitiveHeadersAbsent(request: RecordedRequest) {
        assertNull(request.headers["CF-Access-Client-Id"])
        assertNull(request.headers["CF-Access-Client-Secret"])
        assertNull(request.headers["X-Auth-Token"])
        assertNull(request.headers["X-API-Key"])
        assertNull(request.headers["Authorization"])
        assertNull(request.headers["Cookie"])
        assertNull(request.headers["X-Unrelated"])
    }

    private fun assertSafeHeadersRetained(request: RecordedRequest) {
        assertEquals("application/json", request.headers["Accept"])
        assertEquals("bytes=0-100", request.headers["Range"])
        assertEquals("event-1", request.headers["Last-Event-ID"])
    }

    private fun client(scopedHeaders: List<CustomHttpHeader> = headers): OkHttpClient =
        OkHttpClient.Builder()
            .addNetworkInterceptor(CustomHeadersInterceptor(serverA.url("/").toString(), scopedHeaders))
            .build()

    /** Use the other loopback name for a real host change rather than only a port change. */
    private fun externalServerBUrl(path: String) = serverB.url(path).newBuilder()
        .host(if (serverA.url("/").host == "localhost") "127.0.0.1" else "localhost")
        .build()
}
