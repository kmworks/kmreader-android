package com.kmworks.kmreader.core.mangatranslation.model

/**
 * Bubble background/text color logic, a pure-Kotlin port of iOS `MangaBubbleBackground`.
 *
 * The background of a translated bubble is the dominant color of the band near the region's EDGES —
 * text and border strokes are the minority there, while the region center is covered by text — so the
 * overlay blends into the original bubble instead of a flat gray plate. Kept free of Android types so
 * JVM tests can verify the exact bucketing and luminance threshold.
 */
object BubbleColors {

    /** ARGB pixel input is a downscaled crop of one region. Returns the dominant edge color as ARGB. */
    fun dominantEdgeColor(argb: IntArray, width: Int, height: Int): Int? {
        if (width < 8 || height < 8) return null
        val band = maxOf(2, minOf(width, height) / 7)
        // key -> [count, rSum, gSum, bSum], quantized to 16 levels per channel like iOS.
        val buckets = HashMap<Int, IntArray>()
        for (y in 0 until height) {
            for (x in 0 until width) {
                val edge = x < band || y < band || x >= width - band || y >= height - band
                if (!edge) continue
                val c = argb[y * width + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                val bucket = buckets.getOrPut(key) { IntArray(4) }
                bucket[0]++
                bucket[1] += r
                bucket[2] += g
                bucket[3] += b
            }
        }
        val winner = buckets.maxByOrNull { it.value[0] }?.value ?: return null
        val count = winner[0]
        if (count == 0) return null
        val r = winner[1] / count
        val g = winner[2] / count
        val b = winner[3] / count
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Text color on a sampled background: white on dark, black on light (luminance threshold 0.5). */
    fun textColorOn(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        return if (luminance < 0.5) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    }

    /** Multiply blend of a sampled color with the reader background tint (iOS `multiply`). */
    fun multiply(color: Int, tint: Int): Int {
        val r = (((color ushr 16) and 0xFF) * ((tint ushr 16) and 0xFF)) / 255
        val g = (((color ushr 8) and 0xFF) * ((tint ushr 8) and 0xFF)) / 255
        val b = ((color and 0xFF) * (tint and 0xFF)) / 255
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
