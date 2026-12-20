package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.model.ApiFormat
import com.kmworks.kmreader.core.mangatranslation.model.ModelThinkingCapability
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingCapability
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingCapabilityRegistry
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingProviderKey
import com.kmworks.kmreader.core.mangatranslation.network.TranslationProviderClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for metadata-driven thinking UI and request parameters. */
class ThinkingRequestTest {

    private val client = TranslationProviderClient()
    private val segments = listOf(1 to "こんにちは")

    @Test
    fun `thinking length maps to per-backend budgets and named efforts`() {
        assertEquals(1024, ThinkingLength.LOW.openAiBudgetTokens())
        assertEquals(4096, ThinkingLength.MEDIUM.openAiBudgetTokens())
        assertEquals(16384, ThinkingLength.XHIGH.openAiBudgetTokens())
        assertEquals(null, ThinkingLength.AUTO.openAiBudgetTokens())
        assertEquals(-1, ThinkingLength.AUTO.geminiThinkingBudget())
        assertEquals(8192, ThinkingLength.MEDIUM.geminiThinkingBudget())
        assertEquals("minimal", ThinkingLength.MINIMAL.openAiEffort())
        assertEquals("low", ThinkingLength.LOW.openAiEffort())
        assertEquals("xhigh", ThinkingLength.XHIGH.openAiEffort())
        assertEquals("max", ThinkingLength.MAX.openAiEffort())
        assertEquals(ThinkingLength.AUTO, ThinkingLength.fromPref(null))
        assertEquals(ThinkingLength.HIGH, ThinkingLength.fromPref("high"))
    }

    @Test
    fun `chat body disables thinking by default and omits it for non-reasoning models`() {
        val off = client.buildChatBody("m", "sys", segments, false, ThinkingLength.AUTO)
        assertTrue(off.contains("\"enable_thinking\":false"))
        assertFalse(off.contains("thinking_budget"))

        val on = client.buildChatBody("m", "sys", segments, true, ThinkingLength.MEDIUM)
        assertTrue(on.contains("\"enable_thinking\":true"))
        assertTrue(on.contains("\"thinking_budget\":4096"))

        val noReasoning = client.buildChatBody(
            "m", "sys", segments, true, ThinkingLength.MEDIUM, reasoningSupported = false,
        )
        assertFalse(noReasoning.contains("enable_thinking"))
        assertFalse(noReasoning.contains("thinking_budget"))

        val named = client.buildChatBody(
            "m", "sys", segments, true, ThinkingLength.MAX,
            supportedEfforts = setOf("low", "high", "max"),
        )
        assertTrue(named.contains("\"reasoning_effort\":\"max\""))
    }

    @Test
    fun `responses body follows directory efforts and runtime rejections`() {
        // Unknown third-party capability: try the protocol value, then learn from the response.
        val off = client.buildResponsesBody("m", "sys", segments, false, ThinkingLength.AUTO)
        assertTrue(off.contains("\"effort\":\"none\""))

        val rejected = client.buildResponsesBody(
            "m", "sys", segments, false, ThinkingLength.AUTO, rejectedEfforts = setOf("none"),
        )
        assertFalse(rejected.contains("reasoning"))

        // A directory effort list without none means the model cannot disable reasoning.
        val alwaysOn = client.buildResponsesBody(
            "m", "sys", segments, false, ThinkingLength.AUTO,
            supportedEfforts = setOf("low", "high", "max"),
        )
        assertFalse(alwaysOn.contains("reasoning"))

        val low = client.buildResponsesBody(
            "m", "sys", segments, true, ThinkingLength.LOW,
            supportedEfforts = setOf("low", "high", "max"),
        )
        assertTrue(low.contains("\"effort\":\"low\""))

        val unsupportedMedium = client.buildResponsesBody(
            "m", "sys", segments, true, ThinkingLength.MEDIUM,
            supportedEfforts = setOf("low", "high", "max"),
        )
        assertFalse(unsupportedMedium.contains("reasoning"))
    }

    @Test
    fun `gemini body uses thinkingBudget zero to disable and tier when enabled`() {
        val off = client.buildGeminiBody("m", "sys", segments, false, ThinkingLength.AUTO)
        assertTrue(off.contains("\"thinkingBudget\":0"))

        val on = client.buildGeminiBody("m", "sys", segments, true, ThinkingLength.LOW)
        assertTrue(on.contains("\"thinkingBudget\":1024"))

        val auto = client.buildGeminiBody("m", "sys", segments, true, ThinkingLength.AUTO)
        assertTrue(auto.contains("\"thinkingBudget\":-1"))
    }

    @Test
    fun `ui tiers follow directory metadata and observed rejections`() {
        val alwaysOn = ModelThinkingCapability(reasoning = true, efforts = listOf("low", "high", "max"))
        assertEquals(
            listOf(ThinkingLength.AUTO, ThinkingLength.LOW, ThinkingLength.HIGH, ThinkingLength.MAX),
            ThinkingCapability.supportedLengths(ApiFormat.OpenAIResponses, alwaysOn),
        )
        assertTrue(ThinkingCapability.alwaysThinks(ApiFormat.OpenAIResponses, alwaysOn, emptySet()))

        val optional = ModelThinkingCapability(
            reasoning = true,
            efforts = listOf("none", "minimal", "low", "medium", "high"),
        )
        assertFalse(ThinkingCapability.alwaysThinks(ApiFormat.OpenAIResponses, optional, emptySet()))
        assertTrue(ThinkingCapability.supportedLengths(ApiFormat.OpenAIResponses, optional)
            .contains(ThinkingLength.MINIMAL))

        assertEquals(
            listOf(ThinkingLength.AUTO, ThinkingLength.HIGH, ThinkingLength.MAX),
            ThinkingCapability.supportedLengths(ApiFormat.OpenAIResponses, alwaysOn, setOf("low")),
        )
        assertTrue(ThinkingCapability.alwaysThinks(
            ApiFormat.OpenAIResponses, ModelThinkingCapability(reasoning = true), setOf("none"),
        ))
        assertTrue(ThinkingCapability.supportedLengths(
            ApiFormat.OpenAIResponses, ModelThinkingCapability(reasoning = false),
        ).isEmpty())
    }

    @Test
    fun `runtime registry learns rejected efforts and parses the server envelope`() {
        ThinkingCapabilityRegistry.clear()
        val key = ThinkingProviderKey("https://example.test/v1", ApiFormat.OpenAIResponses, "model")
        assertTrue(ThinkingCapabilityRegistry.recordRejectedEffort(key, "none"))
        assertFalse(ThinkingCapabilityRegistry.recordRejectedEffort(key, "none"))
        assertTrue(ThinkingCapabilityRegistry.capability(key).alwaysThinks)

        val body = """{"error":{"message":"invalid_request_error: reasoning.effort value \"none\" is not supported"}}"""
        assertEquals("none", TranslationProviderClient.unsupportedReasoningEffort(body))
        assertEquals(null, TranslationProviderClient.unsupportedReasoningEffort("unrelated error"))
        ThinkingCapabilityRegistry.clear()
    }
}
