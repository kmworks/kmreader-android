package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.network.MangaTranslationPrompt
import com.kmworks.kmreader.core.mangatranslation.network.ParseResult
import com.kmworks.kmreader.core.mangatranslation.network.TranslationResponseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationNetworkTest {

    @Test
    fun `parser accepts a strict envelope`() {
        val result = TranslationResponseParser.parse(
            """{"translations":[{"id":0,"text":"你好"},{"id":1,"text":"再见"}]}""",
            setOf(0, 1),
        )
        assertTrue(result is ParseResult.Success)
        result as ParseResult.Success
        assertEquals(2, result.blocks.size)
        assertEquals("你好", result.blocks[0].text)
    }

    @Test
    fun `parser unwraps a fenced json response`() {
        val result = TranslationResponseParser.parse(
            "```json\n{\"translations\":[{\"id\":0,\"text\":\"ok\"}]}\n```",
            setOf(0),
        )
        assertTrue(result is ParseResult.Success)
    }

    @Test
    fun `parser maps renumbered ids by position when every segment is present`() {
        val result = TranslationResponseParser.parse(
            """{"translations":[{"id":0,"text":"a"},{"id":5,"text":"b"}]}""",
            setOf(0, 1),
        )
        assertTrue(result is ParseResult.Success)
        result as ParseResult.Success
        assertEquals(listOf(0, 1), result.blocks.map { it.id })
        assertEquals(listOf("a", "b"), result.blocks.map { it.text })
    }

    @Test
    fun `parser rejects duplicate ids`() {
        val result = TranslationResponseParser.parse(
            """{"translations":[{"id":0,"text":"a"},{"id":0,"text":"b"}]}""",
            setOf(0, 1),
        )
        assertTrue(result is ParseResult.Failure)
    }

    @Test
    fun `parser rejects missing ids`() {
        val result = TranslationResponseParser.parse(
            """{"translations":[{"id":0,"text":"a"}]}""",
            setOf(0, 1),
        )
        assertTrue(result is ParseResult.Failure)
    }

    @Test
    fun `parser rejects garbage`() {
        val result = TranslationResponseParser.parse("not json at all", setOf(0))
        assertTrue(result is ParseResult.Failure)
    }

    @Test
    fun `user payload escapes special characters`() {
        val payload = MangaTranslationPrompt.userPayload(listOf(0 to "他说\"你好\"\n第二行"))
        assertTrue(payload.contains("\\\"你好\\\""))
        assertTrue(payload.contains("\\n"))
        assertTrue(payload.startsWith("{\"segments\":[{\"id\":0"))
    }

    @Test
    fun `system prompt mandates strict json and every id`() {
        val prompt = MangaTranslationPrompt.systemPrompt("ja", "zh")
        assertTrue(prompt.contains("Japanese"))
        assertTrue(prompt.contains("Chinese"))
        assertTrue(prompt.contains("\"translations\""))
        assertTrue(prompt.contains("exactly once"))
    }
}
