package com.kmworks.kmreader.core.mangatranslation.inference.hayai

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.max

data class HayaiPreparedInput(
    val pixelValues: FloatArray,
    val positionEmbeds: FloatArray,
    val spatialShapes: LongArray,
    val visionArange: LongArray,
    val paddedPatchCount: Int,
    val visionTokenCount: Int,
    val patchTier: Int,
)

/** Host-side NaFlex, patchify and SigLIP2 position interpolation for the ONNX graph. */
class HayaiPreprocessor(
    private val config: HayaiConfig,
    positionEmbedding: NpyFloat32Reader.Matrix,
) {
    private val positionSide: Int
    private val positionGrid: FloatArray
    private val positionCache = object : LinkedHashMap<Long, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, FloatArray>) = size > 64
    }

    init {
        require(positionEmbedding.columns == HayaiConfig.VISION_DIMENSION)
        positionSide = kotlin.math.sqrt(positionEmbedding.rows.toDouble()).toInt()
        require(positionSide * positionSide == positionEmbedding.rows)
        positionGrid = positionEmbedding.values
    }

    internal data class Target(val width: Int, val height: Int, val gridWidth: Int, val gridHeight: Int)

    internal fun targetSize(height: Int, width: Int, maxPatches: Int): Target {
        val patch = config.patchSize
        fun grid(scale: Double): Pair<Int, Int> {
            val targetH = max(patch, (ceil(height * scale / patch).toInt() * patch))
            val targetW = max(patch, (ceil(width * scale / patch).toInt() * patch))
            return targetH / patch to targetW / patch
        }
        var scaleMin = 1e-5
        var scaleMax = config.maxScale
        while (scaleMax - scaleMin >= 1e-5) {
            val scale = (scaleMin + scaleMax) / 2
            val (nh, nw) = grid(scale)
            if (nh * nw <= maxPatches) scaleMin = scale else scaleMax = scale
        }
        var (nh, nw) = grid(scaleMin)
        if (nh * nw < config.minPatches) {
            var min = scaleMin
            var max = 100.0
            val targetMin = minOf(config.minPatches, maxPatches)
            while (max - min >= 1e-5) {
                val scale = (min + max) / 2
                val (gh, gw) = grid(scale)
                if (gh * gw <= targetMin) min = scale else max = scale
            }
            val result = grid(min)
            nh = result.first
            nw = result.second
        }
        return Target(nw * patch, nh * patch, nw, nh)
    }

    internal fun selectPatchTier(height: Int, width: Int): Int {
        val info = AUTO_PATCH_TIERS.associateWith { tier ->
            val target = targetSize(height, width, tier)
            val patches = target.gridHeight * target.gridWidth
            val scale = minOf(target.height.toDouble() / max(1, height), target.width.toDouble() / max(1, width))
            patches to scale
        }
        if (info.getValue(128).first == info.getValue(384).first) return 128
        val safeHeight = max(1, height)
        val safeWidth = max(1, width)
        val aspect = max(safeHeight, safeWidth).toDouble() / minOf(safeHeight, safeWidth)
        val widthOverHeight = safeWidth.toDouble() / safeHeight
        val square = widthOverHeight in 0.77..1.30
        val horizontal = widthOverHeight > 1.30
        if (!square) {
            if (!horizontal && info.getValue(128).second >= 1.65 && aspect < 3.8) return 128
            if (horizontal && info.getValue(128).second >= 2.35 && aspect < 3.2) return 128
        }
        if (info.getValue(384).first > info.getValue(256).first) {
            val scale = info.getValue(256).second
            if (scale < 1.28 || square && scale < 2.20 || horizontal && scale < 1.45 ||
                aspect >= 3.8 && scale < 1.75 || aspect >= 5.0 && scale < 2.20
            ) return 384
        }
        if (info.getValue(192).first == info.getValue(128).first) return 128
        if (info.getValue(256).first == info.getValue(192).first) return 192
        if (!square) {
            if (!horizontal && info.getValue(192).second >= 1.55 && aspect < 3.6) return 192
            if (horizontal && info.getValue(192).second >= 1.85 && aspect < 3.0) return 192
        }
        return 256
    }

    internal fun positionEmbeds(gridHeight: Int, gridWidth: Int): FloatArray {
        val key = gridHeight.toLong() shl 32 or gridWidth.toLong()
        positionCache[key]?.let { return it }
        val dimension = HayaiConfig.VISION_DIMENSION
        val rowWeights = antialiasedWeights(gridHeight, positionSide)
        val columnWeights = antialiasedWeights(gridWidth, positionSide)
        val rowMixed = FloatArray(gridHeight * positionSide * dimension)
        for (row in 0 until gridHeight) {
            for (sideColumn in 0 until positionSide) {
                for (d in 0 until dimension) {
                    var value = 0f
                    for (sourceRow in 0 until positionSide) {
                        value += rowWeights[row][sourceRow] *
                            positionGrid[(sourceRow * positionSide + sideColumn) * dimension + d]
                    }
                    rowMixed[(row * positionSide + sideColumn) * dimension + d] = value
                }
            }
        }
        val output = FloatArray(gridHeight * gridWidth * dimension)
        for (row in 0 until gridHeight) {
            for (column in 0 until gridWidth) {
                for (d in 0 until dimension) {
                    var value = 0f
                    for (sourceColumn in 0 until positionSide) {
                        value += columnWeights[column][sourceColumn] *
                            rowMixed[(row * positionSide + sourceColumn) * dimension + d]
                    }
                    output[(row * gridWidth + column) * dimension + d] = value
                }
            }
        }
        positionCache[key] = output
        return output
    }

    internal fun antialiasedWeights(output: Int, input: Int): Array<FloatArray> {
        val scale = input.toFloat() / output
        val inverseScale = if (scale > 1f) 1f / scale else 1f
        return Array(output) { out ->
            val center = scale * (out + 0.5f)
            val weights = FloatArray(input)
            var total = 0f
            for (source in 0 until input) {
                val distance = kotlin.math.abs((source + 0.5f) - center) * inverseScale
                val weight = maxOf(0f, 1f - distance)
                weights[source] = weight
                total += weight
            }
            val divisor = maxOf(total, 1e-12f)
            for (source in 0 until input) weights[source] /= divisor
            weights
        }
    }

    fun prepare(bitmap: Bitmap): HayaiPreparedInput {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return preparePixels(pixels, bitmap.width, bitmap.height)
    }

    internal fun preparePixels(source: IntArray, width: Int, height: Int): HayaiPreparedInput {
        require(source.size == width * height)
        val tier = selectPatchTier(height, width)
        val target = targetSize(height, width, tier)
        val pixels = if (target.width == width && target.height == height) {
            source
        } else {
            BilinearResizer.resizePixels(source, width, height, target.width, target.height)
        }
        val patch = config.patchSize
        val patchArea = patch * patch
        val validPatches = target.gridHeight * target.gridWidth
        val multiple = config.padToMultipleOf
        val padded = max(multiple, ((validPatches + multiple - 1) / multiple) * multiple)
        val pixelValues = FloatArray(padded * HayaiConfig.VISION_DIMENSION)
        for (gridY in 0 until target.gridHeight) {
            for (gridX in 0 until target.gridWidth) {
                val patchBase = (gridY * target.gridWidth + gridX) * patchArea * 3
                for (dy in 0 until patch) {
                    val row = (gridY * patch + dy) * target.width + gridX * patch
                    for (dx in 0 until patch) {
                        val argb = pixels[row + dx]
                        val destination = patchBase + (dy * patch + dx) * 3
                        pixelValues[destination] = ((argb shr 16) and 0xFF) * (2f / 255f) - 1f
                        pixelValues[destination + 1] = ((argb shr 8) and 0xFF) * (2f / 255f) - 1f
                        pixelValues[destination + 2] = (argb and 0xFF) * (2f / 255f) - 1f
                    }
                }
            }
        }
        val validEmbeds = positionEmbeds(target.gridHeight, target.gridWidth)
        val embeds = FloatArray(padded * HayaiConfig.VISION_DIMENSION)
        validEmbeds.copyInto(embeds)
        val outHeight = (target.gridHeight + 1) / 2
        val outWidth = (target.gridWidth + 1) / 2
        val visionTokens = outHeight * outWidth
        return HayaiPreparedInput(
            pixelValues = pixelValues,
            positionEmbeds = embeds,
            spatialShapes = longArrayOf(target.gridHeight.toLong(), target.gridWidth.toLong()),
            visionArange = LongArray(visionTokens) { it.toLong() },
            paddedPatchCount = padded,
            visionTokenCount = visionTokens,
            patchTier = tier,
        )
    }

    companion object {
        private val AUTO_PATCH_TIERS = listOf(128, 192, 256, 384)
    }
}
