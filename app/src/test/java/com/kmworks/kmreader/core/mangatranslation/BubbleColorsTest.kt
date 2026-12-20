package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.model.BubbleColors
import org.junit.Assert.assertEquals
import org.junit.Test

/** JVM tests for the bubble color sampling port (iOS MangaBubbleBackground). */
class BubbleColorsTest {

    private fun grid(width: Int, height: Int, edge: Int, center: Int): IntArray {
        val band = maxOf(2, minOf(width, height) / 7)
        return IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val isEdge = x < band || y < band || x >= width - band || y >= height - band
            if (isEdge) edge else center
        }
    }

    @Test
    fun `dominant color comes from the edge band not the center`() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        // White bubble with black text in the center: background should read white, not black.
        val pixels = grid(width = 40, height = 40, edge = white, center = black)
        val color = BubbleColors.dominantEdgeColor(pixels, 40, 40)
        assertEquals(white, color)
    }

    @Test
    fun `tiny regions return null`() {
        assertEquals(null, BubbleColors.dominantEdgeColor(IntArray(4 * 4), 4, 4))
    }

    @Test
    fun `text is white on dark and black on light`() {
        assertEquals(0xFFFFFFFF.toInt(), BubbleColors.textColorOn(0xFF000000.toInt()))
        assertEquals(0xFF000000.toInt(), BubbleColors.textColorOn(0xFFFFFFFF.toInt()))
        // mid-gray ~0.5 luminance boundary behaves deterministically
        assertEquals(0xFFFFFFFF.toInt(), BubbleColors.textColorOn(0xFF202020.toInt()))
        assertEquals(0xFF000000.toInt(), BubbleColors.textColorOn(0xFFE0E0E0.toInt()))
    }

    @Test
    fun `multiply blends channels`() {
        val white = 0xFFFFFFFF.toInt()
        val gray = 0xFF808080.toInt()
        assertEquals(gray, BubbleColors.multiply(white, gray))
        assertEquals(white, BubbleColors.multiply(white, white))
    }
}
