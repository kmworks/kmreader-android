package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.MangaOcrCodec
import org.junit.Assert.assertEquals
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
        val tokens = intArrayOf(
            MangaOcrCodec.START_TOKEN_ID, 15, 16, 17, MangaOcrCodec.END_TOKEN_ID, 999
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
    fun `embeddings size is pinned to vocab times hidden`() {
        val expectedBytes = MangaOcrCodec.VOCAB_SIZE * MangaOcrCodec.HIDDEN_SIZE * 4
        assertEquals(18_874_368, expectedBytes)
        val bytes = ByteArray(expectedBytes)
        assertEquals(MangaOcrCodec.VOCAB_SIZE * MangaOcrCodec.HIDDEN_SIZE, MangaOcrCodec.parseEmbeddings(bytes).size)
    }

    @Test
    fun `constants match the converted mocr 2025 model`() {
        assertEquals(224, MangaOcrCodec.IMAGE_SIZE)
        assertEquals(768, MangaOcrCodec.HIDDEN_SIZE)
        assertEquals(6144, MangaOcrCodec.VOCAB_SIZE)
        assertEquals(300, MangaOcrCodec.MAX_SEQUENCE_LENGTH)
        assertEquals(2, MangaOcrCodec.START_TOKEN_ID)
        assertEquals(3, MangaOcrCodec.END_TOKEN_ID)
        assertTrue(MangaOcrCodec.SPECIAL_TOKEN_THRESHOLD > MangaOcrCodec.END_TOKEN_ID)
    }
}
