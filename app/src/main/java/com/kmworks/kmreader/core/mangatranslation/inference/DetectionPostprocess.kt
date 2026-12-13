package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.RegionLabel

/**
 * Pure post-processing of raw detector outputs, mirroring byok's `detector.ts` thresholds and NMS.
 * Kept free of ONNX/Bitmap so JVM unit tests can verify the exact box behaviour.
 */
object DetectionPostprocess {

    /** Raw detection from the model, in pixel coordinates of the input crop. */
    data class RawDetection(
        val label: Int,
        val score: Float,
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
    )

    /**
     * Convert raw model outputs into normalized DetectedRegions.
     *
     * @param cropWidth/cropHeight the crop the model was run on (for normalization and orig_target_sizes)
     * @param pageWidth/pageHeight the full page, so boxes map back to page-normalized coordinates
     * @param offsetX/offsetY the crop's origin on the page (for the tiled long-strip path)
     * @param baseThreshold score cutoff (default mirrors byok: 0.35)
     */
    fun process(
        raw: List<RawDetection>,
        cropWidth: Int,
        cropHeight: Int,
        pageWidth: Int,
        pageHeight: Int,
        offsetX: Int = 0,
        offsetY: Int = 0,
        baseThreshold: Float = 0.35f,
    ): List<DetectedRegion> {
        val kept = mutableListOf<RawDetection>()
        raw.forEach { d ->
            val label = RegionLabel.fromRaw(d.label) ?: return@forEach
            if (label == RegionLabel.Bubble) return@forEach // skip outer bubble contour

            val x0 = d.x0.coerceIn(0f, cropWidth - 1f)
            val y0 = d.y0.coerceIn(0f, cropHeight - 1f)
            val x1 = d.x1.coerceIn(x0 + 1f, cropWidth.toFloat())
            val y1 = d.y1.coerceIn(y0 + 1f, cropHeight.toFloat())
            val bw = x1 - x0
            val bh = y1 - y0
            if (bw < 6f || bh < 6f) return@forEach

            // Free-floating text needs a higher bar on large boxes (mirrors byok's freeThr).
            val freeThr = if (bw * bh >= 2000f || maxOf(bw, bh) >= 80f) 0.36f else 0.48f
            val threshold = if (label == RegionLabel.TextFree) maxOf(baseThreshold, freeThr) else maxOf(baseThreshold, 0.35f)
            if (d.score < threshold) return@forEach

            kept.add(d.copy(x0 = x0, y0 = y0, x1 = x1, y1 = y1))
        }
        // Remove near-duplicates (NMS) before index assignment.
        val nms = nms(kept, IOU_THRESHOLD)
        return nms.mapIndexed { i, d ->
            DetectedRegion(
                index = i,
                label = RegionLabel.fromRaw(d.label)!!,
                left = (d.x0 + offsetX) / pageWidth,
                top = (d.y0 + offsetY) / pageHeight,
                right = (d.x1 + offsetX) / pageWidth,
                bottom = (d.y1 + offsetY) / pageHeight,
                score = d.score,
            )
        }
    }

    private fun nms(detections: List<RawDetection>, iouThreshold: Float): List<RawDetection> {
        val sorted = detections.sortedByDescending { it.score }.toMutableList()
        val result = mutableListOf<RawDetection>()
        while (sorted.isNotEmpty()) {
            val top = sorted.removeAt(0)
            result.add(top)
            sorted.removeAll { iou(top, it) >= iouThreshold }
        }
        return result
    }

    private fun iou(a: RawDetection, b: RawDetection): Float {
        val ix0 = maxOf(a.x0, b.x0)
        val iy0 = maxOf(a.y0, b.y0)
        val ix1 = minOf(a.x1, b.x1)
        val iy1 = minOf(a.y1, b.y1)
        val inter = maxOf(0f, ix1 - ix0) * maxOf(0f, iy1 - iy0)
        val areaA = (a.x1 - a.x0) * (a.y1 - a.y0)
        val areaB = (b.x1 - b.x0) * (b.y1 - b.y0)
        val union = areaA + areaB - inter
        return if (union <= 0f) 0f else inter / union
    }

    private const val IOU_THRESHOLD = 0.35f
}
