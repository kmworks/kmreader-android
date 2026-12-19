package com.kmworks.kmreader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryOptionsRestoreTrackerTest {
    @Test
    fun `cold restore becomes ready only after completion`() {
        val tracker = LibraryOptionsRestoreTracker()
        val token = tracker.begin("server-a")
        assertNull(tracker.readyInstance)

        assertTrue(tracker.complete(token))
        assertEquals("server-a", tracker.readyInstance)
    }

    @Test
    fun `instance switch rejects the previous instance's late restore`() {
        val tracker = LibraryOptionsRestoreTracker()
        val old = tracker.begin("server-a")
        assertTrue(tracker.complete(old))

        val current = tracker.begin("server-b")
        assertNull(tracker.readyInstance)
        assertFalse(tracker.complete(old))
        assertNull(tracker.readyInstance)

        assertTrue(tracker.complete(current))
        assertEquals("server-b", tracker.readyInstance)
    }

    @Test
    fun `a newer restore of the same instance also owns the result`() {
        val tracker = LibraryOptionsRestoreTracker()
        val old = tracker.begin("server-a")
        val current = tracker.begin("server-a")

        assertFalse(tracker.complete(old))
        assertNull(tracker.readyInstance)
        assertTrue(tracker.complete(current))
        assertEquals("server-a", tracker.readyInstance)
    }
}
