package com.kmworks.kmreader.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tap detection for a surface that also hosts a Pager/LazyList.
 *
 * A scrolling Scrollable starts dragging immediately on a new down and consumes it in the Initial
 * pass to catch the running animation. Compose's detectTapGestures rejects that down, so the tap
 * only stops the animation and the next tap is needed to navigate. Accept a consumed down only
 * while the host says it is scrolling; consumed button presses at rest stay out of the tap zones.
 * Movement is measured ignoring consumption so a real swipe still cancels the tap.
 */
internal suspend fun PointerInputScope.detectReaderTapGestures(
    allowConsumedDown: () -> Boolean,
    onDoubleTap: ((Offset) -> Unit)? = null,
    onLongPress: ((Offset) -> Unit)? = null,
    onTap: ((Offset) -> Unit)? = null,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val consumed = down.isConsumed
    val allowConsumed = allowConsumedDown()
    if (consumed && !allowConsumed) return@awaitEachGesture
    down.consume()

    val first = awaitReaderGesture(down, onLongPress)
    val firstUp = when (first) {
        is ReaderTapResult.Up -> first.change
        ReaderTapResult.Cancelled, ReaderTapResult.LongPressed -> return@awaitEachGesture
    }

    if (onDoubleTap == null) {
        onTap?.invoke(firstUp.position)
        return@awaitEachGesture
    }

    val secondDown = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
        val minUptime = firstUp.uptimeMillis + viewConfiguration.doubleTapMinTimeMillis
        var candidate: PointerInputChange
        do {
            candidate = awaitFirstDown(requireUnconsumed = false)
        } while (candidate.uptimeMillis < minUptime)
        candidate
    }
    if (secondDown == null) {
        onTap?.invoke(firstUp.position)
        return@awaitEachGesture
    }
    if (secondDown.isConsumed && !allowConsumedDown()) {
        onTap?.invoke(firstUp.position)
        return@awaitEachGesture
    }
    secondDown.consume()

    when (val second = awaitReaderGesture(secondDown, onLongPress)) {
        is ReaderTapResult.Up -> onDoubleTap.invoke(second.change.position)
        ReaderTapResult.Cancelled -> onTap?.invoke(firstUp.position)
        ReaderTapResult.LongPressed -> Unit
    }
}

private sealed interface ReaderTapResult {
    data class Up(val change: PointerInputChange) : ReaderTapResult
    data object Cancelled : ReaderTapResult
    data object LongPressed : ReaderTapResult
}

private suspend fun AwaitPointerEventScope.awaitReaderGesture(
    down: PointerInputChange,
    onLongPress: ((Offset) -> Unit)?,
): ReaderTapResult {
    if (onLongPress == null) return awaitReaderUp(down)
    val result = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        awaitReaderUp(down)
    }
    if (result != null) return result

    onLongPress.invoke(down.position)
    while (true) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        if (event.changes.none { it.pressed }) break
    }
    return ReaderTapResult.LongPressed
}

private suspend fun AwaitPointerEventScope.awaitReaderUp(
    down: PointerInputChange,
): ReaderTapResult {
    var movement = Offset.Zero
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id }
            ?: return ReaderTapResult.Cancelled
        if (event.changes.count { it.pressed } > 1) return ReaderTapResult.Cancelled
        if (!change.pressed) {
            if (event.changes.any { it.pressed }) return ReaderTapResult.Cancelled
            change.consume()
            return ReaderTapResult.Up(change)
        }

        movement += change.positionChangeIgnoreConsumed()
        val outside = change.position.x < 0f || change.position.y < 0f ||
            change.position.x > size.width.toFloat() || change.position.y > size.height.toFloat()
        if (outside || movement.getDistance() > viewConfiguration.touchSlop) {
            return ReaderTapResult.Cancelled
        }
    }
}
