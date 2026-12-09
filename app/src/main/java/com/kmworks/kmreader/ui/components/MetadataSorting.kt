package com.kmworks.kmreader.ui.components

import com.kmworks.kmreader.data.Creator
import com.kmworks.kmreader.data.NotableEntity
import com.kmworks.kmreader.data.NotableEntityKnownKinds
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Locale-aware, numeric collation for user-facing metadata (mirrors iOS localizedStandardCompare).
 * NFKC makes width variants compare alike; digit runs compare numerically so "Chapter 2" precedes
 * "Chapter 10". A fresh Collator is used per comparison owner because Collator is not thread-safe.
 */
internal class LocalizedMetadataComparator(locale: Locale) : Comparator<String> {
    private val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }

    override fun compare(left: String, right: String): Int {
        val leftChunks = chunks(left)
        val rightChunks = chunks(right)
        val common = minOf(leftChunks.size, rightChunks.size)
        for (index in 0 until common) {
            val a = leftChunks[index]
            val b = rightChunks[index]
            val result = if (a.numeric && b.numeric) compareNumbers(a.text, b.text) else collator.compare(a.text, b.text)
            if (result != 0) return result
        }
        return leftChunks.size.compareTo(rightChunks.size)
    }

    private fun chunks(value: String): List<Chunk> {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
        val result = mutableListOf<Chunk>()
        var offset = 0
        DIGITS.findAll(normalized).forEach { match ->
            if (match.range.first > offset) result += Chunk(normalized.substring(offset, match.range.first), false)
            result += Chunk(match.value, true)
            offset = match.range.last + 1
        }
        if (offset < normalized.length) result += Chunk(normalized.substring(offset), false)
        return result.ifEmpty { listOf(Chunk(normalized, false)) }
    }

    private fun compareNumbers(left: String, right: String): Int {
        val a = left.trimStart('0').ifEmpty { "0" }
        val b = right.trimStart('0').ifEmpty { "0" }
        if (a.length != b.length) return a.length.compareTo(b.length)
        val lexical = a.compareTo(b)
        if (lexical != 0) return lexical
        // Equal numeric values retain a deterministic order without discarding either source entry.
        return left.length.compareTo(right.length)
    }

    private data class Chunk(val text: String, val numeric: Boolean)

    private companion object {
        val DIGITS = Regex("\\d+")
    }
}

internal fun localizedMetadataSorted(values: Iterable<String>, locale: Locale): List<String> =
    values.sortedWith(LocalizedMetadataComparator(locale))

/** Role order is fixed; names within one role use the same locale-aware ordering as iOS sortedByRole. */
internal fun sortedDetailCreators(creators: List<Creator>, locale: Locale): List<Creator> {
    val names = LocalizedMetadataComparator(locale)
    return creators.sortedWith { left, right ->
        val roles = left.role.ordinal.compareTo(right.role.ordinal)
        if (roles != 0) roles else names.compare(left.name, right.name)
    }
}

/** Series tags first, then de-duplicated book-only tags; both groups are localized and sorted. */
internal fun combinedSeriesTags(
    seriesTags: List<String>,
    bookTags: List<String>,
    locale: Locale,
): List<String> {
    val own = localizedMetadataSorted(seriesTags.filter(String::isNotEmpty), locale)
    val ownSet = own.toSet()
    val bookOnly = localizedMetadataSorted(bookTags.filter(String::isNotEmpty).toSet() - ownSet, locale)
    return own + bookOnly
}

internal data class NotableEntityGroup(
    val kind: String,
    val entities: List<NotableEntity>,
)

/** One independently collapsible flow per kind, exactly like iOS NotableEntityChipFlows. */
internal fun notableEntityGroups(entities: List<NotableEntity>, locale: Locale): List<NotableEntityGroup> {
    val comparator = LocalizedMetadataComparator(locale)
    val byKind = entities.groupBy(NotableEntity::kind)
    val kinds = NotableEntityKnownKinds.filter(byKind::containsKey) +
        byKind.keys.filterNot(NotableEntityKnownKinds::contains).sortedWith(comparator)
    return kinds.map { kind ->
        NotableEntityGroup(
            kind = kind,
            entities = byKind.getValue(kind).sortedWith { left, right -> comparator.compare(left.name, right.name) },
        )
    }
}
