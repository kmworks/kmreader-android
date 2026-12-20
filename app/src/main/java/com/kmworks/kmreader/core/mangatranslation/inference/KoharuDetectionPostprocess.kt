package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.RegionLabel
import kotlin.math.exp
import kotlin.math.max

/** Pure RF-DETR Seg post-processing for Koharu Layout HighRes (r768 letterbox). */
object KoharuDetectionPostprocess {
    private val thresholds = floatArrayOf(0.25f, 0.30f, 0.50f, 0.40f)

    /**
     * Rank every query/class pair, keep one label per query, then OCR only `text` (class 0).
     * Boxes are normalized cx/cy/w/h over the long-edge square, not original-image pixels.
     */
    fun process(
        logits: FloatArray,
        boxes: FloatArray,
        queryCount: Int,
        classCount: Int,
        pageWidth: Int,
        pageHeight: Int,
        numSelect: Int = 160,
    ): List<DetectedRegion> {
        require(queryCount > 0 && classCount > 0 && numSelect > 0)
        require(logits.size == queryCount * classCount) { "Koharu logits size mismatch" }
        require(boxes.size == queryCount * 4) { "Koharu boxes size mismatch" }
        require(pageWidth > 0 && pageHeight > 0)

        val pairCount = queryCount * classCount
        val scores = FloatArray(pairCount) { index -> sigmoid(logits[index]) }
        val ranked = (0 until pairCount).sortedByDescending { scores[it] }.take(numSelect)
        val seenQueries = HashSet<Int>()
        val candidates = mutableListOf<DetectedRegion>()
        val square = max(pageWidth, pageHeight).toFloat()
        val scaleX = square / pageWidth
        val scaleY = square / pageHeight

        for (flat in ranked) {
            val query = flat / classCount
            val label = flat % classCount
            if (label >= thresholds.size) continue // background/unused class
            val score = scores[flat]
            if (score <= thresholds[label] || query in seenQueries) continue
            // A high-scoring non-OCR class claims the query just like on iOS, so a lower text class
            // from the same query cannot later turn a bubble/panel into an OCR region.
            seenQueries += query
            if (label != 0) continue

            val offset = query * 4
            val centerX = boxes[offset] * scaleX
            val centerY = boxes[offset + 1] * scaleY
            val width = boxes[offset + 2] * scaleX
            val height = boxes[offset + 3] * scaleY
            val left = (centerX - width / 2).coerceIn(0f, 1f)
            val top = (centerY - height / 2).coerceIn(0f, 1f)
            val right = (centerX + width / 2).coerceIn(0f, 1f)
            val bottom = (centerY + height / 2).coerceIn(0f, 1f)
            if (right - left < 1e-6f || bottom - top < 1e-6f) continue
            candidates += DetectedRegion(
                index = 0,
                label = RegionLabel.TextFree,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                score = score,
            )
        }

        val kept = mutableListOf<DetectedRegion>()
        for (region in candidates) {
            if (kept.any { intersectionOverUnion(it, region) >= SUPPRESSION_IOU }) continue
            kept += region
        }
        return kept.mapIndexed { index, region -> region.copy(index = index) }
    }

    private fun sigmoid(value: Float): Float {
        if (!value.isFinite()) return 0f
        return if (value >= 0) {
            1f / (1f + exp(-value.toDouble())).toFloat()
        } else {
            val exp = exp(value.toDouble()).toFloat()
            exp / (1f + exp)
        }
    }

    private fun intersectionOverUnion(a: DetectedRegion, b: DetectedRegion): Float {
        val left = maxOf(a.left, b.left)
        val top = maxOf(a.top, b.top)
        val right = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        val intersection = maxOf(0f, right - left) * maxOf(0f, bottom - top)
        if (intersection <= 0f) return 0f
        val areaA = a.width * a.height
        val areaB = b.width * b.height
        return intersection / (areaA + areaB - intersection)
    }

    private const val SUPPRESSION_IOU = 0.7f
}
