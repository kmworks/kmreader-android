package com.kmworks.kmreader.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** Zoom/pan boundary rules of the reader's zoomed content layer. */
class ReaderPanClampTest {

    private val viewport = IntSize(width = 400, height = 800)

    @Test
    fun `pan is bounded by the overflow of the scaled content`() {
        assertEquals(Offset(200f, 400f), clampReaderPan(Offset(999f, 999f), 2f, viewport))
        assertEquals(Offset(-200f, -400f), clampReaderPan(Offset(-999f, -999f), 2f, viewport))
        assertEquals(Offset(-100f, -200f), clampReaderPan(Offset(-999f, -999f), 1.5f, viewport))
    }

    @Test
    fun `pan stays inside bounds at unzoomed scale`() {
        assertEquals(Offset.Zero, clampReaderPan(Offset(50f, 50f), 1f, viewport))
        assertEquals(Offset.Zero, clampReaderPan(Offset(50f, 50f), 1.005f, viewport))
        assertEquals(Offset.Zero, clampReaderPan(Offset.Zero, 1f, IntSize.Zero))
    }

    @Test
    fun `an unmeasured viewport keeps the requested pan until layout arrives`() {
        assertEquals(Offset(12f, -8f), clampReaderPan(Offset(12f, -8f), 2f, IntSize.Zero))
    }
}
