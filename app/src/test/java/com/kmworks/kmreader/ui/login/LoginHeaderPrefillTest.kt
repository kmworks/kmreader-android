package com.kmworks.kmreader.ui.login

import com.kmworks.kmreader.core.network.CustomHttpHeader
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerInstance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginHeaderPrefillTest {
    private val firstHeaders = listOf(CustomHttpHeader(id = "first", name = "CF-Access-Client-Id", value = "first-id"))
    private val secondHeaders = listOf(CustomHttpHeader(id = "second", name = "CF-Access-Client-Id", value = "second-id"))
    private val instances = listOf(
        ServerInstance(
            baseUrl = PUBLIC_URL,
            endpoints = listOf(ServerEndpoint(url = PUBLIC_URL, customHeaders = firstHeaders)),
            username = "first",
        ),
        ServerInstance(
            baseUrl = PUBLIC_URL,
            endpoints = listOf(ServerEndpoint(url = PUBLIC_URL, customHeaders = secondHeaders)),
            username = "second",
        ),
    )

    @Test
    fun `saved address prefills headers regardless of trailing slash`() {
        assertEquals(
            firstHeaders,
            savedCustomHeadersForLogin(instances, "$PUBLIC_URL/", username = "unknown"),
        )
    }

    @Test
    fun `matching account wins when several instances share an address`() {
        assertEquals(
            secondHeaders,
            savedCustomHeadersForLogin(instances, PUBLIC_URL, username = "second"),
        )
    }

    @Test
    fun `unknown or header-free addresses do not inject fields`() {
        assertTrue(savedCustomHeadersForLogin(instances, "https://other.example.com", "first").isEmpty())
        val headerFree = ServerInstance(
            baseUrl = PUBLIC_URL,
            endpoints = listOf(ServerEndpoint(url = PUBLIC_URL)),
            username = "first",
        )
        assertTrue(savedCustomHeadersForLogin(listOf(headerFree), PUBLIC_URL, "first").isEmpty())
    }

    private companion object {
        const val PUBLIC_URL = "https://public.example.com"
    }
}
