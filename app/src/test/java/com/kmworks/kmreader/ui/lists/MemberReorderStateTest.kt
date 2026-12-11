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
        val state = MemberReorderState(onCommit = { _, current -> committed = current })

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 80f, rowHeightPx = 60f)
        assertEquals(listOf(2, 1, 3), state.order)

        state.end()

        assertEquals(listOf(2, 1, 3), committed)
        // The release settles instead of snapping: the dragged order stays on screen meanwhile.
        assertTrue(state.settling)
        assertEquals(listOf(2, 1, 3), state.order)

        state.finishSettle()

        assertNull(state.order)
    }

    @Test
    fun `a multi-row drag keeps following the dragged row`() {
        var committed: List<Int>? = null
        val state = MemberReorderState(onCommit = { _, current -> committed = current })

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 130f, rowHeightPx = 60f)
        assertEquals(listOf(2, 3, 1), state.order)

        state.end()

        assertEquals(listOf(2, 3, 1), committed)
    }

    @Test
    fun `a drag that returns to the start commits nothing`() {
        var commits = 0
        val state = MemberReorderState(onCommit = { _, _ -> commits++ })

        state.begin(index = 1, ids = listOf(1, 2, 3))
        state.drag(amountY = 80f, rowHeightPx = 60f)
        state.drag(amountY = -80f, rowHeightPx = 60f)
        state.end()

        assertEquals(0, commits)
        assertTrue(!state.dragging)
    }

    @Test
    fun `the dragged row follows the whole travel and resets on release`() {
        val state = MemberReorderState(onCommit = { _, _ -> })

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 30f, rowHeightPx = 60f)
        assertEquals(30f, state.dragOffsetY)
        state.drag(amountY = 30f, rowHeightPx = 60f)

        assertEquals(60f, state.dragOffsetY)
        assertEquals(1, state.draggingId)
        assertEquals(listOf(2, 1, 3), state.order)

        state.end()
        state.finishSettle()

        assertEquals(0f, state.dragOffsetY)
        assertNull(state.draggingId)
    }

    @Test
    fun `a swap does not push the row away from the finger`() {
        val state = MemberReorderState(onCommit = { _, _ -> })

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 80f, rowHeightPx = 60f)

        // The gesture travelled 80px and the row moved one 60px slot: only 20px of translation is
        // left, which is exactly where the finger is.
        assertEquals(20f, state.displayOffsetY)
    }

    @Test
    fun `settling keeps the same visual position it was released at`() {
        val state = MemberReorderState(onCommit = { _, _ -> })
        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.drag(amountY = 80f, rowHeightPx = 60f)
        val releasedAt = state.displayOffsetY

        state.end()
        state.settle(releasedAt)

        assertEquals(releasedAt, state.displayOffsetY)
    }

    @Test
    fun `holding the finger near an edge asks for auto scroll`() {
        val state = MemberReorderState(onCommit = { _, _ -> })
        state.updateViewport(top = 100f, bottom = 900f)
        state.edgeThresholdPx = 100f

        state.begin(index = 0, ids = listOf(1, 2, 3))
        state.updateEdge(fingerWindowY = 120f)
        assertEquals(-1, state.edgeDirection)
        state.updateEdge(fingerWindowY = 880f)
        assertEquals(1, state.edgeDirection)
        state.updateEdge(fingerWindowY = 500f)
        assertEquals(0, state.edgeDirection)

        state.end()

        assertEquals(0, state.edgeDirection)
    }

    @Test
    fun `auto scroll advances the order and is committed on release`() {
        val scrolls = mutableListOf<Float>()
        var committed: List<Int>? = null
        val state = MemberReorderState(
            onCommit = { _, current -> committed = current },
            onAutoScroll = { delta -> scrolls += delta; delta },
        )

        state.begin(index = 0, ids = listOf(1, 2, 3), rowHeightPx = 60f)
        repeat(5) { state.autoScroll(24f) } // 120px of scrolling = two slots

        assertEquals(listOf(2, 3, 1), state.order)
        // The row still sits under the finger: two slot moves are compensated for.
        assertEquals(0f, state.displayOffsetY)
        state.end()

        assertEquals(listOf(2, 3, 1), committed)
        assertEquals(5, scrolls.size)
    }

    @Test
    fun `auto scroll clamped by the scroller does not move the order`() {
        var committed: List<Int>? = null
        val state = MemberReorderState(
            onCommit = { _, current -> committed = current },
            onAutoScroll = { 0f },
        )

        state.begin(index = 0, ids = listOf(1, 2, 3), rowHeightPx = 60f)
        repeat(5) { state.autoScroll(24f) }
        state.end()

        assertEquals(listOf(1, 2, 3), state.order ?: listOf(1, 2, 3))
        assertNull(committed)
    }

    @Test
    fun `auto scroll and finger drag share one slot accumulator`() {
        var committed: List<Int>? = null
        val state = MemberReorderState(
            onCommit = { _, current -> committed = current },
            onAutoScroll = { it },
        )

        state.begin(index = 0, ids = listOf(1, 2, 3), rowHeightPx = 60f)
        state.autoScroll(40f) // 40px of the first slot
        state.drag(30f, 60f)  // the finger crosses it
        assertEquals(listOf(2, 1, 3), state.order)
        state.end()

        assertEquals(listOf(2, 1, 3), committed)
    }

    @Test
    fun `a row cannot be dragged past either end`() {
        var committed: List<Int>? = null
        val state = MemberReorderState(onCommit = { _, current -> committed = current })

        state.begin(index = 0, ids = listOf(1, 2))
        state.drag(amountY = -300f, rowHeightPx = 60f)
        state.end()

        assertEquals(listOf(1, 2), state.order ?: committed ?: listOf(1, 2))
        assertNull(committed)
    }
}
