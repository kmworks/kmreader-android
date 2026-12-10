package com.kmworks.kmreader.core.local.session

import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.resolveActiveSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveSessionTest {

    private val komga = ServerConfig(
        baseUrl = "https://komga.example.com",
        apiKey = "secret",
    )

    @Test
    fun `missing kind keeps pre-local installs signed in`() {
        assertEquals(ActiveSession.Komga(komga), resolveActiveSession(null, null, komga))
    }

    @Test
    fun `local resolves to the fixed instance and its own namespace`() {
        val session = resolveActiveSession("local", LocalInstance.ID, komga)

        assertTrue(session is ActiveSession.Local)
        assertEquals(LocalInstance.ID, (session as ActiveSession.Local).instanceId)
        assertEquals(LocalInstance.cacheNamespace(), session.cacheNamespace)
    }

    @Test
    fun `komga kind with an incomplete config is signed out`() {
        assertEquals(
            ActiveSession.SignedOut,
            resolveActiveSession("komga", null, ServerConfig(baseUrl = "https://komga.example.com")),
        )
    }

    @Test
    fun `unknown kind fails closed instead of guessing a session`() {
        assertEquals(ActiveSession.SignedOut, resolveActiveSession("future", null, komga))
    }

    @Test
    fun `local capabilities expose ownership but no server transport`() {
        val capabilities = InstanceCapabilities.of(ActiveSession.Local())

        assertTrue(capabilities.isLocal)
        assertTrue(capabilities.canManageLocalLibrary)
        assertFalse(capabilities.canSync)
        assertFalse(capabilities.canDownloadOffline)
        assertFalse(capabilities.supports(ServerFeature.Sse))
        assertFalse(capabilities.supports(ServerFeature.ServerLists))
        assertFalse(capabilities.supports(ServerFeature.ServerAdmin))
    }

    @Test
    fun `komga capabilities follow the saved admin role`() {
        val admin = InstanceCapabilities.of(ActiveSession.Komga(komga.copy(isAdmin = true)))
        val reader = InstanceCapabilities.of(ActiveSession.Komga(komga))

        assertFalse(admin.isLocal)
        assertTrue(admin.canSync)
        assertTrue(admin.canManageServer)
        assertTrue(admin.supports(ServerFeature.Komf))
        assertFalse(reader.canManageServer)
        assertFalse(reader.supports(ServerFeature.Komf))
    }

    @Test
    fun `signed out has no namespace and no capabilities`() {
        assertNull(ActiveSession.SignedOut.cacheNamespace)
        assertFalse(InstanceCapabilities.of(ActiveSession.SignedOut).supports(ServerFeature.Sse))
    }
}
