package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kmworks.kmreader.core.logging.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Visual treatment of the row under the finger: it travels with the drag, floats above its
 * neighbours and lifts off the list, instead of disappearing and reappearing one slot away.
 * Pass `dragging = false` for every other row — they keep their ordinary look.
 */
@Composable
internal fun Modifier.memberDragged(dragging: Boolean, offsetY: Float, displacementY: Float = 0f): Modifier = this
    .zIndex(if (dragging) 1f else 0f)
    .graphicsLayer {
        // The dragged row follows the finger (offsetY already compensates for its slot changes);
        // its neighbours slide from their old slot into the vacated one.
        translationY = if (dragging) offsetY else displacementY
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

private const val AUTO_SCROLL_TICK_MS = 16L
private const val AUTO_SCROLL_PX_PER_TICK = 24f

/**
 * Long-press drag ordering of a list's members, in member-management mode.
 *
 * The member area is a plain column inside a vertical scroller, not a lazy list, so a drag only needs
 * row indexes: crossing one row height swaps the dragged row with its neighbour. While a drag is
 * running [order] is the source of truth (a reload must not fight the gesture); on release the new
 * order is committed exactly once, and only if it actually changed.
 */
internal class MemberReorderState(
    /** [initial] is the visible order before the drag, [current] the order to commit. */
    private val onCommit: (initial: List<Int>, current: List<Int>) -> Unit,
    private val scope: CoroutineScope? = null,
    /**
     * Scroll the member list while a drag is held at an edge; returns the delta actually consumed.
     * ScrollState clamps at the ends, and an unconsumed delta must not advance the order.
     */
    private val onAutoScroll: (Float) -> Float = { 0f },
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

    /**
     * Translation that actually keeps the row under the finger.
     *
     * [dragOffsetY] is the gesture's travel, but a swap also moves the row's *layout* slot by one row
     * height. Without subtracting that, every swap pushed the row a full row height further away from
     * the finger, which is exactly the drift a drag showed.
     */
    val displayOffsetY: Float
        get() = dragOffsetY - (dragIndex - startIndex) * rowHeightPx

    /**
     * -1 when the finger is close enough to the top edge to scroll up, +1 for the bottom edge, else 0.
     * The screen scrolls while this is non-zero, so a long list can be reordered end to end.
     */
    var edgeDirection by mutableIntStateOf(0)
        private set

    /** True between release and the end of the settle animation (the row is still elevated). */
    var settling by mutableStateOf(false)
        private set

    /** Viewport of the scrolling member list, in window coordinates; the screen keeps it current. */
    private var viewportTop = 0f
    private var viewportBottom = 0f

    /** Distance from an edge that starts auto-scrolling; set from the screen's density. */
    var edgeThresholdPx = 200f

    private var initial: List<Int> = emptyList()
    private var current: List<Int> = emptyList()
    private var dragIndex = 0
    private var startIndex = 0
    private var rowHeightPx = 0f
    private var accumulatedPx by mutableFloatStateOf(0f)
    private var autoScrollJob: Job? = null

    /** Start a drag of the row at [index] over [ids] (the visible members, in their current order).
     *  [rowHeightPx] is the height of the dragged row: auto-scroll can start before the first gesture
     *  delta arrives, so the swap threshold must be known up front. */
    fun begin(index: Int, ids: List<Int>, rowHeightPx: Float = 0f) {
        initial = ids
        current = ids
        order = ids
        dragIndex = index
        startIndex = index
        this.rowHeightPx = rowHeightPx
        draggingId = ids.getOrNull(index)
        accumulatedPx = 0f
        dragOffsetY = 0f
        edgeDirection = 0
        settling = false
        dragging = true
        // The auto-scroll driver lives on the gesture, not on a composition effect: it starts exactly
        // when the drag starts and stops exactly when it ends, whatever the list recomposes into.
        AppLog.i(
            "Lists",
            "reorder begin index=$index members=${ids.size} first=${ids.take(3)}",
        )
        autoScrollJob?.cancel()
        autoScrollJob = scope?.launch {
            while (isActive) {
                val direction = edgeDirection
                if (direction != 0) autoScroll(direction * AUTO_SCROLL_PX_PER_TICK)
                delay(AUTO_SCROLL_TICK_MS)
            }
        }
    }

    /** The scrollable member area in window coordinates; drives [updateEdge]. */
    fun updateViewport(top: Float, bottom: Float) {
        viewportTop = top
        viewportBottom = bottom
    }

    /** Whether the finger is close enough to an edge to keep scrolling in that direction. */
    fun updateEdge(fingerWindowY: Float) {
        if (!dragging || viewportBottom <= viewportTop) {
            edgeDirection = 0
            return
        }
        // A generous activation zone (at least an eighth of the viewport): a small mismatch between
        // the row's and the container's coordinates must not switch the feature off entirely.
        val threshold = maxOf(edgeThresholdPx, (viewportBottom - viewportTop) / 8f)
        val direction = when {
            fingerWindowY < viewportTop + threshold -> -1
            fingerWindowY > viewportBottom - threshold -> 1
            else -> 0
        }
        edgeDirection = direction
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
        this.rowHeightPx = rowHeightPx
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

    /**
     * A frame of edge auto-scroll is a drag like any other: it scrolls the list under the finger and
     * must also advance [order], [dragIndex] and [displayOffsetY] through [drag]. Doing only the
     * scroll (plus a bare offset bump) leaves the empty slot at the position where the scroll began,
     * so a drag that crossed the first screen filled the gap at the first screen's end instead of
     * under the finger — and releasing there committed nothing, snapping the row back.
     */
    fun autoScroll(requested: Float) {
        if (!dragging || rowHeightPx <= 0f) return
        val consumed = onAutoScroll(requested)
        if (consumed != 0f) drag(consumed, rowHeightPx)
    }

    /**
     * Release: commit the order if it moved, then settle the row back into its slot instead of
     * snapping. [order] and the elevation survive until [finishSettle], so nothing jumps on release.
     */
    fun end() {
        autoScrollJob?.cancel()
        autoScrollJob = null
        val changed = dragging && current != initial
        AppLog.i(
            "Lists",
            "reorder end changed=$changed from=$startIndex to=$dragIndex members=${current.size}",
        )
        if (changed) onCommit(initial, current)
        settling = dragging
        dragging = false
        edgeDirection = 0
        accumulatedPx = 0f
        if (!settling) {
            draggingId = null
            dragOffsetY = 0f
            order = null
        }
    }

    /** Frame of the settle animation: [offsetY] is the *display* translation, so keep the swap
     *  compensation in the value stored, or the row would jump by one row height on release. */
    fun settle(offsetY: Float) {
        dragOffsetY = offsetY + (dragIndex - startIndex) * rowHeightPx
    }

    /** Settle finished: hand the display back to the real rows (already reordered by the commit). */
    fun finishSettle() {
        autoScrollJob?.cancel()
        autoScrollJob = null
        settling = false
        draggingId = null
        dragOffsetY = 0f
        order = null
    }
}

/**
 * Project a drag of the visible window onto the full, ordered DTO membership that a PATCH must carry.
 *
 * The slot indices come from [full] **before** any write: looking them up on the mutable result while
 * it is being changed makes later lookups hit already-rewritten slots, cancelling the move out (the
 * server then receives the original order and the rows snap back on release).
 *
 * Returns null when the drag window does not describe a valid slice of the membership (an unknown
 * id, or mismatched window sizes), so callers can report the reason instead of dropping the gesture.
 */
internal fun <T> projectMemberOrder(
    full: List<T>,
    orderedStableIds: List<Int>,
    originalStableIds: List<Int>,
    stableOf: (T) -> Int,
): List<T>? {
    if (orderedStableIds.size != originalStableIds.size || orderedStableIds.size > full.size) return null
    val byStable = full.associateBy(stableOf)
    val moved = orderedStableIds.map { byStable[it] ?: return null }
    if (orderedStableIds.size == full.size) {
        // The visible window is the entire membership: its order is authoritative, exactly like the
        // webui's full `seriesIds` / `bookIds` array that gets PATCHed. kmrs numbers members by their
        // index in that array, so no slot mapping is needed (or wanted) here.
        return moved
    }
    // Slots belong to the membership before the drag; resolve them from the untouched [full] once.
    val slotOf = full.withIndex().associate { stableOf(it.value) to it.index }
    val slots = originalStableIds.map { slotOf[it] ?: return null }
    val reordered = full.toMutableList()
    slots.forEachIndexed { position, slot -> reordered[slot] = moved[position] }
    return reordered
}
