package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.model.MangaTranslationLanguage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for language resolution/matching (iOS MangaTranslationLanguage). */
class MangaTranslationLanguageTest {

    @Test
    fun `same language matches including variants`() {
        assertTrue(MangaTranslationLanguage.isSameLanguage("zh", "zh-CN"))
        assertTrue(MangaTranslationLanguage.isSameLanguage("zh-CN", "zh-TW"))
        assertTrue(MangaTranslationLanguage.isSameLanguage("ja", "ja"))
        assertTrue(MangaTranslationLanguage.isSameLanguage("en_US", "en-GB")) // underscore + region
        assertFalse(MangaTranslationLanguage.isSameLanguage("ja", "zh"))
        assertFalse(MangaTranslationLanguage.isSameLanguage("ja", null))
    }

    @Test
    fun `source prefers series metadata then default then japanese`() {
        // Series language wins over the user's default.
        assertEquals("zh-CN", MangaTranslationLanguage.resolveSource("zh-CN", "ja"))
        // No series language -> the user's default.
        assertEquals("ja", MangaTranslationLanguage.resolveSource(null, "ja"))
        assertEquals("ko", MangaTranslationLanguage.resolveSource("  ", "ko"))
        // Neither -> Japanese.
        assertEquals("ja", MangaTranslationLanguage.resolveSource(null, null))
    }

    @Test
    fun `target falls back to device locale`() {
        assertEquals("zh", MangaTranslationLanguage.resolveTarget("zh", Locale.JAPAN))
        // No preference -> device locale's language.
        assertEquals("ja", MangaTranslationLanguage.resolveTarget(null, Locale.JAPAN))
        assertEquals("en", MangaTranslationLanguage.resolveTarget(null, Locale.US))
    }

    @Test
    fun `normalized and primary code`() {
        assertEquals("zh-CN", MangaTranslationLanguage.normalized(" zh_CN "))
        assertNull(MangaTranslationLanguage.normalized("  "))
        assertNull(MangaTranslationLanguage.normalized(null))
        assertEquals("zh", MangaTranslationLanguage.primaryCode("zh-CN"))
        assertEquals("ja", MangaTranslationLanguage.primaryCode("ja"))
    }

    @Test
    fun `vertical layout only for chinese and japanese`() {
        assertTrue(MangaTranslationLanguage.supportsVerticalLayout("ja"))
        assertTrue(MangaTranslationLanguage.supportsVerticalLayout("zh-CN"))
        assertTrue(MangaTranslationLanguage.supportsVerticalLayout("zh"))
        assertFalse(MangaTranslationLanguage.supportsVerticalLayout("en"))
        assertFalse(MangaTranslationLanguage.supportsVerticalLayout("ko"))
    }

    @Test
    fun `picker codes include full catalogue plus system and current`() {
        val codes = MangaTranslationLanguage.pickerCodes("zh-TW", Locale.JAPAN)
        assertTrue(codes.containsAll(listOf("en", "zh", "zh-CN", "zh-TW", "ja", "ko", "fr", "de", "vi", "is")))
        assertTrue(codes.size >= 42) // full catalogue, not just five
        assertTrue(codes.contains("zh-TW")) // current selection kept
        assertTrue(codes.contains("ja")) // system target (Japan)
        val legacy = MangaTranslationLanguage.pickerCodes("zh", Locale.SIMPLIFIED_CHINESE)
        assertTrue(legacy.contains("zh"))
        assertTrue(legacy.contains("zh-CN"))
        assertTrue(legacy.contains("zh-TW"))
        assertEquals(codes.distinct().size, codes.size) // de-duplicated
    }

    @Test
    fun `display name is localized`() {
        assertEquals("中文", MangaTranslationLanguage.displayName("zh", Locale.SIMPLIFIED_CHINESE))
        assertEquals("日语", MangaTranslationLanguage.displayName("ja", Locale.SIMPLIFIED_CHINESE))
        assertEquals("Japanese", MangaTranslationLanguage.displayName("ja", Locale.ENGLISH))
        assertEquals("中文（简体）", MangaTranslationLanguage.displayName("zh-CN", Locale.SIMPLIFIED_CHINESE))
        assertEquals("中文（繁体）", MangaTranslationLanguage.displayName("zh-TW", Locale.SIMPLIFIED_CHINESE))
        assertEquals("Chinese (Traditional)", MangaTranslationLanguage.displayName("zh-TW", Locale.ENGLISH))
        assertEquals("", MangaTranslationLanguage.displayName("", Locale.ENGLISH))
    }
}
