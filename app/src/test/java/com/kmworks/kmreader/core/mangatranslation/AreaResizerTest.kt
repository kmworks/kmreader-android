package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.AreaResizer
import org.junit.Assert.assertEquals
import org.junit.Test

class AreaResizerTest {
    @Test
    fun `four pixels shrink to their arithmetic area average`() {
        val pixels = intArrayOf(
            color(255, 0, 0), color(0, 255, 0),
            color(0, 0, 255), color(255, 255, 255),
        )
        val result = AreaResizer.resizePixels(pixels, 2, 2, 1, 1).single()
        assertEquals(128, (result shr 16) and 0xFF)
        assertEquals(128, (result shr 8) and 0xFF)
        assertEquals(128, result and 0xFF)
    }

    @Test
    fun `axis area weights cover each output interval once`() {
        val weights = AreaResizer.axisWeights(4, 2)
        assertEquals(2, weights.size)
        assertEquals(1f, weights[0].sumOf { it.weight.toDouble() }.toFloat(), 1e-5f)
        assertEquals(1f, weights[1].sumOf { it.weight.toDouble() }.toFloat(), 1e-5f)
        assertEquals(listOf(0, 1), weights[0].map { it.source })
        assertEquals(listOf(2, 3), weights[1].map { it.source })
    }

    private fun color(red: Int, green: Int, blue: Int): Int =
        (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
}
