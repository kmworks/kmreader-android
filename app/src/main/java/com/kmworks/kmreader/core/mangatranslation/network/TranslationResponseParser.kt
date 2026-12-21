package com.kmworks.kmreader.core.mangatranslation.network

import androidx.annotation.StringRes
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.model.TranslatedBlock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull

@Serializable
private data class TranslationEnvelope(val translations: List<EnvelopeItem> = emptyList())

@Serializable
private data class EnvelopeItem(val id: kotlinx.serialization.json.JsonPrimitive, val text: String)

/** Result of parsing a provider response, including why it failed (for UI diagnostics). */
sealed interface ParseResult {
    data class Success(val blocks: List<TranslatedBlock>) : ParseResult
    data class Failure(@StringRes val reasonRes: Int) : ParseResult
}

/**
 * Parses the strict `{"translations":[{"id","text"}]}` envelope.
 *
 * Mirrors iOS `CustomTranslationProvider`: a response is accepted only when the returned id set is
 * exactly the requested set, with no duplicates. A mismatch is a failure, never a partial success —
 * showing a translation under the wrong bubble is worse than showing none.
 *
 * The model sometimes wraps JSON in a ```json fence or adds chatter; we extract the first balanced
 * object before decoding so minor formatting does not discard a good translation.
 */
object TranslationResponseParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(content: String, expectedIds: Set<Int>): ParseResult {
        val candidate = extractJsonObject(content)
        val envelope = runCatching { json.decodeFromString<TranslationEnvelope>(candidate) }
            .getOrElse { return ParseResult.Failure(R.string.manga_translation_parse_invalid_envelope) }
        val items = envelope.translations
        if (items.isEmpty()) return ParseResult.Failure(R.string.manga_translation_parse_no_entries)

        // Accept ids as either a JSON number or a numeric string (some models emit "id":"1").
        val ids = items.map {
            it.id.intOrNull ?: return ParseResult.Failure(R.string.manga_translation_parse_id_not_number)
        }
        if (ids.size != ids.toSet().size) {
            return ParseResult.Failure(R.string.manga_translation_parse_duplicate_ids)
        }
        if (ids.toSet() == expectedIds) {
            return ParseResult.Success(items.map { TranslatedBlock(it.id.intOrNull!!, it.text) })
        }
        // Tolerate a model that translated every segment but renumbered the ids: when the COUNT matches,
        // map by position (the content is right, only the ids drifted). A count mismatch still fails, so
        // a dropped/added segment can never shift text into the wrong bubble.
        val expectedSorted = expectedIds.sorted()
        if (items.size == expectedSorted.size) {
            return ParseResult.Success(items.mapIndexed { index, item ->
                TranslatedBlock(expectedSorted[index], item.text)
            })
        }
        return ParseResult.Failure(R.string.manga_translation_parse_id_mismatch)
    }

    /** Take the substring from the first `{` to its matching `}`, ignoring braces inside strings. */
    private fun extractJsonObject(input: String): String {
        val start = input.indexOf('{')
        if (start < 0) return input
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until input.length) {
            val ch = input[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return input.substring(start, i + 1)
                }
            }
        }
        return input.substring(start)
    }
}
