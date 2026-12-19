package com.kmworks.kmreader.ui.reader

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression coverage for input arriving while the cover deck is still animating. */
class ReaderCoverDeckTest {

    @Test
    fun `new drag settles an active commit instead of being ignored`() = runTest {
        val state = CoverDeckState(initialIndex = 0, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)
        state.animateTo(1)
        assertTrue(state.animating)
        assertEquals(1, state.navigationIndex)

        assertTrue(state.beginDrag())

        assertFalse(state.animating)
        assertTrue(state.dragging)
        assertEquals(1, state.frontIndex)
        assertEquals(1, state.settledIndex)
    }

    @Test
    fun `new drag during snap back does not commit the cancelled turn`() = runTest {
        val state = CoverDeckState(initialIndex = 0, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)
        assertTrue(state.beginDrag())
        state.dragBy(translation = -40f, delta = -40f)
        state.endDrag(velocityPx = 0f)
        assertTrue(state.animating)
        assertEquals(0, state.navigationIndex)

        assertTrue(state.beginDrag())

        assertEquals(0, state.frontIndex)
        assertEquals(0, state.settledIndex)
        assertEquals(0, state.navigationIndex)
        assertTrue(state.dragging)
        assertFalse(state.animating)
    }

    @Test
    fun `rapid next commands advance from the active destination`() = runTest {
        val state = CoverDeckState(initialIndex = 0, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)
        state.animateTo(1)

        state.animateTo(state.navigationIndex + 1)

        assertEquals(1, state.frontIndex)
        assertEquals(1, state.settledIndex)
        assertEquals(2, state.navigationIndex)
        assertTrue(state.animating)
        assertTrue(state.beginDrag())
        assertEquals(2, state.frontIndex)
        assertEquals(2, state.settledIndex)
    }

    @Test
    fun `backward destination is incomplete until it becomes settled`() = runTest {
        val state = CoverDeckState(initialIndex = 2, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)

        state.animateTo(1)

        assertEquals(2, state.settledIndex)
        assertEquals(1, state.navigationIndex)
        assertFalse(state.isNavigationComplete)

        assertTrue(state.beginDrag())
        assertEquals(1, state.settledIndex)
        assertEquals(1, state.navigationIndex)
        assertFalse(state.isNavigationComplete)

        state.abortDrag()
        assertTrue(state.isNavigationComplete)
    }

    @Test
    fun `animated target does not collapse while item count is unpublished`() = runTest {
        val state = CoverDeckState(initialIndex = 0, scope = this)

        state.animateTo(3)

        assertEquals(3, state.currentIndex)
        assertEquals(3, state.settledIndex)
        assertEquals(3, state.navigationIndex)
        assertTrue(state.isNavigationComplete)
    }

    @Test
    fun `zoomed deck still refuses page drags`() = runTest {
        val state = CoverDeckState(initialIndex = 0, scope = this)
        state.itemCount = 5
        state.zoomed = true

        assertFalse(state.beginDrag())
        assertFalse(state.dragging)
    }

    @Test
    fun `shrinking item count clamps the front slot instead of indexing out of range`() = runTest {
        val state = CoverDeckState(initialIndex = 4, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)

        state.updateItemCount(3)

        assertEquals(2, state.frontIndex)
        assertEquals(2, state.settledIndex)
        assertEquals(2, state.navigationIndex)
        assertTrue(state.beginDrag())
    }

    @Test
    fun `shrinking item count cancels a transition whose target no longer exists`() = runTest {
        val state = CoverDeckState(initialIndex = 1, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)
        state.animateTo(2)
        assertTrue(state.animating)

        state.updateItemCount(2)

        assertFalse(state.animating)
        assertFalse(state.dragging)
        assertNull(state.targetIndex)
        assertEquals(1, state.frontIndex)
        assertEquals(1, state.settledIndex)
    }

    @Test
    fun `prefix insertion shifts the front and settled indices without a turn`() = runTest {
        val state = CoverDeckState(initialIndex = 4, scope = this)
        state.itemCount = 5

        state.shiftForPrefixInsertion()
        state.updateItemCount(6)

        assertEquals(5, state.frontIndex)
        assertEquals(5, state.settledIndex)
        assertEquals(5, state.navigationIndex)
        assertFalse(state.animating)
        assertFalse(state.dragging)
        assertTrue(state.isNavigationComplete)
    }

    @Test
    fun `empty item count resets the deck to a safe state`() = runTest {
        val state = CoverDeckState(initialIndex = 3, scope = this)
        state.itemCount = 5
        state.setExtent(1000f)
        state.animateTo(4)
        assertTrue(state.animating)

        state.updateItemCount(0)

        assertFalse(state.animating)
        assertNull(state.targetIndex)
        assertEquals(0, state.frontIndex)
        assertEquals(0, state.settledIndex)
        assertFalse(state.beginDrag())
    }
}
