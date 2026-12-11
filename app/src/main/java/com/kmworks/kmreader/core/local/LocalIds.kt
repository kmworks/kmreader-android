package com.kmworks.kmreader.core.local

import java.security.MessageDigest
import java.util.UUID

/**
 * Identifier scheme of Local Mode.
 *
 * Local rows are projected into the same Komga DTOs the screens already understand, so every
 * existing mapper, registry and reader works unchanged. What has to be distinguishable is *which
 * implementation* answers a DTO id: Komga ids are UUIDs, so a `local-` prefix is unambiguous and
 * cheap to test at the few dispatch points (reader pages, book detail, progress).
 *
 * The prefixes are part of the durable catalog: changing one would orphan every row, so they are
 * constants rather than a computed value.
 */
object LocalIds {
    const val BOOK_PREFIX = "local-book-"
    const val SERIES_PREFIX = "local-series-"
    const val COLLECTION_PREFIX = "local-collection-"
    const val READ_LIST_PREFIX = "local-readlist-"

    fun isLocal(dtoId: String?): Boolean =
        dtoId != null && (
            dtoId.startsWith(BOOK_PREFIX) ||
                dtoId.startsWith(SERIES_PREFIX) ||
                dtoId.startsWith(COLLECTION_PREFIX) ||
                dtoId.startsWith(READ_LIST_PREFIX)
            )

    fun isBook(dtoId: String?): Boolean = dtoId != null && dtoId.startsWith(BOOK_PREFIX)

    fun isSeries(dtoId: String?): Boolean = dtoId != null && dtoId.startsWith(SERIES_PREFIX)

    fun isCollection(dtoId: String?): Boolean = dtoId != null && dtoId.startsWith(COLLECTION_PREFIX)

    fun isReadList(dtoId: String?): Boolean = dtoId != null && dtoId.startsWith(READ_LIST_PREFIX)

    /**
     * Id of a derived list. Komga keys an imported collection/read list on its *name*, not on the file
     * that declared it, so two libraries naming the same group share one list; deriving the id from
     * that same name keeps the list stable across rescans instead of re-creating it under a new id.
     */
    fun collectionIdFor(name: String): String = COLLECTION_PREFIX + shortHash(name)

    fun readListIdFor(name: String): String = READ_LIST_PREFIX + shortHash(name)

    /** A fresh book id. Books are created by an import, so a random id is the identity of that file. */
    fun newBookId(): String = BOOK_PREFIX + UUID.randomUUID()

    /**
     * Series id derived from the key that groups its books (a ComicInfo series name, or the file
     * stem for a one-shot). Deterministic on purpose: importing a second volume of the same series
     * must land in the existing series row instead of creating a twin.
     */
    fun seriesIdForKey(key: String): String = SERIES_PREFIX + shortHash(key)

    /** 128-bit hex digest, stable across processes and platforms (no String.hashCode collisions). */
    fun shortHash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { byte -> "%02x".format(byte) }
    }
}
