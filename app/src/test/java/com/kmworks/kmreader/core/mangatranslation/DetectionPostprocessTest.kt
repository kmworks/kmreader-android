package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.DetectionPostprocess
import com.kmworks.kmreader.core.mangatranslation.inference.DetectionPostprocess.RawDetection
import com.kmworks.kmreader.core.mangatranslation.model.RegionLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionPostprocessTest {

    private fun process(vararg d: RawDetection) = DetectionPostprocess.process(
        raw = d.toList(),
        cropWidth = 640,
        cropHeight = 640,
        pageWidth = 1280,
        pageHeight = 640,
    )

    @Test
    fun `bubble contour label is skipped`() {
        val result = process(RawDetection(0, 0.9f, 10f, 10f, 100f, 100f))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `text bubble is normalized to page coordinates`() {
        val result = process(RawDetection(1, 0.9f, 100f, 100f, 200f, 200f))
        assertEquals(1, result.size)
        assertEquals(RegionLabel.TextBubble, result[0].label)
        // page width 1280, crop width 640 -> x normalized halves
        assertEquals(100f / 1280f, result[0].left, 0.0001f)
        assertEquals(200f / 1280f, result[0].right, 0.0001f)
        assertEquals(0, result[0].index)
    }

    @Test
    fun `tiny boxes are dropped`() {
        val result = process(RawDetection(1, 0.9f, 10f, 10f, 14f, 14f))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `low score box is dropped`() {
        val result = process(RawDetection(1, 0.2f, 100f, 100f, 200f, 200f))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `overlapping boxes are suppressed by nms`() {
        val result = process(
            RawDetection(1, 0.9f, 100f, 100f, 200f, 200f),
            RawDetection(1, 0.8f, 110f, 110f, 210f, 210f),
        )
        assertEquals(1, result.size)
        assertEquals(0.9f, result[0].score, 0.0001f)
    }

    @Test
    fun `distinct boxes survive and get sequential indices`() {
        val result = process(
            RawDetection(1, 0.9f, 10f, 10f, 80f, 80f),
            RawDetection(2, 0.8f, 300f, 300f, 400f, 400f),
        )
        assertEquals(2, result.size)
        assertEquals(0, result[0].index)
        assertEquals(1, result[1].index)
        assertEquals(RegionLabel.TextBubble, result[0].label)
        assertEquals(RegionLabel.TextFree, result[1].label)
    }
}
