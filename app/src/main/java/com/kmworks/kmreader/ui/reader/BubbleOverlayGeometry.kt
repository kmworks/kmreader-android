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
        coverBleedDp = 2f,
        textInsetXDp = minOf(5f, maxOf(2f, widthDp * 0.04f)),
        textInsetYDp = minOf(4f, maxOf(1f, heightDp * 0.03f)),
    )
}

/** Actual image bounds inside a page cell, including letterboxing or a split-page crop offset. */
internal data class DisplayedImageRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

internal fun displayedImageRect(
    containerWidth: Float,
    containerHeight: Float,
    imageWidth: Float,
    imageHeight: Float,
    crop: Boolean,
    horizontalBias: Float = 0.5f,
    verticalBias: Float = 0.5f,
): DisplayedImageRect {
    if (containerWidth <= 0f || containerHeight <= 0f || imageWidth <= 0f || imageHeight <= 0f ||
        !containerWidth.isFinite() || !containerHeight.isFinite() ||
        !imageWidth.isFinite() || !imageHeight.isFinite()
    ) {
        return DisplayedImageRect(0f, 0f, 0f, 0f)
    }
    val widthRatio = containerWidth / imageWidth
    val heightRatio = containerHeight / imageHeight
    val scale = if (crop) maxOf(widthRatio, heightRatio) else minOf(widthRatio, heightRatio)
    val width = imageWidth * scale
    val height = imageHeight * scale
    return DisplayedImageRect(
        left = (containerWidth - width) * horizontalBias.coerceIn(0f, 1f),
        top = (containerHeight - height) * verticalBias.coerceIn(0f, 1f),
        width = width,
        height = height,
    )
}
