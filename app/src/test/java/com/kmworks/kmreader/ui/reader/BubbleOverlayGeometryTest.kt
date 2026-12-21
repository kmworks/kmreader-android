package com.kmworks.kmreader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class BubbleOverlayGeometryTest {
    @Test
    fun `small text box uses minimum feather corner and insets`() {
        val geometry = textTightBubbleGeometry(widthDp = 40f, heightDp = 30f)
        assertEquals(6f, geometry.featherDp, 0.0001f)
        assertEquals(12f, geometry.cornerRadiusDp, 0.0001f)
        assertEquals(2f, geometry.textInsetXDp, 0.0001f)
        assertEquals(1f, geometry.textInsetYDp, 0.0001f)
    }

    @Test
    fun `opaque core grows slightly without changing text geometry`() {
        val geometry = textTightBubbleGeometry(widthDp = 100f, heightDp = 80f)
        assertEquals(2f, geometry.coverBleedDp, 0.0001f)
    }

    @Test
    fun `medium text box scales with its own dimensions`() {
        val geometry = textTightBubbleGeometry(widthDp = 100f, heightDp = 100f)
        assertEquals(12f, geometry.featherDp, 0.0001f)
        assertEquals(32f, geometry.cornerRadiusDp, 0.0001f)
        assertEquals(4f, geometry.textInsetXDp, 0.0001f)
        assertEquals(3f, geometry.textInsetYDp, 0.0001f)
    }

    @Test
    fun `large text box caps feather corner and insets`() {
        val geometry = textTightBubbleGeometry(widthDp = 300f, heightDp = 200f)
        assertEquals(14f, geometry.featherDp, 0.0001f)
        assertEquals(32f, geometry.cornerRadiusDp, 0.0001f)
        assertEquals(5f, geometry.textInsetXDp, 0.0001f)
        assertEquals(4f, geometry.textInsetYDp, 0.0001f)
    }

    @Test
    fun `fit geometry centers letterboxed image`() {
        val rect = displayedImageRect(
            containerWidth = 400f,
            containerHeight = 400f,
            imageWidth = 200f,
            imageHeight = 100f,
            crop = false,
        )
        assertEquals(0f, rect.left, 0.0001f)
        assertEquals(100f, rect.top, 0.0001f)
        assertEquals(400f, rect.width, 0.0001f)
        assertEquals(200f, rect.height, 0.0001f)
    }

    @Test
    fun `split crop geometry offsets full page toward selected half`() {
        val left = displayedImageRect(200f, 400f, 400f, 200f, crop = true, horizontalBias = 0f)
        val right = displayedImageRect(200f, 400f, 400f, 200f, crop = true, horizontalBias = 1f)
        assertEquals(0f, left.left, 0.0001f)
        assertEquals(-600f, right.left, 0.0001f)
        assertEquals(800f, right.width, 0.0001f)
        assertEquals(400f, right.height, 0.0001f)
        assertEquals(0f, right.top, 0.0001f)
    }

    @Test
    fun `invalid image geometry paints no overlay`() {
        val rect = displayedImageRect(400f, 400f, 0f, 100f, crop = false)
        val unspecified = displayedImageRect(400f, 400f, Float.NaN, 100f, crop = false)
        assertEquals(0f, rect.width, 0.0001f)
        assertEquals(0f, rect.height, 0.0001f)
        assertEquals(0f, unspecified.width, 0.0001f)
    }
}
