package com.kmworks.kmreader.core.mangatranslation.inference.hayai

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.roundToInt

/** PIL-compatible antialiased bilinear RGB resize used by Hayai's NaFlex pipeline. */
object BilinearResizer {
    internal data class Contribution(val source: Int, val weight: Float)

    internal fun axisWeights(input: Int, output: Int): List<List<Contribution>> {
        require(input > 0 && output > 0)
        val scale = input.toFloat() / output
        val inverseScale = if (scale > 1f) 1f / scale else 1f
        return (0 until output).map { out ->
            val center = scale * (out + 0.5f)
            val raw = (0 until input).mapNotNull { source ->
                val distance = abs((source + 0.5f) - center) * inverseScale
                val weight = maxOf(0f, 1f - distance)
                if (weight == 0f) null else Contribution(source, weight)
            }
            val total = maxOf(raw.sumOf { it.weight.toDouble() }.toFloat(), 1e-12f)
            raw.map { it.copy(weight = it.weight / total) }
        }
    }

    internal fun resizePixels(pixels: IntArray, sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int): IntArray {
        require(pixels.size == sourceWidth * sourceHeight)
        val xWeights = axisWeights(sourceWidth, targetWidth)
        val yWeights = axisWeights(sourceHeight, targetHeight)
        val horizontal = FloatArray(targetWidth * sourceHeight * 3)
        for (y in 0 until sourceHeight) {
            for (x in 0 until targetWidth) {
                val output = (y * targetWidth + x) * 3
                for (contribution in xWeights[x]) {
                    val argb = pixels[y * sourceWidth + contribution.source]
                    horizontal[output] += ((argb shr 16) and 0xFF) * contribution.weight
                    horizontal[output + 1] += ((argb shr 8) and 0xFF) * contribution.weight
                    horizontal[output + 2] += (argb and 0xFF) * contribution.weight
                }
            }
        }
        val result = IntArray(targetWidth * targetHeight)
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
                result[y * targetWidth + x] = (0xFF shl 24) or
                    (red.roundToInt().coerceIn(0, 255) shl 16) or
                    (green.roundToInt().coerceIn(0, 255) shl 8) or
                    blue.roundToInt().coerceIn(0, 255)
            }
        }
        return result
    }

    fun resize(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        if (bitmap.width == width && bitmap.height == height) return bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return Bitmap.createBitmap(
            resizePixels(pixels, bitmap.width, bitmap.height, width, height),
            width,
            height,
            Bitmap.Config.ARGB_8888,
        )
    }
}
