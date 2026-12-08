package com.kmworks.kmreader.core.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAdminCapabilitiesTest {

    private val onlineAdmin = ServerAdminCapabilities(
        instanceKey = "komga.example.com#alice",
        isAdmin = true,
        isOnline = true,
    )

    @Test
    fun `online admin can manage and administer the server`() {
        assertTrue(onlineAdmin.canManageServer)
        assertTrue(onlineAdmin.canAdministerOnline)
    }

    @Test
    fun `offline admin keeps server surfaces but not network actions`() {
        val capabilities = onlineAdmin.copy(isOnline = false)

        assertTrue(capabilities.canManageServer)
        assertFalse(capabilities.canAdministerOnline)
    }

    @Test
    fun `non admin and empty instance have no management capabilities`() {
        assertFalse(onlineAdmin.copy(isAdmin = false).canManageServer)
        assertFalse(onlineAdmin.copy(isAdmin = false).canAdministerOnline)
        assertFalse(onlineAdmin.copy(instanceKey = "").canManageServer)
        assertFalse(onlineAdmin.copy(instanceKey = "").canAdministerOnline)
    }
}
