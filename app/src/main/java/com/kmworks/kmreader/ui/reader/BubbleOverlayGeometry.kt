package com.kmworks.kmreader.ui.reader

/** Geometry for a detector's text-tight box, in density-independent pixels (Apple points). */
internal data class BubbleOverlayGeometry(
    val featherDp: Float,
    val cornerRadiusDp: Float,
    val coverBleedDp: Float,
    val textInsetXDp: Float,
    val textInsetYDp: Float,
)

/**
 * Apple MangaBubbleBackground's `.text` geometry. Both RT-DETR and Koharu bound glyphs rather than
 * the whole bubble: the cover grows outward by one feather, while the translated text gets a small
 * inset inside the detected box. Keeping this in dp avoids shrinking the band on high-density screens.
 */
internal fun textTightBubbleGeometry(widthDp: Float, heightDp: Float): BubbleOverlayGeometry {
    require(widthDp > 0f && heightDp > 0f)
    val shortest = minOf(widthDp, heightDp)
    return BubbleOverlayGeometry(
        featherDp = minOf(14f, maxOf(6f, shortest * 0.12f)),
        cornerRadiusDp = minOf(32f, maxOf(12f, shortest * 0.4f)),
        // Grow only the opaque core into the feather band to hide antialiased source-glyph edges;
        // the outer fade bounds and translated-text layout remain unchanged.
        coverBleedDp = 3f,
        textInsetXDp = minOf(5f, maxOf(2f, widthDp * 0.04f)),
        textInsetYDp = minOf(4f, maxOf(1f, heightDp * 0.03f)),
    )
}
