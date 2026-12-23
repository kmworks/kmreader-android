package com.kmworks.kmreader.core.epub

/**
 * Native-side gate for one WebView relayout generation. A resize is not a reading gesture: while
 * the renderer restores the captured DOM anchor, page turns, seams and overscroll must stay shut.
 * The generation also prevents a late completion from an older resize from reopening navigation.
 */
internal data class EpubRelayoutState(
    val generation: Int = 0,
    val active: Boolean = false,
) {
    val navigationAllowed: Boolean get() = !active

    fun begin(nextGeneration: Int): EpubRelayoutState =
        if (nextGeneration > generation) {
            EpubRelayoutState(generation = nextGeneration, active = true)
        } else {
            this
        }

    fun finish(finishedGeneration: Int): EpubRelayoutState =
        if (active && finishedGeneration == generation) copy(active = false) else this
}
