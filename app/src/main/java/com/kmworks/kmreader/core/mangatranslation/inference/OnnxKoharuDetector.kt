package com.kmworks.kmreader.core.mangatranslation.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.FloatBuffer
import java.util.Arrays
import kotlin.math.roundToInt

/** Koharu Layout HighRes r768 ONNX detector; only text regions are returned for OCR. */
class OnnxKoharuDetector(
    modelPath: String,
    private val inputSize: Int = 768,
) : TextDetector {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = environment.createSession(
        modelPath,
        OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
        },
    )
    private val inferenceLock = Mutex()

    override suspend fun detect(bitmap: Bitmap, baseThreshold: Float): List<DetectedRegion> =
        inferenceLock.withLock {
            val width = bitmap.width
            val height = bitmap.height
            if (width < 8 || height < 8) return@withLock emptyList()
            val (scaledWidth, scaledHeight) = if (width >= height) {
                inputSize to (height * inputSize.toFloat() / width).roundToInt().coerceIn(1, inputSize)
            } else {
                (width * inputSize.toFloat() / height).roundToInt().coerceIn(1, inputSize) to inputSize
            }
            val scaled = AreaResizer.resize(bitmap, scaledWidth, scaledHeight)
            try {
                val plane = inputSize * inputSize
                val values = FloatArray(3 * plane)
                // White padding, normalized per channel.
                for (channel in 0 until 3) {
                    Arrays.fill(values, channel * plane, (channel + 1) * plane, (1f - MEAN[channel]) / STD[channel])
                }
                val pixels = IntArray(scaledWidth * scaledHeight)
                scaled.getPixels(pixels, 0, scaledWidth, 0, 0, scaledWidth, scaledHeight)
                for (y in 0 until scaledHeight) {
                    for (x in 0 until scaledWidth) {
                        val argb = pixels[y * scaledWidth + x]
                        val destination = y * inputSize + x
                        values[destination] = (((argb shr 16) and 0xFF) / 255f - MEAN[0]) / STD[0]
                        values[plane + destination] = (((argb shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1]
                        values[2 * plane + destination] = ((argb and 0xFF) / 255f - MEAN[2]) / STD[2]
                    }
                }
                OnnxTensor.createTensor(
                    environment,
                    FloatBuffer.wrap(values),
                    longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong()),
                ).use { input ->
                    session.run(mapOf("pixel_values" to input)).use { result ->
                        val logitsValue = (result.get("logits").orElse(null) as? OnnxTensor)?.value
                        val boxesValue = (result.get("boxes").orElse(null) as? OnnxTensor)?.value
                        val logitQueries = (logitsValue as? Array<*>)?.firstOrNull() as? Array<*>
                        val boxQueries = (boxesValue as? Array<*>)?.firstOrNull() as? Array<*>
                        if (logitQueries == null || boxQueries == null || logitQueries.size != boxQueries.size) {
                            return@withLock emptyList()
                        }
                        val queryCount = logitQueries.size
                        val classCount = (logitQueries.firstOrNull() as? FloatArray)?.size ?: return@withLock emptyList()
                        val logits = FloatArray(queryCount * classCount)
                        val boxes = FloatArray(queryCount * 4)
                        for (query in 0 until queryCount) {
                            val row = logitQueries[query] as? FloatArray ?: return@withLock emptyList()
                            val box = boxQueries[query] as? FloatArray ?: return@withLock emptyList()
                            if (row.size != classCount || box.size != 4) return@withLock emptyList()
                            row.copyInto(logits, query * classCount)
                            box.copyInto(boxes, query * 4)
                        }
                        return@withLock KoharuDetectionPostprocess.process(
                            logits = logits,
                            boxes = boxes,
                            queryCount = queryCount,
                            classCount = classCount,
                            pageWidth = width,
                            pageHeight = height,
                        )
                    }
                }
            } finally {
                scaled.recycle()
            }
        }

    override fun close() = session.close()

    companion object {
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
