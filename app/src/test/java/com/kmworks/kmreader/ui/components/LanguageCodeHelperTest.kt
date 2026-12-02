package com.kmworks.kmreader.ui.components

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LanguageCodeHelperTest {

    @Test
    fun localizesLanguageForTheDisplayLocale() {
        assertEquals("Chinese", languageDisplayName("zh", Locale.ENGLISH))
        assertEquals("英语", languageDisplayName("en", Locale.SIMPLIFIED_CHINESE))
    }

    @Test
    fun includesRegionAndAcceptsUnderscoreIdentifiers() {
        assertEquals("English (United States)", languageDisplayName("en_US", Locale.ENGLISH))
    }

    @Test
    fun distinguishesScriptAndRegionVariants() {
        assertNotEquals(
            languageDisplayName("zh-Hans", Locale.ENGLISH),
            languageDisplayName("zh-Hant", Locale.ENGLISH),
        )
        assertNotEquals(
            languageDisplayName("pt-BR", Locale.ENGLISH),
            languageDisplayName("pt-PT", Locale.ENGLISH),
        )
    }

    @Test
    fun pickerOptionsMatchTheIosOrderAndIncludeNone() {
        assertEquals(41, languagePickerOptions.size)
        assertEquals("", languagePickerOptions.first())
        assertEquals("en", languagePickerOptions[1])
        assertEquals("is", languagePickerOptions.last())
    }

    @Test
    fun preservesBlankAndInvalidValues() {
        assertEquals("", languageDisplayName("", Locale.ENGLISH))
        assertEquals("not a tag", languageDisplayName("not a tag", Locale.ENGLISH))
    }
}
