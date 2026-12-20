package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.network.MangaTranslationPrompt
import com.kmworks.kmreader.core.mangatranslation.network.ParseResult
import com.kmworks.kmreader.core.mangatranslation.network.TranslationResponseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the translation response id matching + positional fallback. */
class TranslationResponseParserTest {

    @Test
    fun `exact id match succeeds`() {
        val content = """{"translations":[{"id":1,"text":"你好"},{"id":2,"text":"世界"}]}"""
        val result = TranslationResponseParser.parse(content, setOf(1, 2))
        assertTrue(result is ParseResult.Success)
        assertEquals(listOf(1, 2), (result as ParseResult.Success).blocks.map { it.id })
    }

    @Test
    fun `renumbered ids with matching count fall back to positional mapping`() {
        // Model returned ids 0,1 instead of the requested 1,2 — same count, so map by position.
        val content = """{"translations":[{"id":0,"text":"你好"},{"id":1,"text":"世界"}]}"""
        val result = TranslationResponseParser.parse(content, setOf(1, 2))
        assertTrue(result is ParseResult.Success)
        val blocks = (result as ParseResult.Success).blocks
        assertEquals(listOf(1, 2), blocks.map { it.id })
        assertEquals(listOf("你好", "世界"), blocks.map { it.text })
    }

    @Test
    fun `count mismatch still fails`() {
        // Only 2 of the 3 expected translations came back — a dropped segment must not shift text.
        val content = """{"translations":[{"id":1,"text":"你好"},{"id":2,"text":"世界"}]}"""
        val result = TranslationResponseParser.parse(content, setOf(1, 2, 3))
        assertTrue(result is ParseResult.Failure)
    }

    @Test
    fun `duplicate ids fail`() {
        val content = """{"translations":[{"id":1,"text":"a"},{"id":1,"text":"b"}]}"""
        val result = TranslationResponseParser.parse(content, setOf(1, 2))
        assertTrue(result is ParseResult.Failure)
    }

    @Test
    fun `prompt example starts at 1 and forbids renumbering`() {
        val prompt = MangaTranslationPrompt.systemPrompt("ja", "zh")
        assertTrue(prompt.contains("\"id\":1"))
        assertTrue(prompt.contains("do NOT renumber"))
    }

    @Test
    fun `string ids are accepted as numbers`() {
        // Some models emit "id":"1" (a numeric string) instead of "id":1 — must not fail the envelope.
        val content = """{"translations":[{"id":"1","text":"你好"},{"id":"2","text":"世界"}]}"""
        val result = TranslationResponseParser.parse(content, setOf(1, 2))
        assertTrue(result is ParseResult.Success)
        assertEquals(listOf(1, 2), (result as ParseResult.Success).blocks.map { it.id })
    }
}
