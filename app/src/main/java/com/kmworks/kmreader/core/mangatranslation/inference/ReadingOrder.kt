package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion

/** Sort regions into manga reading order (right-to-left columns, top-to-bottom within a column). */
object ReadingOrder {

    /**
     * Assign reading-order indices to detected regions. Japanese manga reads right-to-left: group boxes
     * into vertical columns by x-center, sort columns right-to-left, and boxes top-to-bottom in each column.
     *
     * Returns a new list with [DetectedRegion.index] rewritten to the reading-order number (0-based).
     */
    fun order(regions: List<DetectedRegion>, rightToLeft: Boolean = true): List<DetectedRegion> {
        if (regions.size <= 1) return regions
        // Cluster x centers with a tolerance of 40% of the median box width.
        val medianWidth = regions.map { it.width }.sorted()[regions.size / 2]
        val tolerance = (medianWidth * 0.4f).coerceAtLeast(0.02f)
        val sortedByX = regions.sortedByDescending { (it.left + it.right) / 2f }
        val columns = mutableListOf<MutableList<DetectedRegion>>()
        sortedByX.forEach { region ->
            val center = (region.left + region.right) / 2f
            val column = columns.firstOrNull { col ->
                val colCenter = col.map { (it.left + it.right) / 2f }.average().toFloat()
                kotlin.math.abs(colCenter - center) <= tolerance
            }
            if (column != null) column.add(region) else columns.add(mutableListOf(region))
        }
        val orderedColumns = if (rightToLeft) columns else columns.asReversed()
        val result = mutableListOf<DetectedRegion>()
        orderedColumns.forEach { col ->
            col.sortedBy { it.top }.forEach { region ->
                result.add(region.copy(index = result.size))
            }
        }
        return result
    }
}
