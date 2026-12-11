package com.kmworks.kmreader.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** List-entry menu rights follow the server's write rules, not the account's read access. */
class CardMenuCapabilitiesTest {

    private val admin = CardMenuCapabilities(isAdmin = true, userId = "admin")
    private val user = CardMenuCapabilities(userId = "u1")
    private val local = CardMenuCapabilities(isLocal = true)

    @Test
    fun `collections and read lists need the manager role`() {
        assertTrue(admin.canManageListEntry(ListEntryMenuKind.Collection))
        assertTrue(admin.canManageListEntry(ListEntryMenuKind.ReadList))
        assertFalse(user.canManageListEntry(ListEntryMenuKind.Collection))
        assertFalse(user.canManageListEntry(ListEntryMenuKind.ReadList))
    }

    @Test
    fun `a smart list is manageable by its owner or an admin`() {
        assertTrue(user.canManageListEntry(ListEntryMenuKind.SmartList, ownerId = "u1"))
        assertTrue(admin.canManageListEntry(ListEntryMenuKind.SmartList, ownerId = "u1"))
    }

    @Test
    fun `sharing a smart list only grants read access`() {
        assertFalse(user.canManageListEntry(ListEntryMenuKind.SmartList, ownerId = "u2"))
        assertFalse(user.canManageListEntry(ListEntryMenuKind.SmartList, ownerId = null))
        assertFalse(CardMenuCapabilities().canManageListEntry(ListEntryMenuKind.SmartList, ownerId = "u1"))
    }

    @Test
    fun `on my device the catalog belongs to the user, no server role needed`() {
        assertTrue(local.canManageListEntry(ListEntryMenuKind.Collection))
        assertTrue(local.canManageListEntry(ListEntryMenuKind.ReadList))
        assertTrue(local.canManageListEntry(ListEntryMenuKind.SmartList, ownerId = "someone-else"))
    }
}
