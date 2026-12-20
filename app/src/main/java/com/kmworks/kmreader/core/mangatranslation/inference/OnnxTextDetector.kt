package com.kmworks.kmreader.core.mangatranslation.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import androidx.core.graphics.scale
import com.kmworks.kmreader.core.logging.AppLog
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
                            // Diagnostic dump: output names/shapes/types, so a 0-region page can be traced
                            // to a wrong tensor name, an unexpected dtype, or an unexpected coordinate space.
                            result.forEach { entry ->
                                val t = entry.value as? OnnxTensor
                                val info = t?.info
                                AppLog.i(
                                    APP_TAG,
                                    "output ${entry.key}: type=${t?.value?.javaClass?.simpleName} info=$info",
                                )
                            }
                            // ONNX Runtime returns NESTED arrays for these shapes: labels [1,300] is
                            // long[][], boxes [1,300,4] is float[][][], scores [1,300] is float[][].
                            // Casting them to a flat LongArray/FloatArray yields null (which silently
                            // produced 0 regions), so unwrap the batch dimension ([0]) first.
                            val labelsValue = (result.get("labels").orElse(null) as? OnnxTensor)?.value
                            val boxesValue = (result.get("boxes").orElse(null) as? OnnxTensor)?.value
                            val scoresValue = (result.get("scores").orElse(null) as? OnnxTensor)?.value
                            val labels = (labelsValue as? Array<*>)?.firstOrNull() as? LongArray
                            val boxes = (boxesValue as? Array<*>)?.firstOrNull() as? Array<FloatArray>
                            val scores = (scoresValue as? Array<*>)?.firstOrNull() as? FloatArray
                            if (labels == null || boxes == null || scores == null) {
                                AppLog.e(
                                    APP_TAG,
                                    "unexpected tensor structure: labels=${labelsValue?.javaClass}, " +
                                        "boxes=${boxesValue?.javaClass}, scores=${scoresValue?.javaClass}",
                                )
                                return@withLock emptyList()
                            }

                            val raw = mutableListOf<DetectionPostprocess.RawDetection>()
                            val count = minOf(scores.size, labels.size, boxes.size)
                            // Log the score distribution and coordinate range of the strongest detections,
                            // to tell "model found nothing" apart from "coordinates in the wrong space".
                            val topScores = scores.sortedDescending().take(5)
                            AppLog.i(
                                APP_TAG,
                                "raw detections=$count, topScores=$topScores, " +
                                    "labels distinct=${labels.toSet()}, box0=${boxes.firstOrNull()?.toList()}",
                            )
                            for (i in 0 until count) {
                                val box = boxes[i]
                                if (box.size < 4) continue
                                raw.add(
                                    DetectionPostprocess.RawDetection(
                                        label = labels[i].toInt(),
                                        score = scores[i],
                                        x0 = box[0],
                                        y0 = box[1],
                                        x1 = box[2],
                                        y1 = box[3],
                                    ),
                                )
                            }
                            // The model outputs boxes in ORIGINAL-image pixels (it receives
                            // orig_target_sizes=[w,h]), so both the clamp and the normalization must run
                            // in that same page space. Passing the 640 input size here clamped every
                            // box past 640px down to a zero-width sliver, which the size filter then
                            // dropped — that is why a real page came back with 0 regions.
                            return@withLock DetectionPostprocess.process(
                                raw = raw,
                                cropWidth = w,
                                cropHeight = h,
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
