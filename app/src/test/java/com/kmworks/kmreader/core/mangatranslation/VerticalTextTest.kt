package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.model.VerticalText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the vertical-text normalization and column layout (ports of iOS MangaVerticalTextCompositor). */
class VerticalTextTest {

    @Test
    fun `halfwidth tokens and punctuation become fullwidth then vertical forms`() {
        // Full pipeline: "..." -> ellipsis -> vertical ellipsis form; "..." is not the final glyph.
        assertEquals("すごい︙", VerticalText.normalize("すごい..."))
        // Android has no CoreText vertical shaping, so ！？ also map to their vertical forms (jedzqer).
        assertEquals("本当︕", VerticalText.normalize("本当!"))
        assertEquals("何︖", VerticalText.normalize("何?"))
        // "--" -> em dash -> vertical em dash form.
        assertEquals("あ︱い", VerticalText.normalize("あ--い"))
    }

    @Test
    fun `cjk punctuation and brackets map to vertical forms`() {
        assertEquals("︑", VerticalText.normalize("、"))
        assertEquals("︒", VerticalText.normalize("。"))
        assertEquals("︵", VerticalText.normalize("（"))
        assertEquals("︶", VerticalText.normalize("）"))
        assertEquals("︽", VerticalText.normalize("《"))
        assertEquals("︾", VerticalText.normalize("》"))
        assertEquals("︱", VerticalText.normalize("ー")) // long vowel mark becomes a vertical bar
    }

    @Test
    fun `dashes ellipsis and quotes map to vertical presentation forms`() {
        assertEquals("︱", VerticalText.normalize("—"))
        assertEquals("︲", VerticalText.normalize("–"))
        assertEquals("︙", VerticalText.normalize("…"))
        assertEquals("﹃", VerticalText.normalize("“"))
        assertEquals("﹄", VerticalText.normalize("”"))
    }

    @Test
    fun `ascii apostrophe is preserved but standalone quote becomes vertical form`() {
        assertEquals("don’t", VerticalText.normalize("don’t"))
        assertEquals("﹂", VerticalText.normalize("’"))
    }

    @Test
    fun `consecutive CJK exclamation question collapse into one cell`() {
        assertEquals("⁉︎", VerticalText.normalize("！？"))
        assertEquals("‼︎", VerticalText.normalize("！！"))
        assertEquals("⁈", VerticalText.normalize("？！"))
    }

    @Test
    fun `columns split by count without breaking surrogate pairs`() {
        val text = "あいうえおかきくけこ" // 10 chars
        val cols = VerticalText.columns(text, 3)
        assertEquals(listOf("あいう", "えおか", "きくけ", "こ"), cols)
        // An emoji (surrogate pair) must never be split across columns.
        val emoji = "😀😀😀😀"
        val emojiCols = VerticalText.columns(emoji, 2)
        assertEquals(2, emojiCols.size)
        emojiCols.forEach { assertEquals(2, it.codePointCount(0, it.length)) }
    }

    @Test
    fun `columns of empty or zero budget degrade gracefully`() {
        assertEquals(listOf(""), VerticalText.columns("", 3))
        assertEquals(listOf("abc"), VerticalText.columns("abc", 0))
    }

    @Test
    fun `fitted font size shrinks when text overflows a narrow bubble`() {
        val long = "あ".repeat(60)
        val bigBubble = VerticalText.fittedFontSize(long, 400f, 800f)
        val smallBubble = VerticalText.fittedFontSize(long, 60f, 120f)
        assertTrue(smallBubble <= bigBubble)
        assertTrue(smallBubble >= 8f)
    }

    @Test
    fun `fitted font size handles degenerate geometry`() {
        assertEquals(12f, VerticalText.fittedFontSize("あ", 0f, 100f))
        assertEquals(12f, VerticalText.fittedFontSize("", 100f, 100f))
    }
}
