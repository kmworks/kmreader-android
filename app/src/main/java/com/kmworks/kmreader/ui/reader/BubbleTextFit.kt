package com.kmworks.kmreader.ui.reader

import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.kmworks.kmreader.core.mangatranslation.model.VerticalText

/** A StaticLayout and its final uniform scale, measured and drawn by the same Android text engine. */
internal data class HorizontalTextFit(
    val layout: StaticLayout,
    val scale: Float,
)

/** Precomputed vertical glyph geometry; wrapping and painting can never disagree. */
internal data class VerticalTextFit(
    val glyphs: List<VerticalText.Glyph>,
    val columns: Int,
    val columnWidth: Float,
    val lineHeight: Float,
    val totalWidth: Float,
    val totalHeight: Float,
    val fontMetrics: Paint.FontMetrics,
    val textSize: Float,
    val scale: Float,
)

/**
 * Bubble fitting combines Apple's conservative 8/12/17-point bounds and final vector scaling with
 * jedzqer's StaticLayout width checks, fewer-line preference and real vertical FontMetrics.
 * Callers convert those point-equivalent dp values to px before invoking these functions.
 */
object BubbleTextFit {
    private const val MIN_TEXT_SIZE_PX = 8f
    private const val PREFERRED_MIN_TEXT_SIZE_PX = 12f
    private const val MAX_TEXT_SIZE_PX = 17f
    private const val READABLE_TEXT_SIZE_PX = 16f
    private const val TEXT_SIZE_PRECISION_PX = 0.25f
    private const val PREFERRED_TEXT_SIZE_RATIO = 0.8f
    private const val SINGLE_COLUMN_SIZE_RATIO = 0.65f

    private fun mediumTypeface(): Typeface = Typeface.create(Typeface.DEFAULT, 500, false)

    private fun buildHorizontalLayout(text: String, width: Int, textSize: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = mediumTypeface()
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .setLineSpacing(0f, 1f)
            .build()
    }

    private fun horizontalFits(layout: StaticLayout, width: Int, height: Int): Boolean {
        if (layout.lineCount < 1 || layout.height > height + 0.5f) return false
        for (line in 0 until layout.lineCount) {
            if (layout.getLineWidth(line) > width + 0.5f) return false
        }
        return true
    }

    private fun StaticLayout.maxLineWidth(): Float {
        var widest = 0f
        for (line in 0 until lineCount) widest = maxOf(widest, getLineWidth(line))
        return widest
    }

    /** Fit horizontal text with Apple's height-based cap, then prefer fewer lines like jedzqer. */
    internal fun horizontalTextFit(
        text: String,
        width: Int,
        height: Int,
        minTextSize: Float = MIN_TEXT_SIZE_PX,
        preferredMinTextSize: Float = PREFERRED_MIN_TEXT_SIZE_PX,
        maxTextSize: Float = MAX_TEXT_SIZE_PX,
        readableTextSize: Float = READABLE_TEXT_SIZE_PX,
    ): HorizontalTextFit {
        if (width <= 0 || height <= 0) {
            return HorizontalTextFit(buildHorizontalLayout(text, 1, minTextSize), 1f)
        }
        val upper = minOf(maxTextSize, maxOf(preferredMinTextSize, height * 0.35f))
            .coerceAtLeast(minTextSize)
        val build = { size: Float -> buildHorizontalLayout(text, width, size) }
        val fits = { layout: StaticLayout -> horizontalFits(layout, width, height) }
        val largest = findLargestFitting(minTextSize, upper, build, fits)
        val chosen = preferFewerUnits(
            largest = largest,
            readableTextSize = readableTextSize,
            build = build,
            fits = fits,
            unitCount = { it.lineCount },
        )
        val layout = build(chosen)
        return HorizontalTextFit(
            layout = layout,
            scale = VerticalText.containmentScale(
                width.toFloat(), height.toFloat(), layout.maxLineWidth(), layout.height.toFloat(),
            ),
        )
    }

    /** Kept as a small compatibility API for callers that only need the fitted paint size. */
    fun horizontalTextSize(text: String, width: Int, height: Int, textFillPercent: Int = 100): Float {
        val size = horizontalTextFit(text, width, height).layout.paint.textSize
        return (size * textFillPercent.coerceIn(20, 100) / 100f).coerceAtLeast(MIN_TEXT_SIZE_PX)
    }

    private fun buildVerticalLayout(
        paint: TextPaint,
        text: String,
        width: Int,
        height: Int,
        textSize: Float,
    ): VerticalTextFit {
        paint.textSize = textSize
        val metrics = paint.fontMetrics
        val lineHeight = (metrics.descent - metrics.ascent).coerceAtLeast(1f)
        val maxRows = (height / lineHeight).toInt().coerceAtLeast(1)
        val breaks = VerticalText.breakText(text, maxRows)
        var maxGlyphWidth = 0f
        for (glyph in breaks.glyphs) {
            if (!glyph.text.isBlank()) maxGlyphWidth = maxOf(maxGlyphWidth, paint.measureText(glyph.text))
        }
        if (maxGlyphWidth <= 0f) maxGlyphWidth = paint.measureText("国")
        // CoreText's vertical paragraph advance is fixed to 1.5em; never let a wide glyph overlap.
        val columnWidth = maxOf(textSize * 1.5f, maxGlyphWidth.coerceAtLeast(1f))
        val totalWidth = breaks.columns * columnWidth
        val totalHeight = breaks.usedRows * lineHeight
        return VerticalTextFit(
            glyphs = breaks.glyphs,
            columns = breaks.columns,
            columnWidth = columnWidth,
            lineHeight = lineHeight,
            totalWidth = totalWidth,
            totalHeight = totalHeight,
            fontMetrics = metrics,
            textSize = textSize,
            scale = 1f,
        )
    }

    private fun verticalFits(layout: VerticalTextFit, width: Int, height: Int): Boolean =
        layout.totalWidth <= width + 0.5f && layout.totalHeight <= height + 0.5f

    /** Fit vertical text using real glyph metrics, kinsoku positions and Apple's final overflow scale. */
    internal fun verticalTextFit(
        paint: TextPaint,
        text: String,
        width: Int,
        height: Int,
        minTextSize: Float = MIN_TEXT_SIZE_PX,
        preferredMinTextSize: Float = PREFERRED_MIN_TEXT_SIZE_PX,
        maxTextSize: Float = MAX_TEXT_SIZE_PX,
        readableTextSize: Float = READABLE_TEXT_SIZE_PX,
    ): VerticalTextFit {
        if (width <= 0 || height <= 0) return buildVerticalLayout(paint, text, 1, 1, minTextSize)
        val upper = minOf(maxTextSize, maxOf(preferredMinTextSize, width * 0.55f))
            .coerceAtLeast(minTextSize)
        val build = { size: Float -> buildVerticalLayout(paint, text, width, height, size) }
        val fits = { layout: VerticalTextFit -> verticalFits(layout, width, height) }
        val largest = findLargestFitting(minTextSize, upper, build, fits)
        val chosen = preferFewerUnits(
            largest = largest,
            readableTextSize = readableTextSize,
            build = build,
            fits = fits,
            unitCount = VerticalTextFit::columns,
            preferSingleColumn = height >= width * 2.5f,
        )
        val layout = build(chosen)
        return layout.copy(
            scale = VerticalText.containmentScale(
                width.toFloat(), height.toFloat(), layout.totalWidth, layout.totalHeight,
            ),
        )
    }

    private fun <T> findLargestFitting(
        minTextSize: Float,
        maxTextSize: Float,
        build: (Float) -> T,
        fits: (T) -> Boolean,
    ): Float {
        if (!fits(build(minTextSize))) return minTextSize
        var low = minTextSize
        var high = maxTextSize
        while (high - low > TEXT_SIZE_PRECISION_PX) {
            val mid = (low + high) / 2f
            if (fits(build(mid))) low = mid else high = mid
        }
        return low
    }

    private fun <T> preferFewerUnits(
        largest: Float,
        readableTextSize: Float,
        build: (Float) -> T,
        fits: (T) -> Boolean,
        unitCount: (T) -> Int,
        preferSingleColumn: Boolean = false,
    ): Float {
        val largestLayout = build(largest)
        val largestUnits = unitCount(largestLayout)
        if (largest <= readableTextSize || !fits(largestLayout) || largestUnits <= 1) return largest
        var minimum = (largest * PREFERRED_TEXT_SIZE_RATIO).coerceIn(readableTextSize, largest)
        if (preferSingleColumn) {
            val singleSize = (largest * SINGLE_COLUMN_SIZE_RATIO).coerceIn(readableTextSize, largest)
            val candidate = build(singleSize)
            if (fits(candidate) && unitCount(candidate) == 1) minimum = singleSize
        }
        val preferred = build(minimum)
        val preferredUnits = unitCount(preferred)
        if (!fits(preferred) || preferredUnits >= largestUnits) return largest
        var low = minimum
        var high = largest
        while (high - low > TEXT_SIZE_PRECISION_PX) {
            val mid = (low + high) / 2f
            val candidate = build(mid)
            if (fits(candidate) && unitCount(candidate) <= preferredUnits) low = mid else high = mid
        }
        return low
    }
}
