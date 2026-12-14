package com.kmworks.kmreader.core.mangatranslation.inference

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin helpers for the manga-ocr TFLite recognizer: vocabulary parsing, token decoding,
 * pixel normalization and greedy argmax. Kept free of Android/LiteRT types so the JVM unit tests can
 * verify the exact contracts of the converted model (mirrors iOS `MangaTokenizer` / `nextToken`).
 *
 * Model constants are pinned to `bluolightning/manga-ocr-tflite` (mocr_2025 tier) and the decoding
 * loop is byte-for-byte compatible with the verified LiteRT implementation published by yomihon.
 */
object MangaOcrCodec {
    const val IMAGE_SIZE = 224
    const val HIDDEN_SIZE = 768
    const val VOCAB_SIZE = 6144
    const val MAX_SEQUENCE_LENGTH = 300

    const val START_TOKEN_ID = 2
    const val END_TOKEN_ID = 3
    const val PAD_TOKEN_ID = 0
    /** Token ids below this are control symbols and never emitted as characters. */
    const val SPECIAL_TOKEN_THRESHOLD = 5

    private const val NORMALIZATION_FACTOR = 1.0f / (255.0f * 0.5f)
    private const val NORMALIZED_MEAN = 0.5f / 0.5f

    /**
     * Parse the HuggingFace `vocab.csv` (`id,char`) into an id -> token map.
     *
     * Row order is NOT the id order (ids start at 15), so a naive line-index lookup would corrupt
     * every decoded character. Quoted CSV cells (e.g. `"`) are handled with a minimal RFC-4180 read.
     */
    fun parseVocab(csv: String): Map<Int, String> {
        val result = HashMap<Int, String>(VOCAB_SIZE)
        csv.lineSequence().forEachIndexed { lineIndex, line ->
            if (line.isBlank()) return@forEachIndexed
            if (lineIndex == 0 && line.trimStart().startsWith("id,")) return@forEachIndexed
            val fields = parseCsvRow(line)
            if (fields.size < 2) return@forEachIndexed
            val id = fields[0].trim().toIntOrNull() ?: return@forEachIndexed
            var token = fields[1]
            // iOS tokenizer strips a leading "##" continuation marker; the HF CSV may carry it too.
            if (token.startsWith("##")) token = token.removePrefix("##")
            result[id] = token
        }
        return result
    }

    /** Minimal RFC-4180 row parser: splits on commas outside double quotes and unescapes doubled quotes. */
    private fun parseCsvRow(line: String): List<String> {
        val out = ArrayList<String>(2)
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    out.add(cell.toString())
                    cell.setLength(0)
                }
                else -> cell.append(c)
            }
            i++
        }
        out.add(cell.toString())
        return out
    }

    /** Load `embeddings.bin`: little-endian float32, [VOCAB_SIZE][HIDDEN_SIZE]. */
    fun parseEmbeddings(bytes: ByteArray, expectedBytes: Int = VOCAB_SIZE * HIDDEN_SIZE * 4): FloatArray {
        require(bytes.size == expectedBytes) {
            "embeddings.bin size mismatch: ${bytes.size} != $expectedBytes"
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val values = FloatArray(VOCAB_SIZE * HIDDEN_SIZE)
        buffer.get(values)
        return values
    }

    /**
     * Normalize packed ARGB pixels into the encoder's NHWC float input: value = v/255*2 - 1 per RGB.
     * 0xFF000000 (opaque black) -> -1; white -> +1. Alpha is ignored.
     */
    fun normalizePixels(argb: IntArray, output: FloatArray) {
        require(output.size == IMAGE_SIZE * IMAGE_SIZE * 3)
        var out = 0
        for (pixel in argb) {
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            output[out++] = r * NORMALIZATION_FACTOR - NORMALIZED_MEAN
            output[out++] = g * NORMALIZATION_FACTOR - NORMALIZED_MEAN
            output[out++] = b * NORMALIZATION_FACTOR - NORMALIZED_MEAN
        }
    }

    /**
     * Greedy argmax over the logits for the last generated position.
     * [logits] is the full [MAX_SEQUENCE_LENGTH][VOCAB_SIZE] output; [sequenceLength] is the number of
     * real tokens so far, so the logits for the next token live at row `sequenceLength - 1`.
     */
    fun nextToken(logits: FloatArray, sequenceLength: Int): Int {
        val row = sequenceLength - 1
        require(row in 0 until MAX_SEQUENCE_LENGTH)
        val offset = row * VOCAB_SIZE
        var bestValue = Float.NEGATIVE_INFINITY
        var bestIndex = PAD_TOKEN_ID
        for (v in 0 until VOCAB_SIZE) {
            val value = logits[offset + v]
            if (value > bestValue) {
                bestValue = value
                bestIndex = v
            }
        }
        return bestIndex
    }

    /** Join generated token ids into text, dropping BOS/EOS/PAD and unknown ids. */
    fun decodeTokens(tokenIds: IntArray, count: Int, vocab: Map<Int, String>): String {
        val text = StringBuilder()
        for (i in 0 until count) {
            val id = tokenIds[i]
            if (id < SPECIAL_TOKEN_THRESHOLD) continue
            val token = vocab[id] ?: continue
            text.append(token)
        }
        return text.toString().trim()
    }
}
