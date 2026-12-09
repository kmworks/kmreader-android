package com.kmworks.kmreader.ui.components

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Bottom space each page's scroll container reserves while the floating navigation capsule overlays
 * tab content. Selection toolbars temporarily hide that capsule, so this becomes zero and their own
 * Scaffold/system-inset padding is the only bottom space.
 */
val LocalNavOverlaySpace = compositionLocalOf<Dp> { 0.dp }

/** Reference-counted because tab pages below a pushed route can remain composed with a selection active. */
class NavOverlayController {
    private val activeSelections = mutableIntStateOf(0)

    val selectionActive: Boolean get() = activeSelections.intValue > 0

    internal fun selectionEntered() {
        activeSelections.intValue += 1
    }

    internal fun selectionExited() {
        if (activeSelections.intValue > 0) activeSelections.intValue -= 1
    }
}

val LocalNavOverlayController = compositionLocalOf { NavOverlayController() }
