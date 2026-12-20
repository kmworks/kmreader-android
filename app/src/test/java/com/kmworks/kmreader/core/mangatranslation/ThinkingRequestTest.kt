package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import com.kmworks.kmreader.core.mangatranslation.network.TranslationProviderClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the reasoning/thinking request parameters (jedzqer PayloadBuilder parity). */
class ThinkingRequestTest {

    private val client = TranslationProviderClient()
    private val segments = listOf(1 to "こんにちは")

    @Test
    fun `thinking length maps to per-backend budgets`() {
        assertEquals(1024, ThinkingLength.LOW.openAiBudgetTokens())
        assertEquals(4096, ThinkingLength.MEDIUM.openAiBudgetTokens())
        assertEquals(16384, ThinkingLength.XHIGH.openAiBudgetTokens())
        assertEquals(null, ThinkingLength.AUTO.openAiBudgetTokens())
        assertEquals(-1, ThinkingLength.AUTO.geminiThinkingBudget())
        assertEquals(8192, ThinkingLength.MEDIUM.geminiThinkingBudget())
        assertEquals("low", ThinkingLength.LOW.openAiEffort())
        assertEquals("medium", ThinkingLength.MEDIUM.openAiEffort())
        assertEquals(null, ThinkingLength.AUTO.openAiEffort())
        assertEquals(ThinkingLength.AUTO, ThinkingLength.fromPref(null))
        assertEquals(ThinkingLength.HIGH, ThinkingLength.fromPref("high"))
    }

    @Test
    fun `chat body disables thinking by default and budgets when enabled`() {
        val off = client.buildChatBody("m", "sys", segments, enableThinking = false, thinkingLength = ThinkingLength.AUTO)
        assertTrue(off.contains("\"enable_thinking\":false"))
        assertFalse(off.contains("thinking_budget"))

        val on = client.buildChatBody("m", "sys", segments, enableThinking = true, thinkingLength = ThinkingLength.MEDIUM)
        assertTrue(on.contains("\"enable_thinking\":true"))
        assertTrue(on.contains("\"thinking_budget\":4096"))

        // AUTO enabled -> switch on but no explicit budget (server default decides).
        val auto = client.buildChatBody("m", "sys", segments, enableThinking = true, thinkingLength = ThinkingLength.AUTO)
        assertTrue(auto.contains("\"enable_thinking\":true"))
        assertFalse(auto.contains("thinking_budget"))
    }

    @Test
    fun `responses body uses effort none to disable and a level when enabled`() {
        val off = client.buildResponsesBody("m", "sys", segments, enableThinking = false, thinkingLength = ThinkingLength.AUTO)
        assertTrue(off.contains("\"effort\":\"none\""))

        val on = client.buildResponsesBody("m", "sys", segments, enableThinking = true, thinkingLength = ThinkingLength.LOW)
        assertTrue(on.contains("\"effort\":\"low\""))

        val auto = client.buildResponsesBody("m", "sys", segments, enableThinking = true, thinkingLength = ThinkingLength.AUTO)
        assertFalse(auto.contains("reasoning"))
    }

    @Test
    fun `gemini body uses thinkingBudget zero to disable and tier when enabled`() {
        val off = client.buildGeminiBody("m", "sys", segments, enableThinking = false, thinkingLength = ThinkingLength.AUTO)
        assertTrue(off.contains("\"thinkingBudget\":0"))

        val on = client.buildGeminiBody("m", "sys", segments, enableThinking = true, thinkingLength = ThinkingLength.LOW)
        assertTrue(on.contains("\"thinkingBudget\":1024"))

        val auto = client.buildGeminiBody("m", "sys", segments, enableThinking = true, thinkingLength = ThinkingLength.AUTO)
        assertTrue(auto.contains("\"thinkingBudget\":-1"))
    }
}
