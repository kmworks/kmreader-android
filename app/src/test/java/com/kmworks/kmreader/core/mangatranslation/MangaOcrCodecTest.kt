package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.MangaOcrCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the manga-ocr decode contracts. These are pure functions so the tensor/token logic
 * can be verified without an Android device; a mismatch here would silently corrupt every character.
 */
class MangaOcrCodecTest {

    @Test
    fun `vocab csv parses id-char rows with nonsequential ids`() {
        val csv = listOf(
            "id,char",
            "15,!",
            "16,\"\"\"\"",   // a quoted CSV cell containing one double-quote
            "17,#",
            "100,あ",
            "101,##い",
        ).joinToString("\n")
        val vocab = MangaOcrCodec.parseVocab(csv)
        // ids are NOT line indices; header is skipped.
        assertEquals("!", vocab[15])
        assertEquals("\"", vocab[16]) // RFC-4180 doubled quote inside a quoted cell
        assertEquals("#", vocab[17])
        assertEquals("あ", vocab[100])
        assertEquals("い", vocab[101]) // leading ## continuation marker stripped
        assertEquals(5, vocab.size)
    }

    @Test
    fun `decode tokens drops control ids and maps characters`() {
        val vocab = mapOf(15 to "A", 16 to "B", 17 to "C")
        // input_ids are int64 on the mocr_2025 decoder.
        val tokens = longArrayOf(
            MangaOcrCodec.START_TOKEN_ID.toLong(), 15, MangaOcrCodec.PAD_TOKEN_ID.toLong(),
            16, 17, MangaOcrCodec.END_TOKEN_ID.toLong(), 999,
        )
        assertEquals("ABC", MangaOcrCodec.decodeTokens(tokens, tokens.size, vocab))
    }

    @Test
    fun `normalize pixels maps black to minus one and white to plus one`() {
        val size = MangaOcrCodec.IMAGE_SIZE
        val pixels = IntArray(size * size) { 0xFFFFFFFF.toInt() } // opaque white
        val out = FloatArray(pixels.size * 3)
        MangaOcrCodec.normalizePixels(pixels, out)
        assertEquals(1f, out[0], 0.0001f)
        assertEquals(1f, out[1], 0.0001f)
        assertEquals(1f, out[2], 0.0001f)

        val black = IntArray(size * size) { 0xFF000000.toInt() }
        MangaOcrCodec.normalizePixels(black, out)
        assertEquals(-1f, out[0], 0.0001f)
        assertEquals(-1f, out[2], 0.0001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `next token rejects out of range sequence length`() {
        val logits = FloatArray(MangaOcrCodec.MAX_SEQUENCE_LENGTH * MangaOcrCodec.VOCAB_SIZE)
        MangaOcrCodec.nextToken(logits, 0) // row = -1
    }

    @Test
    fun `next token returns argmax of last row only`() {
        val logits = FloatArray(MangaOcrCodec.MAX_SEQUENCE_LENGTH * MangaOcrCodec.VOCAB_SIZE)
        // poison row 0 with a huge value for id 7; the real token is row 1 -> id 42
        logits[7] = 999f
        val row1 = 1 * MangaOcrCodec.VOCAB_SIZE
        logits[row1 + 42] = 5f
        assertEquals(42, MangaOcrCodec.nextToken(logits, 2))
    }

    @Test
    fun `original OCR stops only at EOS not PAD`() {
        assertTrue(MangaOcrCodec.isEndOfSequence(MangaOcrCodec.END_TOKEN_ID))
        assertFalse(MangaOcrCodec.isEndOfSequence(MangaOcrCodec.PAD_TOKEN_ID))
        assertFalse(MangaOcrCodec.isEndOfSequence(15))
    }

    @Test
    fun `greedy token preserves argmax and reports nonfinite logits`() {
        val valid = MangaOcrCodec.greedyToken(floatArrayOf(1f, 5f, 3f))
        assertEquals(1, valid.tokenId)
        assertFalse(valid.hasNonFinite)

        val nan = MangaOcrCodec.greedyToken(floatArrayOf(1f, Float.NaN, 3f))
        assertEquals(2, nan.tokenId)
        assertTrue(nan.hasNonFinite)

        val infinite = MangaOcrCodec.greedyToken(floatArrayOf(1f, Float.POSITIVE_INFINITY, 3f))
        assertEquals(1, infinite.tokenId)
        assertTrue(infinite.hasNonFinite)
    }

    @Test
    fun `constants match the converted mocr 2025 model`() {
        // Verified by parsing the deployed .tflite flatbuffers: encoder pixel_values [1,224,224,3],
        // decoder input_ids int64 [1,300] + encoder_hidden_states [1,197,192], logits [1,300,6144].
        assertEquals(224, MangaOcrCodec.IMAGE_SIZE)
        assertEquals(6144, MangaOcrCodec.VOCAB_SIZE)
        assertEquals(300, MangaOcrCodec.MAX_SEQUENCE_LENGTH)
        assertEquals(2, MangaOcrCodec.START_TOKEN_ID)
        assertEquals(3, MangaOcrCodec.END_TOKEN_ID)
        assertTrue(MangaOcrCodec.SPECIAL_TOKEN_THRESHOLD > MangaOcrCodec.END_TOKEN_ID)
    }
}
