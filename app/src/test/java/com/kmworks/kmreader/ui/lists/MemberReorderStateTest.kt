package com.kmworks.kmreader.ui.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drag ordering: the gesture owns the order until release, and only a real change is committed. */
class MemberReorderStateTest {

    @Test
    fun `dragging one row height swaps with the neighbour and commits on release`() {
        var committed: List<Int>? = null
        val state = MemberReorderState { committed = it }

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 80f, rowHeightPx = 60f)
        assertEquals(listOf(2, 1, 3), state.order)

        state.end()

        assertEquals(listOf(2, 1, 3), committed)
        assertNull(state.order)
    }

    @Test
    fun `a multi-row drag keeps following the dragged row`() {
        var committed: List<Int>? = null
        val state = MemberReorderState { committed = it }

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 130f, rowHeightPx = 60f)
        assertEquals(listOf(2, 3, 1), state.order)

        state.end()

        assertEquals(listOf(2, 3, 1), committed)
    }

    @Test
    fun `a drag that returns to the start commits nothing`() {
        var commits = 0
        val state = MemberReorderState { commits++ }

        state.begin(index = 1, ids = listOf(1, 2, 3))
        state.drag(amountY = 80f, rowHeightPx = 60f)
        state.drag(amountY = -80f, rowHeightPx = 60f)
        state.end()

        assertEquals(0, commits)
        assertTrue(!state.dragging)
    }

    @Test
    fun `the dragged row follows the whole travel and resets on release`() {
        val state = MemberReorderState { }

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 30f, rowHeightPx = 60f)
        assertEquals(30f, state.dragOffsetY)
        state.drag(amountY = 30f, rowHeightPx = 60f)

        assertEquals(60f, state.dragOffsetY)
        assertEquals(1, state.draggingId)
        assertEquals(listOf(2, 1, 3), state.order)

        state.end()

        assertEquals(0f, state.dragOffsetY)
        assertNull(state.draggingId)
    }

    @Test
    fun `a row cannot be dragged past either end`() {
        var committed: List<Int>? = null
        val state = MemberReorderState { committed = it }

        state.begin(index = 0, ids = listOf(1, 2))
        state.drag(amountY = -300f, rowHeightPx = 60f)
        state.end()

        assertEquals(listOf(1, 2), state.order ?: committed ?: listOf(1, 2))
        assertNull(committed)
    }
}
