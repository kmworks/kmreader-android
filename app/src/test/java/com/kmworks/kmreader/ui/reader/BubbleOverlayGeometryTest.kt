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
}
