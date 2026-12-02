package com.kmworks.kmreader.core.epub

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import org.jsoup.Jsoup

/**
 * Searches a cached EPUB one spine item at a time. The caller owns the IO dispatcher and reading
 * order; this object only memoizes extracted chapter text for subsequent queries in the session.
 * No network fallback lives here: full-book search deliberately requires the downloaded archive.
 */
internal class EpubSearchService(
    private val readResource: (href: String) -> ByteArray?,
) {
    private val texts = mutableMapOf<String, String>()

    fun search(
        chapter: EpubChapter,
        query: String,
        isCancelled: () -> Boolean = { false },
    ): List<EpubSearchResult> {
        if (isCancelled()) throw kotlinx.coroutines.CancellationException("EPUB search cancelled")
        val source = texts.getOrPut(chapter.href) {
            val data = readResource(chapter.href)
                ?: throw IOException("Chapter is missing from the cached EPUB: ${chapter.href}")
            val document = Jsoup.parse(decodeEpubSearchText(data), chapter.href)
            document.select("script, style, head, template, rt, rp, [hidden]").remove()
            document.body()?.text().orEmpty()
        }
        val normalized = EpubSearchText(source)
        val compact = EpubSearchText(source, ignoringWhitespace = true)
        val needle = EpubSearchText(query.trim()).text
        return normalized.matches(needle, isCancelled = isCancelled).mapNotNull { match ->
            if (isCancelled()) throw kotlinx.coroutines.CancellationException("EPUB search cancelled")
            val range = normalized.sourceRange(match) ?: return@mapNotNull null
            val prefix = source.substring((range.first - 60).coerceAtLeast(0), range.first)
            val suffix = source.substring(range.last + 1, (range.last + 61).coerceAtMost(source.length))
            val quote = source.substring(range)
            EpubSearchResult(
                chapterIndex = chapter.index,
                chapterTitle = chapter.title,
                location = EpubTextLocation(
                    quote = EpubSearchText(quote, ignoringWhitespace = true).text,
                    prefix = EpubSearchText(prefix, ignoringWhitespace = true).text.takeLast(32),
                    suffix = EpubSearchText(suffix, ignoringWhitespace = true).text.take(32),
                    offset = compact.normalizedOffset(range.first),
                ),
                before = prefix.takeLast(30),
                match = quote,
                after = suffix.take(30),
            )
        }
    }
}

/** Mirrors the iOS search decoder: BOM-aware UTF-16 plus the XML `<` signatures, else UTF-8. */
@Throws(CharacterCodingException::class)
internal fun decodeEpubSearchText(data: ByteArray): String {
    val prefix = data.take(4)
    val charset = when {
        prefix.startsWithBytes(0xFF, 0xFE) || prefix.startsWithBytes(0xFE, 0xFF) -> StandardCharsets.UTF_16
        prefix.startsWithBytes(0x00, 0x3C) -> StandardCharsets.UTF_16BE
        prefix.startsWithBytes(0x3C, 0x00) -> StandardCharsets.UTF_16LE
        else -> StandardCharsets.UTF_8
    }
    return charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(data))
        .toString()
}

private fun List<Byte>.startsWithBytes(vararg bytes: Int): Boolean {
    if (size < bytes.size) return false
    return bytes.indices.all { this[it].toInt() and 0xFF == bytes[it] }
}
