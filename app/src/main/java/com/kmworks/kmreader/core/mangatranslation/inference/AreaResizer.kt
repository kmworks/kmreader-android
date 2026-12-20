package com.kmworks.kmreader.core.mangatranslation.inference

import android.graphics.Bitmap
import androidx.core.graphics.scale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Separable area resampling for Koharu's OpenCV INTER_AREA-style shrinking. */
object AreaResizer {
    internal data class Contribution(val source: Int, val weight: Float)

    internal fun axisWeights(input: Int, output: Int): List<List<Contribution>> {
        require(input > 0 && output > 0)
        val scale = input.toDouble() / output
        return (0 until output).map { out ->
            val start = out * scale
            val end = (out + 1) * scale
            val first = floor(start).toInt().coerceIn(0, input - 1)
            val last = ceil(end).toInt().coerceIn(first + 1, input)
            (first until last).mapNotNull { source ->
                val overlap = max(0.0, min(end, source + 1.0) - max(start, source.toDouble()))
                if (overlap <= 0.0) null else Contribution(source, (overlap / scale).toFloat())
            }
        }
    }

    /** RGB area resize; alpha is always opaque. Kept JVM-testable independently of Bitmap. */
    internal fun resizePixels(pixels: IntArray, sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int): IntArray {
        require(pixels.size == sourceWidth * sourceHeight)
        val xWeights = axisWeights(sourceWidth, targetWidth)
        val yWeights = axisWeights(sourceHeight, targetHeight)
        val horizontal = FloatArray(targetWidth * sourceHeight * 3)
        for (y in 0 until sourceHeight) {
            for (x in 0 until targetWidth) {
                val out = (y * targetWidth + x) * 3
                for (contribution in xWeights[x]) {
                    val argb = pixels[y * sourceWidth + contribution.source]
                    horizontal[out] += ((argb shr 16) and 0xFF) * contribution.weight
                    horizontal[out + 1] += ((argb shr 8) and 0xFF) * contribution.weight
                    horizontal[out + 2] += (argb and 0xFF) * contribution.weight
                }
            }
        }
        val output = IntArray(targetWidth * targetHeight)
        for (y in 0 until targetHeight) {
            for (x in 0 until targetWidth) {
                var red = 0f
                var green = 0f
                var blue = 0f
                for (contribution in yWeights[y]) {
                    val input = (contribution.source * targetWidth + x) * 3
                    red += horizontal[input] * contribution.weight
                    green += horizontal[input + 1] * contribution.weight
                    blue += horizontal[input + 2] * contribution.weight
                }
                output[y * targetWidth + x] = (0xFF shl 24) or
                    (red.roundToInt().coerceIn(0, 255) shl 16) or
                    (green.roundToInt().coerceIn(0, 255) shl 8) or
                    blue.roundToInt().coerceIn(0, 255)
            }
        }
        return output
    }

    fun resize(bitmap: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        if (bitmap.width == targetWidth && bitmap.height == targetHeight) return bitmap.copy(Bitmap.Config.ARGB_8888, false)
        // INTER_AREA is a shrinking rule; use the platform bilinear filter for the rare upscale case.
        if (bitmap.width < targetWidth || bitmap.height < targetHeight) {
            return bitmap.scale(targetWidth, targetHeight, filter = true)
        }
        val source = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(source, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val resized = resizePixels(source, bitmap.width, bitmap.height, targetWidth, targetHeight)
        return Bitmap.createBitmap(resized, targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    }
}
