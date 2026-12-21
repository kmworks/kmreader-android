package com.kmworks.kmreader.core.mangatranslation.inference

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.scale
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.MangaTranslationException
import com.kmworks.kmreader.core.mangatranslation.asLocalizedArgument
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

/**
 * Kemolate OCR recognizer (azeranex/kemolate-ocr): a manga-ocr retrain whose vocabulary is extended
 * to 11,331 tokens for Japanese + Korean + Simplified/Traditional Chinese, with English recognition
 * also verified on device, in the SAME cacheless
 * encoder-decoder contract as the TFLite manga-ocr recognizer — 224x224 mean/std 0.5, BOS=2 / EOS=3 /
 * PAD=0 greedy autoregressive over integer input_ids. Only the runtime (ONNX), the NCHW input layout
 * and the tokenizer.json vocabulary differ from the TFLite path.
 */
class OnnxKemolateRecognizer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: ModelManager,
) : TextRecognizer {

    private val mutex = Mutex()
    private var session: Session? = null

    private fun ensureSession(): Session {
        session?.let { return it }
        val info = BuiltInModels.kemolateRecognizer
        fun fileOf(name: String) = modelManager.verifiedFileNamed(info, name)
            ?: throw MangaTranslationException(
                R.string.manga_translation_error_ocr_file_missing,
                listOf(name),
            )
        val encoderPath = fileOf("encoder_model_quantized.onnx").absolutePath
        val decoderPath = fileOf("decoder_model_quantized.onnx").absolutePath
        // tokenizer.json model.vocab is {token: id}; invert to id -> token for decoding.
        val vocab = parseTokenizerVocab(fileOf("tokenizer.json").readText(Charsets.UTF_8))
        if (vocab.isEmpty()) {
            throw MangaTranslationException(R.string.manga_translation_error_tokenizer_invalid)
        }
        session = Session(encoderPath, decoderPath, vocab)
        return session!!
    }

    override fun recognize(crop: Bitmap, orientation: TextOrientation): String = runCatching {
        runBlocking { mutex.withLock { ensureSession().recognize(crop) } }
    }.getOrElse { e ->
        throw MangaTranslationException(
            R.string.manga_translation_error_ocr_failed,
            listOf(e.asLocalizedArgument()),
            e,
        )
    }

    override fun close() {
        runBlocking { mutex.withLock { session?.close(); session = null } }
    }

    companion object {
        /** Invert HuggingFace tokenizer.json's model.vocab ({token: id}) into id -> token (JVM-testable). */
        internal fun parseTokenizerVocab(json: String): Map<Int, String> {
            val root = kotlinx.serialization.json.Json.parseToJsonElement(json).jsonObject
            val vocab = root.getValue("model").jsonObject.getValue("vocab").jsonObject
            val out = HashMap<Int, String>(vocab.size)
            for ((token, id) in vocab) out[id.jsonPrimitive.int] = token
            return out
        }
    }

    private class Session(encoderPath: String, decoderPath: String, private val vocab: Map<Int, String>) : AutoCloseable {
        private val env = OrtEnvironment.getEnvironment()
        private val encoder = env.createSession(encoderPath)
        private val decoder = env.createSession(decoderPath)

        fun recognize(image: Bitmap): String {
            val scaled = image.scale(IMAGE_SIZE, IMAGE_SIZE, filter = true)
            val pixels = IntArray(IMAGE_SIZE * IMAGE_SIZE)
            try {
                scaled.getPixels(pixels, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE)
            } finally {
                if (scaled !== image) scaled.recycle()
            }
            // NCHW float input, normalized to v/255*2 - 1 per channel (mean/std 0.5).
            val input = toNchw(pixels)
            val hidden: FloatArray = OnnxTensor.createTensor(
                env, java.nio.FloatBuffer.wrap(input),
                longArrayOf(1, 3, IMAGE_SIZE.toLong(), IMAGE_SIZE.toLong()),
            ).use { pv ->
                encoder.run(mapOf("pixel_values" to pv)).use { result ->
                    // last_hidden_state [1,197,768] (nested array); flatten for encoder_hidden_states.
                    val t = result.get("last_hidden_state").orElse(null) as? OnnxTensor
                        ?: throw MangaTranslationException(
                            R.string.manga_translation_error_kemolate_encoder_output,
                        )
                    flatten3d(t.value)
                }
            }

            val inputIds = LongArray(MAX_SEQUENCE_LENGTH) { PAD_TOKEN_ID.toLong() }
            inputIds[0] = START_TOKEN_ID.toLong()
            var count = 1
            for (step in 0 until MAX_SEQUENCE_LENGTH - 1) {
                val ids = inputIds.copyOf(count)
                val choice = OnnxTensor.createTensor(
                    env, java.nio.LongBuffer.wrap(ids), longArrayOf(1, count.toLong()),
                ).use { idsT ->
                    OnnxTensor.createTensor(
                        env, java.nio.FloatBuffer.wrap(hidden), longArrayOf(1, HIDDEN_SEQ.toLong(), HIDDEN_DIM.toLong()),
                    ).use { hiddenT ->
                        decoder.run(mapOf("input_ids" to idsT, "encoder_hidden_states" to hiddenT)).use { result ->
                            // logits [1, count, 11331]: argmax at the last real position.
                            val t = result.get("logits").orElse(null) as? OnnxTensor
                                ?: throw MangaTranslationException(
                                    R.string.manga_translation_error_kemolate_decoder_output,
                                )
                            argmaxLast(t.value, count)
                        }
                    }
                }
                // Match Apple's original OCR path: non-finite output invalidates this crop; only EOS
                // ends generation. PAD is retained as input and removed by the tokenizer at the end.
                if (choice.hasNonFinite) return ""
                val next = choice.tokenId
                if (MangaOcrCodec.isEndOfSequence(next)) break
                inputIds[count] = next.toLong()
                count++
            }
            return decode(inputIds, count)
        }

        private fun argmaxLast(logitsValue: Any, count: Int): MangaOcrCodec.TokenChoice {
            val batch = logitsValue as Array<*>
            val lastRow = (batch[0] as Array<*>)[count - 1] as FloatArray
            return MangaOcrCodec.greedyToken(lastRow)
        }

        private fun decode(ids: LongArray, count: Int): String {
            val sb = StringBuilder()
            for (i in 0 until count) {
                val id = ids[i].toInt()
                if (id < SPECIAL_TOKEN_THRESHOLD) continue
                vocab[id]?.let { sb.append(it) }
            }
            return sb.toString().trim()
        }

        override fun close() {
            runCatching { encoder.close() }
            runCatching { decoder.close() }
        }

        companion object {
            private const val IMAGE_SIZE = 224
            private const val MAX_SEQUENCE_LENGTH = 300
            private const val START_TOKEN_ID = 2
            private const val PAD_TOKEN_ID = 0
            private const val SPECIAL_TOKEN_THRESHOLD = 5
            private const val HIDDEN_SEQ = 197
            private const val HIDDEN_DIM = 768

            /** ARGB pixels -> NCHW float [1,3,224,224], value = v/255*2 - 1. */
            private fun toNchw(pixels: IntArray): FloatArray {
                val plane = IMAGE_SIZE * IMAGE_SIZE
                val out = FloatArray(plane * 3)
                for ((i, pixel) in pixels.withIndex()) {
                    out[i] = ((pixel ushr 16) and 0xFF) / 255f * 2f - 1f
                    out[plane + i] = ((pixel ushr 8) and 0xFF) / 255f * 2f - 1f
                    out[plane * 2 + i] = (pixel and 0xFF) / 255f * 2f - 1f
                }
                return out
            }

            private fun flatten3d(value: Any): FloatArray {
                // [1,197,768] -> flat FloatArray.
                val batch = value as Array<*>
                val seq = batch[0] as Array<*>
                val out = FloatArray(seq.size * HIDDEN_DIM)
                var k = 0
                for (row in seq) {
                    val f = row as FloatArray
                    System.arraycopy(f, 0, out, k, f.size)
                    k += f.size
                }
                return out
            }
        }
    }
}
