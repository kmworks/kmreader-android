package com.kmworks.kmreader.ui.reader

import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * Bubble font fitting ported from jedzqer/manga-translator-android `BubbleTextScaling`.
 *
 * Instead of a fixed height fraction, measure the text with StaticLayout and binary-search the largest
 * size that fits the bubble, then prefer fewer lines. This is what makes translated text fill a bubble
 * the way the Apple/ jedzqer renderers do. Runs on the Android text engine, so it is not JVM-testable.
 */
object BubbleTextFit {
    private const val MIN_TEXT_SIZE_PX = 8f
    private const val TEXT_SIZE_PRECISION_PX = 0.5f
    private const val READABLE_TEXT_SIZE_PX = 16f
    private const val PREFERRED_TEXT_SIZE_RATIO = 0.8f

    private fun buildLayout(text: String, width: Int, textSize: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()
    }

    private fun fits(text: String, width: Int, height: Int, textSize: Float): Boolean {
        val layout = buildLayout(text, width, textSize)
        return layout.height <= height && layout.lineCount >= 1
    }

    /**
     * Largest horizontal text size that fits [width]x[height], preferring fewer lines
     * (jedzqer findAutoHorizontalTextSize). [textFillPercent] scales the fitted size (20..100).
     */
    fun horizontalTextSize(text: String, width: Int, height: Int, textFillPercent: Int = 100): Float {
        if (text.isBlank() || width <= 0 || height <= 0) return MIN_TEXT_SIZE_PX
        // Largest size that fits at all.
        var low = MIN_TEXT_SIZE_PX
        var high = maxOf(width.toFloat(), height.toFloat(), MIN_TEXT_SIZE_PX)
        if (!fits(text, width, height, low)) return MIN_TEXT_SIZE_PX
        var best = low
        while (high - low > TEXT_SIZE_PRECISION_PX) {
            val mid = (low + high) / 2f
            if (fits(text, width, height, mid)) {
                best = mid
                low = mid
            } else {
                high = mid
            }
        }
        // Prefer fewer lines: shrink toward 0.8*best if that reduces the line count without spilling.
        val bestLines = buildLayout(text, width, best).lineCount
        if (best <= READABLE_TEXT_SIZE_PX || bestLines <= 1) {
            return scale(best, textFillPercent)
        }
        val preferred = (best * PREFERRED_TEXT_SIZE_RATIO).coerceAtLeast(READABLE_TEXT_SIZE_PX)
        val preferredLines = buildLayout(text, width, preferred).lineCount
        if (preferredLines < bestLines && fits(text, width, height, preferred)) {
            return scale(preferred, textFillPercent)
        }
        return scale(best, textFillPercent)
    }

    private fun scale(size: Float, percent: Int): Float =
        (size * percent.coerceIn(20, 100) / 100f).coerceAtLeast(MIN_TEXT_SIZE_PX)
}
