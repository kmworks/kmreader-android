package com.kmworks.kmreader.core.mangatranslation.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import androidx.core.graphics.scale
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.LongBuffer

/**
 * On-device manga text detector backed by ONNX Runtime.
 *
 * Loads the ogkalu RT-DETR v4-s INT8 model (640×640 input) from a local file. Inference is serialized
 * by a mutex: on a phone two concurrent sessions would double the native heap and risk an OOM kill.
 * Coordinates come back in the original image's pixel space (via orig_target_sizes), then are
 * normalized to 0..1 by [DetectionPostprocess].
 */
class OnnxTextDetector(
    modelPath: String,
    private val inputSize: Int = 640,
) : AutoCloseable {

    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = environment.createSession(
        modelPath,
        OrtSession.SessionOptions().apply {
            // A single intra-op thread keeps peak memory predictable on mobile; the caller serializes pages.
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
        },
    )
    private val inferenceLock = Mutex()

    /** Run detection on a bitmap. Returns page-normalized regions ready for OCR. */
    suspend fun detect(bitmap: Bitmap, baseThreshold: Float = 0.35f): List<DetectedRegion> =
        inferenceLock.withLock {
            val w = bitmap.width
            val h = bitmap.height
            if (w < 8 || h < 8) return@withLock emptyList()

            val scaled = bitmap.scale(inputSize, inputSize, filter = true)
            try {
                val pixels = IntArray(inputSize * inputSize)
                scaled.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
                val plane = inputSize * inputSize
                // NCHW float32, values 0..1, no mean/std normalization (matches ogkalu/preprocessor_config).
                val floatData = FloatArray(3 * plane)
                for (p in 0 until plane) {
                    val argb = pixels[p]
                    floatData[p] = ((argb shr 16) and 0xFF) / 255f
                    floatData[plane + p] = ((argb shr 8) and 0xFF) / 255f
                    floatData[2 * plane + p] = (argb and 0xFF) / 255f
                }

                val imageTensor = OnnxTensor.createTensor(
                    environment,
                    java.nio.FloatBuffer.wrap(floatData),
                    longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong()),
                )
                val sizeTensor = OnnxTensor.createTensor(
                    environment,
                    LongBuffer.wrap(longArrayOf(w.toLong(), h.toLong())),
                    longArrayOf(1, 2),
                )
                imageTensor.use { img ->
                    sizeTensor.use { sizes ->
                        val inputs = mapOf("images" to img, "orig_target_sizes" to sizes)
                        session.run(inputs).use { result ->
                            val labels = (result.get("labels").orElse(null) as? OnnxTensor)?.value as? LongArray
                                ?: return@withLock emptyList()
                            val boxes = (result.get("boxes").orElse(null) as? OnnxTensor)?.value as? FloatArray
                                ?: return@withLock emptyList()
                            val scores = (result.get("scores").orElse(null) as? OnnxTensor)?.value as? FloatArray
                                ?: return@withLock emptyList()

                            val raw = mutableListOf<DetectionPostprocess.RawDetection>()
                            val count = scores.size
                            for (i in 0 until count) {
                                if (i * 4 + 3 >= boxes.size) break
                                raw.add(
                                    DetectionPostprocess.RawDetection(
                                        label = labels.getOrNull(i)?.toInt() ?: -1,
                                        score = scores[i],
                                        x0 = boxes[i * 4],
                                        y0 = boxes[i * 4 + 1],
                                        x1 = boxes[i * 4 + 2],
                                        y1 = boxes[i * 4 + 3],
                                    ),
                                )
                            }
                            return@withLock DetectionPostprocess.process(
                                raw = raw,
                                cropWidth = inputSize,
                                cropHeight = inputSize,
                                pageWidth = w,
                                pageHeight = h,
                                baseThreshold = baseThreshold,
                            )
                        }
                    }
                }
            } finally {
                scaled.recycle()
            }
        }

    override fun close() {
        session.close()
        // OrtEnvironment is a process singleton; do not close it here.
    }

    companion object {
        const val APP_TAG = "MTDetector"
    }
}
