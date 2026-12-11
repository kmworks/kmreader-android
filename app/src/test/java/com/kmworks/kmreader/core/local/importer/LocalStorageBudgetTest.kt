package com.kmworks.kmreader.core.local.importer

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalStorageBudgetTest {

    @Test
    fun `a known source needs its size plus headroom`() {
        val size = 200L * 1024 * 1024

        assertEquals(size + 20L * 1024 * 1024, LocalStorageBudget.requiredBytes(size))
        assertTrue(LocalStorageBudget.hasRoom(size, size + 20L * 1024 * 1024))
        assertFalse(LocalStorageBudget.hasRoom(size, size))
    }

    @Test
    fun `a small source still needs the minimum headroom`() {
        assertEquals(1024 + 16L * 1024 * 1024, LocalStorageBudget.requiredBytes(1024))
    }

    @Test
    fun `an unknown size needs a floor, not zero`() {
        assertTrue(LocalStorageBudget.requiredBytes(null) > 0)
        assertTrue(LocalStorageBudget.requiredBytes(-1) > 0)
        assertFalse(LocalStorageBudget.hasRoom(null, 1024))
    }

    @Test
    fun `a full disk is not a transient error`() {
        assertTrue(LocalStorageBudget.isOutOfSpace(IOException("write failed: ENOSPC")))
        assertTrue(LocalStorageBudget.isOutOfSpace(IOException("copy", IOException("No space left on device"))))
        assertFalse(LocalStorageBudget.isOutOfSpace(IOException("Cannot open content://x")))
    }
}
