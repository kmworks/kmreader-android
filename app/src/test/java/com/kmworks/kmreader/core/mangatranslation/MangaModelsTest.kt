package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.model.PageTranslationKey
import com.kmworks.kmreader.core.mangatranslation.model.RegionLabel
import com.kmworks.kmreader.core.mangatranslation.model.TranslationPreferences
import com.kmworks.kmreader.core.mangatranslation.model.modelSignature
import com.kmworks.kmreader.core.mangatranslation.model.providerSignature
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests for the cache-identity contract — no Android/Room needed. */
class MangaModelsTest {

    private fun key(
        instance: String = "local#1",
        book: String = "book-1",
        page: Int = 3,
        split: String = PageTranslationKey.SPLIT_SINGLE,
        rotation: Int = 0,
        crop: String = "disabled",
        model: String = "modelA",
        provider: String = "providerA",
    ) = PageTranslationKey(instance, book, page, split, rotation, crop, model, provider)

    @Test
    fun `same inputs produce the same cache key`() {
        assertEquals(key().cacheKey(), key().cacheKey())
    }

    @Test
    fun `every geometry and identity dimension changes the key`() {
        val base = key().cacheKey()
        assertNotEquals(base, key(instance = "https://server#user").cacheKey())
        assertNotEquals(base, key(book = "book-2").cacheKey())
        assertNotEquals(base, key(page = 4).cacheKey())
        assertNotEquals(base, key(split = PageTranslationKey.half(1)).cacheKey())
        assertNotEquals(base, key(rotation = 90).cacheKey())
        assertNotEquals(base, key(crop = "auto").cacheKey())
        assertNotEquals(base, key(model = "modelB").cacheKey())
        assertNotEquals(base, key(provider = "providerB").cacheKey())
    }

    @Test
    fun `half splits 0 and 1 have distinct keys`() {
        assertNotEquals(key(split = PageTranslationKey.half(0)).cacheKey(), key(split = PageTranslationKey.half(1)).cacheKey())
    }

    @Test
    fun `model signature changes when either model changes`() {
        val base = modelSignature("detA", "ocrA")
        assertEquals(base, modelSignature("detA", "ocrA"))
        assertNotEquals(base, modelSignature("detB", "ocrA"))
        assertNotEquals(base, modelSignature("detA", "ocrB"))
    }

    @Test
    fun `provider signature includes language pair`() {
        val base = providerSignature("openai", "gpt-4o", "ja", "zh")
        assertNotEquals(base, providerSignature("openai", "gpt-4o", "ko", "zh"))
        assertNotEquals(base, providerSignature("openai", "gpt-4o-mini", "ja", "zh"))
    }

    @Test
    fun `provider signature includes every translation-affecting setting`() {
        val base = providerSignature(
            "openai", "gpt-4o", "ja", "zh",
            baseUrl = "https://api.example.com/v1",
            format = "OpenAICompatible",
            contextSignature = "Title: A",
            customPrompt = "Keep honorifics",
            enableThinking = true,
            thinkingLength = "high",
        )
        assertNotEquals(base, providerSignature("openai", "gpt-4o", "ja", "zh"))
        assertNotEquals(
            base,
            providerSignature(
                "openai", "gpt-4o", "ja", "zh",
                baseUrl = "https://other.example.com/v1", format = "OpenAICompatible",
                contextSignature = "Title: A", customPrompt = "Keep honorifics",
                enableThinking = true, thinkingLength = "high",
            ),
        )
        assertNotEquals(
            base,
            providerSignature(
                "openai", "gpt-4o", "ja", "zh",
                baseUrl = "https://api.example.com/v1", format = "OpenAIResponses",
                contextSignature = "Title: A", customPrompt = "Keep honorifics",
                enableThinking = true, thinkingLength = "high",
            ),
        )
        assertNotEquals(
            base,
            providerSignature(
                "openai", "gpt-4o", "ja", "zh",
                baseUrl = "https://api.example.com/v1", format = "OpenAICompatible",
                contextSignature = "Title: B", customPrompt = "Keep honorifics",
                enableThinking = true, thinkingLength = "high",
            ),
        )
        assertNotEquals(
            base,
            providerSignature(
                "openai", "gpt-4o", "ja", "zh",
                baseUrl = "https://api.example.com/v1", format = "OpenAICompatible",
                contextSignature = "Title: A", customPrompt = "Use different names",
                enableThinking = true, thinkingLength = "high",
            ),
        )
        assertNotEquals(
            base,
            providerSignature(
                "openai", "gpt-4o", "ja", "zh",
                baseUrl = "https://api.example.com/v1", format = "OpenAICompatible",
                contextSignature = "Title: A", customPrompt = "Keep honorifics",
                enableThinking = false, thinkingLength = "high",
            ),
        )
    }

    @Test
    fun `provider signature normalizes endpoint and prompt whitespace`() {
        val base = providerSignature(
            "openai", "gpt-4o", "ja", "zh",
            baseUrl = "https://api.example.com/v1", customPrompt = "Keep honorifics",
        )
        assertEquals(
            base,
            providerSignature(
                "openai", "gpt-4o", "ja", "zh",
                baseUrl = " https://api.example.com/v1/ ", customPrompt = "  Keep honorifics  ",
            ),
        )
    }

    @Test
    fun `legacy preferences preserve automatic translation behavior`() {
        val decoded = Json.Default.decodeFromString<TranslationPreferences>(
            """{"enabled":true,"sourceLanguage":"ja","targetLanguage":"zh-CN"}""",
        )
        assertTrue(decoded.autoTranslate)
        assertTrue(decoded.bookTranslationOverrides.isEmpty())
    }

    @Test
    fun `book translation overrides survive preferences serialization`() {
        val original = TranslationPreferences(
            bookTranslationOverrides = mapOf("book-on" to true, "book-off" to false),
        )
        val decoded = Json.Default.decodeFromString<TranslationPreferences>(
            Json.Default.encodeToString(original),
        )
        assertEquals(original.bookTranslationOverrides, decoded.bookTranslationOverrides)
    }

    @Test
    fun `region label maps raw detector ids and rejects unknowns`() {
        assertEquals(RegionLabel.Bubble, RegionLabel.fromRaw(0))
        assertEquals(RegionLabel.TextBubble, RegionLabel.fromRaw(1))
        assertEquals(RegionLabel.TextFree, RegionLabel.fromRaw(2))
        assertNull(RegionLabel.fromRaw(3))
    }
}
