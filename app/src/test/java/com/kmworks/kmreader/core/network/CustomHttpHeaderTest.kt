package com.kmworks.kmreader.core.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomHttpHeaderTest {

    @Test
    fun `normalized trims values and drops reserved malformed blank and duplicate fields`() {
        val headers = listOf(
            CustomHttpHeader(id = "first", name = " CF-Access-Client-Id ", value = " client-id "),
            CustomHttpHeader(id = "duplicate", name = "cf-access-client-id", value = "ignored"),
            CustomHttpHeader(id = "reserved", name = "AUTHORIZATION", value = "ignored"),
            CustomHttpHeader(id = "malformed", name = "Bad Header", value = "ignored"),
            CustomHttpHeader(id = "blank", name = "X-Blank", value = "  "),
            CustomHttpHeader(id = "newline", name = "X-Newline", value = "bad\nvalue"),
            CustomHttpHeader(id = "last", name = " X-Custom ", value = " kept "),
        )

        val normalized = CustomHttpHeader.normalized(headers)

        assertEquals(listOf("first", "last"), normalized.map { it.id })
        assertEquals("CF-Access-Client-Id", normalized[0].name)
        assertEquals("client-id", normalized[0].value)
        assertEquals("kept", normalized[1].value)
        assertFalse(normalized.toString().contains("client-id"))
    }

    @Test
    fun `control characters and Komga claim fields are rejected`() {
        val controls = listOf('\t', '\n', '\r', '\u0000', '\u0007', '\u0085')
        controls.forEach { control ->
            assertFalse(CustomHttpHeader(name = "X-Test", value = "before${control}after").hasValidValue)
        }
        assertTrue(CustomHttpHeader(name = "X-Komga-Email", value = "user@example.com").isReserved)
        assertTrue(CustomHttpHeader(name = "X-Komga-Password", value = "secret").isReserved)
    }

    @Test
    fun `legacy endpoint JSON without headers decodes as empty`() {
        val endpoint = Json.decodeFromString<ServerEndpoint>(
            """{"id":"endpoint","name":"Public","url":"https://komga.example.com"}""",
        )

        assertTrue(endpoint.customHeaders.isEmpty())
    }

    @Test
    fun `active config carries only the selected address headers`() {
        val public = header(id = "public-header")
        val tailscale = header(id = "tailscale-header", name = "X-Tailscale")
        val instance = ServerInstance(
            baseUrl = "https://public.example.com",
            endpoints = listOf(
                ServerEndpoint(url = "https://public.example.com", customHeaders = listOf(public)),
                ServerEndpoint(url = "https://tailscale.example.com", customHeaders = listOf(tailscale)),
                ServerEndpoint(url = "http://192.168.1.10:25600"),
            ),
            username = "reader",
            password = "secret",
        )

        assertEquals(listOf(public), instance.toConfig().customHeaders)
        assertEquals(
            listOf(tailscale),
            instance.copy(baseUrl = "https://tailscale.example.com").toConfig().customHeaders,
        )
        assertTrue(instance.copy(baseUrl = "http://192.168.1.10:25600").toConfig().customHeaders.isEmpty())
    }

    @Test
    fun `login refreshes an existing address without losing its identity or label`() {
        val original = ServerEndpoint(
            id = "public-id",
            name = "Public",
            url = "https://public.example.com",
            customHeaders = listOf(header(id = "old", value = "old-secret")),
        )
        val replacement = header(id = "new", value = "new-secret")
        val refreshed = ServerInstance.fromConfig(
            ServerConfig(
                baseUrl = original.url,
                username = "reader",
                password = "secret",
                customHeaders = listOf(replacement),
            ),
            endpoints = listOf(original, ServerEndpoint(name = "LAN", url = "http://192.168.1.10:25600")),
        )

        val updated = refreshed.endpoints.single { it.normalizedUrl == original.normalizedUrl }
        assertEquals("public-id", updated.id)
        assertEquals("Public", updated.name)
        assertEquals(listOf(replacement), updated.customHeaders)
        assertEquals("LAN", refreshed.endpoints.single { it.displayName == "LAN" }.name)
    }

    private fun header(
        id: String,
        name: String = "CF-Access-Client-Id",
        value: String = "secret",
    ) = CustomHttpHeader(id = id, name = name, value = value)
}
