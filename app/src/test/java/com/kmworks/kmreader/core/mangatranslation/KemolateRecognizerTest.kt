package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.OnnxKemolateRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test

/** JVM tests for the Kemolate OCR recognizer's vocabulary contract. */
class KemolateRecognizerTest {

    @Test
    fun `tokenizer json vocab is inverted to id to token`() {
        // A minimal HuggingFace tokenizer.json shape: model.vocab maps token -> id.
        val json = """
            {"model": {"vocab": {"[PAD]": 0, "[UNK]": 1, "[CLS]": 2, "[SEP]": 3, "[MASK]": 4,
             "<unused0>": 5, "あ": 6, "한": 7, "中": 8}}}
        """.trimIndent()
        val vocab = OnnxKemolateRecognizer.parseTokenizerVocab(json)
        assertEquals(9, vocab.size)
        assertEquals("[PAD]", vocab[0])
        assertEquals("[CLS]", vocab[2]) // BOS
        assertEquals("[SEP]", vocab[3]) // EOS
        assertEquals("あ", vocab[6])
        assertEquals("한", vocab[7])
        assertEquals("中", vocab[8])
    }
}
