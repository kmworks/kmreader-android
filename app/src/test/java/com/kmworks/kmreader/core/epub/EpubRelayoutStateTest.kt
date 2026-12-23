package com.kmworks.kmreader.core.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubRelayoutStateTest {
    @Test
    fun `relayout blocks navigation until its generation finishes`() {
        val idle = EpubRelayoutState()
        assertTrue(idle.navigationAllowed)

        val resizing = idle.begin(1)
        assertTrue(resizing.active)
        assertFalse(resizing.navigationAllowed)
        assertEquals(1, resizing.generation)

        val restored = resizing.finish(1)
        assertFalse(restored.active)
        assertTrue(restored.navigationAllowed)
    }

    @Test
    fun `continuous rotation only lets newest generation unlock navigation`() {
        val first = EpubRelayoutState().begin(1)
        val second = first.begin(2)

        assertEquals(2, second.generation)
        assertFalse(second.navigationAllowed)

        val staleCompletion = second.finish(1)
        assertEquals(second, staleCompletion)
        assertFalse(staleCompletion.navigationAllowed)

        val currentCompletion = staleCompletion.finish(2)
        assertTrue(currentCompletion.navigationAllowed)
    }

    @Test
    fun `stale or duplicate lifecycle events do not corrupt state`() {
        val resizing = EpubRelayoutState().begin(4)

        assertEquals(resizing, resizing.begin(4))
        assertEquals(resizing, resizing.begin(3))

        val restored = resizing.finish(4)
        assertEquals(restored, restored.finish(4))
        assertEquals(restored, restored.begin(2))
    }
}
