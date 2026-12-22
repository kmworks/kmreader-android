package com.kmworks.kmreader.ui.settings

import com.kmworks.kmreader.core.network.CustomHttpHeader
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerInstance
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerEditCustomHeadersTest {
    private val active = ServerEndpoint(id = "active", url = "https://public.example.com")
    private val backup = ServerEndpoint(id = "backup", url = "http://192.168.1.10:25600")
    private val instance = ServerInstance(
        baseUrl = active.url,
        endpoints = listOf(active, backup),
        username = "reader",
        password = "secret",
    )
    private val state = ServerEditViewModel.UiState(
        loaded = true,
        original = instance,
        endpoints = instance.allEndpoints,
        activeEndpointId = active.id,
        username = instance.username,
        password = instance.password,
    )

    @Test
    fun `active address header changes require validation and a matching snapshot unlocks save`() {
        assertFalse(state.requiresVerification)
        val changed = state.copy(
            endpoints = state.endpoints.map {
                if (it.id == active.id) it.copy(customHeaders = listOf(header())) else it
            },
        )

        assertTrue(changed.requiresVerification)
        assertFalse(changed.canSave)
        assertTrue(changed.copy(verifiedConfig = changed.currentConfig).canSave)
    }

    @Test
    fun `backup address header changes save without connection validation`() {
        val changed = state.copy(
            endpoints = state.endpoints.map {
                if (it.id == backup.id) it.copy(customHeaders = listOf(header())) else it
            },
        )

        assertFalse(changed.requiresVerification)
        assertTrue(changed.canSave)
    }

    private fun header() = CustomHttpHeader(name = "CF-Access-Client-Id", value = "client-id")
}
