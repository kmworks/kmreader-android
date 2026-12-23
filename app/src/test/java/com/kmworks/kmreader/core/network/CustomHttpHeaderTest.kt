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
            CustomHttpHeader(id = "pasted", name = " CF-Access-Client-Secret ", value = "\r\nclient-secret\n"),
            CustomHttpHeader(id = "last", name = " X-Custom ", value = " kept "),
        )

        val normalized = CustomHttpHeader.normalized(headers)

        assertEquals(listOf("first", "pasted", "last"), normalized.map { it.id })
        assertEquals("CF-Access-Client-Id", normalized[0].name)
        assertEquals("client-id", normalized[0].value)
        assertEquals("CF-Access-Client-Secret", normalized[1].name)
        assertEquals("client-secret", normalized[1].value)
        assertEquals("kept", normalized[2].value)
        assertFalse(normalized.toString().contains("client-id"))
        assertFalse(normalized.toString().contains("client-secret"))
    }

    @Test
    fun `leading and trailing whitespace and newlines are trimmed before validation`() {
        val pastedSecret = CustomHttpHeader(name = "CF-Access-Client-Secret", value = "secret-token\n")
        assertTrue(pastedSecret.hasValidValue)
        assertTrue(pastedSecret.isUsable)
        assertEquals("secret-token", pastedSecret.trimmedValue)

        listOf("\tsecret-token\r\n", "  secret-token  ", "\u0085secret-token\u0085", "\u00A0secret-token\u00A0").forEach {
            assertTrue(it, CustomHttpHeader(name = "X-Test", value = it).hasValidValue)
        }
    }

    @Test
    fun `control characters inside the value are still rejected`() {
        val controls = listOf('\t', '\n', '\r', '\u0000', '\u0007', '\u0085')
        controls.forEach { control ->
            assertTrue(
                "control $control",
                CustomHttpHeader(name = "X-Test", value = "before${control}after").let {
                    !it.hasValidValue && it.hasUnusableInput
                },
            )
        }
        assertFalse(CustomHttpHeader(name = "X-Test", value = "secret\n").hasUnusableInput)
        assertFalse(CustomHttpHeader(name = "", value = "").hasUnusableInput)
        assertFalse(CustomHttpHeader(name = "", value = " \n ").hasUnusableInput)
        assertTrue(CustomHttpHeader(name = "X-Test", value = " \n ").let { it.hasUnusableInput })
        assertTrue(CustomHttpHeader(name = "X-Test", value = "").hasUnusableInput)
        assertTrue(CustomHttpHeader(name = "X-Komga-Email", value = "user@example.com").hasUnusableInput)
        assertTrue(CustomHttpHeader.hasUnusableInput(listOf(CustomHttpHeader(name = "Bad Header", value = "v"))))
        assertFalse(
            CustomHttpHeader.hasUnusableInput(
                listOf(
                    CustomHttpHeader(name = "CF-Access-Client-Id", value = "id\n"),
                    CustomHttpHeader(name = "", value = ""),
                ),
            ),
        )
    }

    @Test
    fun `reserved names are rejected`() {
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
