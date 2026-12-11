package com.kmworks.kmreader.ui.lists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Long-press drag ordering of a list's members, in member-management mode.
 *
 * The member area is a plain column inside a vertical scroller, not a lazy list, so a drag only needs
 * row indexes: crossing one row height swaps the dragged row with its neighbour. While a drag is
 * running [order] is the source of truth (a reload must not fight the gesture); on release the new
 * order is committed exactly once, and only if it actually changed.
 */
internal class MemberReorderState(
    private val onCommit: (List<Int>) -> Unit,
) {
    /** Member stable ids in display order, or null while nothing is being dragged. */
    var order by mutableStateOf<List<Int>?>(null)
        private set

    var dragging by mutableStateOf(false)
        private set

    private var initial: List<Int> = emptyList()
    private var current: List<Int> = emptyList()
    private var dragIndex = 0
    private var accumulatedPx by mutableFloatStateOf(0f)

    /** Start a drag of the row at [index] over [ids] (the visible members, in their current order). */
    fun begin(index: Int, ids: List<Int>) {
        initial = ids
        current = ids
        order = ids
        dragIndex = index
        accumulatedPx = 0f
        dragging = true
    }

    /**
     * Move the dragged row by the gesture's vertical delta, one row height at a time. The row index
     * lives here, not in the gesture callback: after a swap the composable that started the drag is
     * still the one receiving events, so a captured index would be stale.
     */
    fun drag(amountY: Float, rowHeightPx: Float) {
        if (!dragging || rowHeightPx <= 0f) return
        accumulatedPx += amountY
        val reordered = current.toMutableList()
        var from = dragIndex
        while (accumulatedPx >= rowHeightPx && from < reordered.lastIndex) {
            val row = reordered.removeAt(from)
            reordered.add(from + 1, row)
            accumulatedPx -= rowHeightPx
            from++
        }
        while (accumulatedPx <= -rowHeightPx && from > 0) {
            val row = reordered.removeAt(from)
            reordered.add(from - 1, row)
            accumulatedPx += rowHeightPx
            from--
        }
        dragIndex = from
        current = reordered
        order = reordered
    }

    /** Release: commit the order if it moved, and hand the display back to the real rows. */
    fun end() {
        if (dragging && current != initial) onCommit(current)
        dragging = false
        order = null
        accumulatedPx = 0f
    }
}
