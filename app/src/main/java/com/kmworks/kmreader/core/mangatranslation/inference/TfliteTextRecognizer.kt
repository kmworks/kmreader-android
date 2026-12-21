package com.kmworks.kmreader.core.mangatranslation.inference

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.scale
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.JniHandle
import com.google.ai.edge.litert.TensorBuffer
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.MangaTranslationException
import com.kmworks.kmreader.core.mangatranslation.asLocalizedArgument
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject

/**
 * On-device manga-ocr recognizer backed by the LiteRT conversion of kha-white/manga-ocr
 * (`bluolightning/manga-ocr-tflite`, Apache-2.0 — the same upstream as the iOS CoreML models).
 *
 * Tensor contract (verified against the converted model and the published LiteRT reference impl):
 *  - encoder: 1 input `[1,224,224,3]` NHWC float in [-1,1]; 1 output = encoder hidden states.
 *  - decoder: 3 inputs by index: `[encoder_hidden_states, attention_mask, token_embeddings]`;
 *             1 output = logits `[1,300,6144]`.
 *    The decoder consumes precomputed token embeddings (`embeddings.bin`, [6144][768]) instead of
 *    integer ids — this is why the model ships that extra file. Attention mask / embeddings buffers
 *    are padded to MAX_SEQUENCE_LENGTH and rewritten each step.
 *
 * Decoding mirrors iOS `MangaGreedyDecoder`: BOS=2, EOS=3, PAD=0, greedy argmax on the last position,
 * max 300 tokens, then token ids -> chars through `vocab.csv` (id,char).
 *
 * NOTE: manga-ocr was trained on both horizontal and vertical Japanese, so the crop is passed through
 * unrotated (matching iOS, which only rotates for *page* rotation, not text direction). [orientation]
 * is retained on the interface for the reading-order/typesetting layer, not for image rotation.
 */
class TfliteTextRecognizer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: ModelManager,
) : TextRecognizer {

    private val mutex = Mutex()
    private var session: Session? = null

    /** Lazily builds the LiteRT session; throws a readable error if models are missing. */
    private fun ensureSession(): Session {
        session?.let { return it }
        val info = BuiltInModels.recognizer
        fun fileOf(name: String): File = modelManager.verifiedFileNamed(info, name)
            ?: throw MangaTranslationException(
                R.string.manga_translation_error_ocr_file_missing,
                listOf(name),
            )

        val encoderPath = fileOf("mocr_2025_encoder_float16.tflite").absolutePath
        val decoderPath = fileOf("mocr_2025_decoder_float16.tflite").absolutePath
        // mocr_2025's decoder takes integer input_ids and embeds internally, so embeddings.bin is NOT
        // needed for inference (only the vocab for id->char). See Session for the verified signature.
        val vocab = MangaOcrCodec.parseVocab(fileOf("vocab.csv").readText(Charsets.UTF_8))
        if (vocab.isEmpty()) throw MangaTranslationException(R.string.manga_translation_error_vocab_invalid)

        session = Session(encoderPath, decoderPath, vocab)
        return session!!
    }

    override fun recognize(crop: Bitmap, orientation: TextOrientation): String = runCatching {
        // One session, one inference at a time — LiteRT buffers are mutable and not thread-safe.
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

    /**
     * Owns all native handles. Not thread-safe; guarded by the outer [mutex].
     *
     * Verified signature of the deployed `mocr_2025` models (parsed from the .tflite flatbuffers):
     *  - encoder: input `pixel_values` float32 [1,224,224,3] NHWC; output float32 [1,197,192].
     *  - decoder: input[0] `input_ids` int64 [1,300]; input[1] `encoder_hidden_states` float32
     *    [1,197,192]; output logits float32 [1,300,6144].
     * There is NO attention_mask and NO inputs_embeds input — the decoder embeds integer ids itself,
     * which is why the earlier embeddings/mask buffers crashed with "Index: 2, Size: 2".
     */
    private class Session(
        encoderPath: String,
        decoderPath: String,
        private val vocab: Map<Int, String>,
    ) : AutoCloseable {
        private val handles = mutableListOf<JniHandle>()
        private val environment: Environment = Environment.create().also { handles.add(it) }
        // CPU keeps memory bounded and works on every device; GPU is an optional later optimization.
        private val options = CompiledModel.Options(Accelerator.CPU)
        private val encoder: CompiledModel = CompiledModel.create(encoderPath, options, environment).also { handles.add(it) }
        private val decoder: CompiledModel = CompiledModel.create(decoderPath, options, environment).also { handles.add(it) }

        private val encoderInput: TensorBuffer = encoder.createInputBuffers()[0].also { handles.add(it) }
        private val encoderHidden: TensorBuffer = encoder.createOutputBuffers()[0].also { handles.add(it) }
        private val decoderInputs: List<TensorBuffer> = decoder.createInputBuffers().also { list ->
            handles.addAll(list)
        }
        private val decoderInputIds: TensorBuffer = decoderInputs[0] // input_ids, int64 [1,300]
        private val decoderHiddenIn: TensorBuffer = decoderInputs[1] // encoder_hidden_states [1,197,192]
        private val decoderLogits: TensorBuffer = decoder.createOutputBuffers()[0].also { handles.add(it) }

        private val pixels = IntArray(MangaOcrCodec.IMAGE_SIZE * MangaOcrCodec.IMAGE_SIZE)
        private val normalized = FloatArray(pixels.size * 3)
        private val inputIds = LongArray(MangaOcrCodec.MAX_SEQUENCE_LENGTH)

        fun recognize(image: Bitmap): String {
            val scaled = image.scale(MangaOcrCodec.IMAGE_SIZE, MangaOcrCodec.IMAGE_SIZE, filter = true)
            try {
                scaled.getPixels(
                    pixels, 0, MangaOcrCodec.IMAGE_SIZE,
                    0, 0, MangaOcrCodec.IMAGE_SIZE, MangaOcrCodec.IMAGE_SIZE,
                )
            } finally {
                if (scaled !== image) scaled.recycle()
            }
            MangaOcrCodec.normalizePixels(pixels, normalized)
            encoderInput.writeFloat(normalized)
            encoder.run(listOf(encoderInput), listOf(encoderHidden))
            val hidden = encoderHidden.readFloat()

            // Greedy autoregressive decode over integer input_ids (BOS=2, EOS=3, PAD=0). Each step feeds
            // the whole padded sequence; the next token is the argmax at the last real position.
            inputIds.fill(MangaOcrCodec.PAD_TOKEN_ID.toLong())
            inputIds[0] = MangaOcrCodec.START_TOKEN_ID.toLong()
            var count = 1
            for (step in 0 until MangaOcrCodec.MAX_SEQUENCE_LENGTH - 1) {
                decoderInputIds.writeLong(inputIds)
                decoderHiddenIn.writeFloat(hidden)
                decoder.run(listOf(decoderInputIds, decoderHiddenIn), listOf(decoderLogits))
                val choice = MangaOcrCodec.nextTokenChoice(decoderLogits.readFloat(), count)
                // Apple returns nil for a crop with any non-finite logits; an empty result is filtered
                // by recognizePage. PAD is not EOS: append it and continue, then drop it during decode.
                if (choice.hasNonFinite) return ""
                val next = choice.tokenId
                if (MangaOcrCodec.isEndOfSequence(next)) break
                inputIds[count] = next.toLong()
                count++
            }
            return MangaOcrCodec.decodeTokens(inputIds, count, vocab)
        }

        override fun close() = handles.forEach { runCatching { it.close() } }
    }
}
