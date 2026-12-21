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
        assertEquals(listOf("don’t"), VerticalText.columns("don’t", 10))
        assertEquals(listOf("﹂"), VerticalText.columns("’", 10))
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
    fun `closing punctuation hangs from previous glyph instead of opening a column`() {
        assertEquals(
            listOf("テス", "ト︑次"),
            VerticalText.columns("テスト、次", 3),
        )
        val oneRow = VerticalText.breakText("要。次", 1)
        assertEquals(listOf("要︒", "次"), VerticalText.columns("要。次", 1))
        assertEquals(2, oneRow.usedRows)
    }

    @Test
    fun `opening brackets travel with following glyph`() {
        assertEquals(listOf("テス", "ト", "﹁甲"), VerticalText.columns("テスト「甲", 2))
        assertEquals(listOf("﹁﹃甲"), VerticalText.columns("「『甲", 2))
    }

    @Test
    fun `latin words numbers and combining marks stay in one column`() {
        assertEquals(listOf("甲", "ABC"), VerticalText.columns("甲ABC", 3))
        assertEquals(listOf("価格は", "1︐200", "円"), VerticalText.columns("価格は1,200円", 3))
        val combined = VerticalText.breakText("か\u3099き", 1)
        assertEquals(listOf("か\u3099", "き"), combined.glyphs.map { it.text })
    }

    @Test
    fun `word clusters stay whole at every row budget`() {
        for (rows in 1..8) {
            val result = VerticalText.breakText("ABCDEF。", rows)
            assertEquals(1, result.columns)
            assertEquals(7, result.usedRows)
        }
    }

    @Test
    fun `final containment scale is uniform and never enlarges`() {
        assertEquals(0.5f, VerticalText.containmentScale(100f, 80f, 200f, 100f))
        assertEquals(1f, VerticalText.containmentScale(100f, 80f, 50f, 40f))
        assertEquals(1f, VerticalText.containmentScale(100f, 80f, 0f, 0f))
    }

    @Test
    fun `fitted font size handles degenerate geometry`() {
        assertEquals(12f, VerticalText.fittedFontSize("あ", 0f, 100f))
        assertEquals(12f, VerticalText.fittedFontSize("", 100f, 100f))
    }
}
