package com.kmworks.kmreader.core.mangatranslation.inference

import android.graphics.Bitmap
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.OcrBlock
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation

/**
 * Abstraction over the local OCR recognizer.
 *
 * The detector produces regions; the recognizer reads the text inside each region. iOS uses CoreML
 * manga-ocr; the Android implementation uses the TFLite conversion of the same upstream model. The
 * interface is kept narrow so the pipeline and unit tests do not depend on any inference runtime.
 */
interface TextRecognizer : AutoCloseable {
    /** Recognize a single region crop. [orientation] drives the preprocessing rotation. */
    fun recognize(crop: Bitmap, orientation: TextOrientation): String

    /**
     * Recognize all regions of a page. Default implementation crops each region and calls [recognize].
     * Implementations may override for batching.
     */
    fun recognizePage(bitmap: Bitmap, regions: List<DetectedRegion>): List<OcrBlock> {
        val w = bitmap.width
        val h = bitmap.height
        return regions.mapNotNull { region ->
            val left = (region.left * w).toInt().coerceIn(0, w - 1)
            val top = (region.top * h).toInt().coerceIn(0, h - 1)
            val right = (region.right * w).toInt().coerceIn(left + 1, w)
            val bottom = (region.bottom * h).toInt().coerceIn(top + 1, h)
            val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            val text = try {
                recognize(crop, regionOrientation(region))
            } finally {
                crop.recycle()
            }
            // Apple MangaGreedyDecoder returns nil for empty text and MangaOCRRecognizer skips that
            // region. Do not send blank segments to the cloud provider or render an empty overlay.
            if (text.isBlank()) {
                null
            } else {
                OcrBlock(
                    id = region.index + 1,
                    text = text,
                    orientation = regionOrientation(region),
                    region = region,
                )
            }
        }
    }

    /** Narrow/tall boxes are vertical; wide boxes are horizontal (mirrors iOS detectInkOrientation heuristic). */
    private fun regionOrientation(region: DetectedRegion): TextOrientation {
        val boxRatio = if (region.height == 0f) 0f else region.width / region.height
        return if (boxRatio < 0.85f) TextOrientation.Vertical else TextOrientation.Horizontal
    }
}
