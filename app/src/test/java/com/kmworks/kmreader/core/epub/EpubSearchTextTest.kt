package com.kmworks.kmreader.core.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Literal matching and source-range behavior shared with the iOS EPUB search implementation. */
class EpubSearchTextTest {
    @Test
    fun `matching is case insensitive and whitespace insensitive`() {
        val source = "  Hello\n\tWORLD again "
        val text = EpubSearchText(source)
        val match = text.matches(EpubSearchText("hello world").text).single()
        assertEquals(0, match.first)
        assertEquals("Hello\n\tWORLD", text.sourceRange(match)?.let(source::substring))
    }

    @Test
    fun `canonically equivalent text matches and maps to the original range`() {
        val source = "A cafe\u0301 latte"
        val text = EpubSearchText(source)
        val match = text.matches(EpubSearchText("CAFÉ").text).single()

        assertEquals("cafe\u0301", text.sourceRange(match)?.let(source::substring))
    }

    @Test
    fun `full case folding handles sharp s and Greek final sigma`() {
        assertEquals(1, EpubSearchText("Straße").matches(EpubSearchText("STRASSE").text).size)
        assertEquals(1, EpubSearchText("ΟΣ").matches(EpubSearchText("ος").text).size)
    }

    @Test
    fun `soft hyphens disappear without losing emoji source ranges`() {
        val source = "📚 co\u00ADoperate 📚"
        val text = EpubSearchText(source)
        val match = text.matches("cooperate").single()

        assertEquals("co\u00ADoperate", text.sourceRange(match)?.let(source::substring))
    }

    @Test
    fun `locator context distinguishes repeated occurrences`() {
        val source = "alpha target beta target gamma"
        val compact = EpubSearchText(source, ignoringWhitespace = true)
        val quote = EpubSearchText("target", ignoringWhitespace = true).text
        val location = EpubTextLocation(
            quote = quote,
            prefix = "beta",
            suffix = "gamma",
            offset = 0,
        )

        val resolved = EpubSearchText.resolve(location, source)
        assertEquals("target", resolved?.let(source::substring))
        assertEquals(source.lastIndexOf("target"), resolved?.first)
        assertEquals(2, compact.matches(quote).size)
    }

    @Test
    fun `offset breaks an exact context tie between overlapping candidates`() {
        val location = EpubTextLocation(quote = "aa", prefix = "", suffix = "", offset = 1)

        assertEquals(1, EpubSearchText.resolve(location, "aaaa")?.first)
    }

    @Test
    fun `an empty query never matches`() {
        assertEquals(emptyList<IntRange>(), EpubSearchText("chapter").matches(""))
        assertNull(EpubSearchText("chapter").sourceRange(0 until 0))
    }

    @Test
    fun `CJK phrases do not need inserted spaces`() {
        assertEquals(1, EpubSearchText("简体中文搜索").matches("文搜").size)
    }

    @Test
    fun `resolver rejects text that is no longer present`() {
        val location = EpubTextLocation("missing", "", "", 0)
        assertNull(EpubSearchText.resolve(location, "replacement"))
    }

    @Test
    fun `normalization stays useful for mixed scripts`() {
        assertNotNull(EpubSearchText("Reading 📚 Straße").matches("reading 📚 strasse").singleOrNull())
    }
}
