package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.KoharuDetectionPostprocess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KoharuDetectionPostprocessTest {
    @Test
    fun `non text class claims its query before a lower text class`() {
        // q0 bubble=5, text=4; q1 text=3. Only q1 is eligible for OCR.
        val logits = floatArrayOf(4f, 0f, 5f, 0f, 3f, 0f, 0f, 0f)
        val boxes = FloatArray(8) { 0.2f }
        val result = KoharuDetectionPostprocess.process(
            logits, boxes, queryCount = 2, classCount = 4,
            pageWidth = 1000, pageHeight = 1000,
        )
        assertEquals(1, result.size)
        assertEquals(0, result[0].index)
        assertTrue(result[0].score > 0.9f)
    }

    @Test
    fun `long edge letterbox boxes map back to normalized page coordinates`() {
        val logits = floatArrayOf(2f, 0f, 0f, 0f)
        // Portrait page: x coordinates use square/pageWidth=2, y uses square/pageHeight=1.
        val boxes = floatArrayOf(0.25f, 0.5f, 0.2f, 0.2f)
        val region = KoharuDetectionPostprocess.process(
            logits, boxes, 1, 4, pageWidth = 1000, pageHeight = 2000,
        ).single()
        assertEquals(0.3f, region.left, 1e-5f)
        assertEquals(0.4f, region.top, 1e-5f)
        assertEquals(0.7f, region.right, 1e-5f)
        assertEquals(0.6f, region.bottom, 1e-5f)
    }

    @Test
    fun `non finite scores are rejected and duplicate boxes are suppressed`() {
        val logits = floatArrayOf(5f, 4f, Float.NaN, 0f)
        val boxes = floatArrayOf(
            0.5f, 0.5f, 0.2f, 0.2f,
            0.5f, 0.5f, 0.2f, 0.2f,
        )
        val result = KoharuDetectionPostprocess.process(
            logits, boxes, queryCount = 2, classCount = 2,
            pageWidth = 1000, pageHeight = 1000,
        )
        assertEquals(1, result.size)
    }
}
