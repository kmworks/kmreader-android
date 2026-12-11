package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Visual treatment of the row under the finger: it travels with the drag, floats above its
 * neighbours and lifts off the list, instead of disappearing and reappearing one slot away.
 * Pass `dragging = false` for every other row — they keep their ordinary look.
 */
@Composable
internal fun Modifier.memberDragged(dragging: Boolean, offsetY: Float): Modifier = this
    .zIndex(if (dragging) 1f else 0f)
    .graphicsLayer {
        translationY = if (dragging) offsetY else 0f
        val scale = if (dragging) 1.03f else 1f
        scaleX = scale
        scaleY = scale
        shadowElevation = if (dragging) 18f else 0f
        shape = RoundedCornerShape(12.dp)
        clip = false
    }
    .background(
        if (dragging) MaterialTheme.colorScheme.surface else Color.Transparent,
        RoundedCornerShape(12.dp),
    )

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

    /** Stable id of the row under the finger; it is drawn floating above the others. */
    var draggingId by mutableStateOf<Int?>(null)
        private set

    /** Distance the dragged row has travelled since the gesture started, for its translation. */
    var dragOffsetY by mutableFloatStateOf(0f)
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
        draggingId = ids.getOrNull(index)
        accumulatedPx = 0f
        dragOffsetY = 0f
        dragging = true
    }

    /**
     * Move the dragged row by the gesture's vertical delta, one row height at a time. The row index
     * lives here, not in the gesture callback: after a swap the composable that started the drag is
     * still the one receiving events, so a captured index would be stale.
     *
     * [dragOffsetY] keeps the whole travel so the row can follow the finger instead of jumping a slot
     * at a time; the swap threshold only decides when the neighbours change places.
     */
    fun drag(amountY: Float, rowHeightPx: Float) {
        if (!dragging || rowHeightPx <= 0f) return
        dragOffsetY += amountY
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
        draggingId = null
        dragOffsetY = 0f
        order = null
        accumulatedPx = 0f
    }
}
