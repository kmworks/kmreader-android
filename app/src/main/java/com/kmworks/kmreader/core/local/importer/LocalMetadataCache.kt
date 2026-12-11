package com.kmworks.kmreader.core.local.importer

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decoded ComicInfo/EPUB metadata of a catalog row, memoized per row *version*.
 *
 * Every list projection used to decode `metadataJson` for every book on every query — thousands of
 * JSON parses to paint one shelf of a large library. A row's metadata only changes when it is
 * re-scanned or re-imported, which also changes `lastModifiedAtMs`, so that timestamp plus the parser
 * version is the cache key: a re-read replaces the entry instead of serving a stale title.
 */
@Singleton
class LocalMetadataCache @Inject constructor() {
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, LocalBookMetadata>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LocalBookMetadata>?): Boolean =
            size > MAX_ENTRIES
    }

    fun get(book: LocalBookEntity): LocalBookMetadata {
        val key = "${book.bookId}@${book.metadataParserVersion}@${book.lastModifiedAtMs}"
        synchronized(lock) { entries[key]?.let { return it } }
        val decoded = LocalMetadataCodec.decode(book.metadataJson)
        synchronized(lock) { entries[key] = decoded }
        return decoded
    }

    private companion object {
        /** Bounded on purpose: a huge library must not turn the cache into a second copy of the table. */
        const val MAX_ENTRIES = 4096
    }
}
