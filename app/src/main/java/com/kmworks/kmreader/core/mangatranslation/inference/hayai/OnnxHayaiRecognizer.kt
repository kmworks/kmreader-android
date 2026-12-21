package com.kmworks.kmreader.core.mangatranslation.inference.hayai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.MangaTranslationException
import com.kmworks.kmreader.core.mangatranslation.asLocalizedArgument
import com.kmworks.kmreader.core.mangatranslation.inference.BuiltInModels
import com.kmworks.kmreader.core.mangatranslation.inference.ModelManager
import com.kmworks.kmreader.core.mangatranslation.inference.TextRecognizer
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.OcrBlock
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.FloatBuffer
import java.nio.LongBuffer
import javax.inject.Inject

/** Hayai ONNX crop recognizer: NaFlex prefill followed by greedy KV-cache decode. */
class OnnxHayaiRecognizer @Inject constructor(
    private val modelManager: ModelManager,
) : TextRecognizer {
    private val mutex = Mutex()
    private var session: HayaiOnnxSession? = null

    private fun ensureSession(): HayaiOnnxSession {
        session?.let { return it }
        val info = BuiltInModels.hayaiRecognizer
        fun file(name: String) = modelManager.verifiedFileNamed(info, name)
            ?: throw MangaTranslationException(
                R.string.manga_translation_error_ocr_file_missing,
                listOf(name),
            )
        val created = HayaiOnnxSession(
            prefillPath = file("hayai_prefill_int4.onnx").absolutePath,
            decodePath = file("hayai_decode_int8.onnx").absolutePath,
            config = HayaiConfig.parse(file("hayai_onnx_config.json").readText(Charsets.UTF_8)),
            positionEmbedding = NpyFloat32Reader.read(file("pos_embedding.npy").readBytes()),
            tokenizer = HayaiTokenizer(file("tokenizer.json").readText(Charsets.UTF_8)),
        )
        session = created
        return created
    }

    override fun recognize(crop: Bitmap, orientation: TextOrientation): String = try {
        runBlocking { mutex.withLock { ensureSession().recognize(crop) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw MangaTranslationException(
            R.string.manga_translation_error_ocr_failed,
            listOf(e.asLocalizedArgument()),
            e,
        )
    }

    override fun recognizePage(bitmap: Bitmap, regions: List<DetectedRegion>): List<OcrBlock> {
        val width = bitmap.width
        val height = bitmap.height
        return regions.mapNotNull { region ->
            val left = (region.left * width).toInt().coerceIn(0, width - 1)
            val top = (region.top * height).toInt().coerceIn(0, height - 1)
            val right = (region.right * width).toInt().coerceIn(left + 1, width)
            val bottom = (region.bottom * height).toInt().coerceIn(top + 1, height)
            val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            try {
                val text = recognize(crop, orientation(region))
                if (text.isBlank()) {
                    null
                } else {
                    OcrBlock(region.index + 1, text, orientation(region), region)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w(APP_TAG, "skip region ${region.index + 1}: ${e.message}")
                null
            } finally {
                crop.recycle()
            }
        }
    }

    override fun close() = runBlocking {
        mutex.withLock { session?.close(); session = null }
    }

    private fun orientation(region: DetectedRegion): TextOrientation =
        if (region.height != 0f && region.width / region.height < 0.85f) {
            TextOrientation.Vertical
        } else {
            TextOrientation.Horizontal
        }

    internal class HayaiOnnxSession(
        prefillPath: String,
        decodePath: String,
        private val config: HayaiConfig,
        positionEmbedding: NpyFloat32Reader.Matrix,
        private val tokenizer: HayaiTokenizer,
    ) : AutoCloseable {
        private val environment = OrtEnvironment.getEnvironment()
        private val prefill = environment.createSession(prefillPath, options())
        private val decode = environment.createSession(decodePath, options())
        private val preprocessor = HayaiPreprocessor(config, positionEmbedding)
        private val maxPastTokens = ((decode.inputInfo["k_cache_in"]?.info as? TensorInfo)?.shape
            ?.getOrNull(3)?.takeIf { it > 0 })?.toInt()

        fun recognize(bitmap: Bitmap): String = recognize(preprocessor.prepare(bitmap))

        internal fun recognize(input: HayaiPreparedInput): String {
            val scalarInputs = mutableListOf<OnnxTensor>()
            fun tensor(values: FloatArray, shape: LongArray): OnnxTensor =
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape).also(scalarInputs::add)
            fun tensor(values: LongArray, shape: LongArray): OnnxTensor =
                OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape).also(scalarInputs::add)
            var current = try {
                prefill.run(
                    mapOf(
                        "pixel_values" to tensor(input.pixelValues, longArrayOf(1, input.paddedPatchCount.toLong(), 768)),
                        "pos_embeds" to tensor(input.positionEmbeds, longArrayOf(1, input.paddedPatchCount.toLong(), 768)),
                        "spatial_shapes" to tensor(input.spatialShapes, longArrayOf(1, 2)),
                        "bos_ids" to tensor(longArrayOf(config.bosTokenId.toLong()), longArrayOf(1, 1)),
                        "l_vis_arange" to tensor(input.visionArange, longArrayOf(input.visionArange.size.toLong())),
                    )
                )
            } finally {
                scalarInputs.forEach(OnnxTensor::close)
            }
            try {
                val visible = longValues(required(current, "vis_valid").value)
                var attentionMask = visible + 1L
                var next = argmax(required(current, "logits").value)
                val generated = mutableListOf<Int>()
                val initialPast = attentionMask.size
                val stepLimit = maxPastTokens?.let {
                    minOf(HayaiConfig.MAX_NEW_TOKENS, maxOf(1, it - initialPast + 2))
                } ?: HayaiConfig.MAX_NEW_TOKENS
                var step = 0
                while (step < stepLimit) {
                    if (next == config.eosTokenId || next == config.padTokenId) break
                    generated += next
                    step++
                    if (step >= stepLimit) break

                    val stepInputs = mutableListOf<OnnxTensor>()
                    fun stepTensor(values: LongArray, shape: LongArray): OnnxTensor =
                        OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape).also(stepInputs::add)
                    val nextResult = try {
                        decode.run(
                            mapOf(
                                "input_ids" to stepTensor(longArrayOf(next.toLong()), longArrayOf(1, 1)),
                                "past_attention_mask" to stepTensor(attentionMask, longArrayOf(1, attentionMask.size.toLong())),
                                "position_id" to stepTensor(longArrayOf(step.toLong()), longArrayOf(1)),
                                "k_cache_in" to cache(current, "k"),
                                "v_cache_in" to cache(current, "v"),
                            )
                        )
                    } finally {
                        stepInputs.forEach(OnnxTensor::close)
                    }
                    next = try {
                        argmax(required(nextResult, "logits").value)
                    } catch (e: Exception) {
                        nextResult.close()
                        throw e
                    }
                    current.close()
                    current = nextResult
                    attentionMask += 1L
                }
                return tokenizer.decode(generated)
            } finally {
                current.close()
            }
        }

        private fun required(result: OrtSession.Result, name: String): OnnxTensor =
            result.get(name).orElse(null) as? OnnxTensor ?: throw MangaTranslationException(
                R.string.manga_translation_error_hayai_missing_output,
                listOf(name),
            )

        private fun cache(result: OrtSession.Result, prefix: String): OnnxTensor {
            val output = result.get("${prefix}_cache_out").orElse(null)
                ?: result.get("${prefix}_cache").orElse(null)
            return output as? OnnxTensor ?: throw MangaTranslationException(
                R.string.manga_translation_error_hayai_missing_output,
                listOf("${prefix}_cache"),
            )
        }

        private fun argmax(value: Any): Int {
            val values = mutableListOf<Float>()
            flatten(value, values)
            var best = Float.NEGATIVE_INFINITY
            var index = -1
            for (i in values.indices) {
                val item = values[i]
                if (!item.isFinite()) {
                    throw MangaTranslationException(R.string.manga_translation_error_hayai_non_finite_logits)
                }
                if (item > best) {
                    best = item
                    index = i
                }
            }
            if (index < 0) throw MangaTranslationException(R.string.manga_translation_error_hayai_empty_logits)
            return index
        }

        private fun flatten(value: Any?, output: MutableList<Float>) {
            when (value) {
                is FloatArray -> value.forEach(output::add)
                is Array<*> -> value.forEach { flatten(it, output) }
                else -> throw MangaTranslationException(
                    R.string.manga_translation_error_hayai_invalid_logits_type,
                    listOf(value?.javaClass?.name ?: "null"),
                )
            }
        }

        private fun longValues(value: Any?): LongArray = when (value) {
            is LongArray -> value
            is IntArray -> LongArray(value.size) { value[it].toLong() }
            is FloatArray -> LongArray(value.size) { value[it].toLong() }
            is Array<*> -> longValues(value.firstOrNull())
            else -> throw MangaTranslationException(
                R.string.manga_translation_error_hayai_invalid_vis_valid_type,
                listOf(value?.javaClass?.name ?: "null"),
            )
        }

        override fun close() {
            prefill.close()
            decode.close()
        }

        companion object {
            private fun options() = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
            }
        }
    }

    companion object {
        private const val APP_TAG = "MTHayai"
    }
}
