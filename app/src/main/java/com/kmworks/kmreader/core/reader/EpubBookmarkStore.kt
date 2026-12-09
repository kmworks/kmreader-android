package com.kmworks.kmreader.core.reader

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kmworks.kmreader.core.network.serverInstanceKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.epubBookmarkDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "epub_bookmarks",
)

/**
 * A reader bookmark: the position it was taken at, plus enough text to recognise it in a list.
 *
 * [chapterHref] is the portable identity of the chapter (kmrs bookmarks carry it); [chapterIndex]
 * remains the fast path and the fallback for old local rows written before hrefs were stored.
 * [modifiedAtMs] is server-owned for remote rows and local best-effort otherwise.
 *
 * Bookmarks are keyed by the Komga book DTO id, never by a cache row id: Room here is a pure cache
 * that a destructive fallback may drop.
 */
@Serializable
data class EpubBookmark(
    val id: String,
    val chapterIndex: Int,
    val chapterFraction: Float,
    val totalProgression: Float,
    /** Chapter title at bookmark time (falls back to the entry's position when the toc has none). */
    val chapterTitle: String,
    val createdAtMs: Long = 0L,
    val chapterHref: String = "",
    val modifiedAtMs: Long = 0L,
)

/** A durable local write that still has to reach the server. A null [bookmark] is a delete. */
@Serializable
internal data class EpubBookmarkPending(
    val bookmark: EpubBookmark? = null,
    val deletedAtMs: Long = 0L,
    /**
     * When this intent was queued. Acknowledgments compare the whole entry, so a reply that arrives
     * after a newer mutation replaced it (even a revert to identical content) clears nothing.
     */
    val queuedAtMs: Long = 0L,
)

/** One server instance's local state for one book. */
@Serializable
internal data class EpubBookmarkBookState(
    val bookmarks: List<EpubBookmark> = emptyList(),
    val pending: Map<String, EpubBookmarkPending> = emptyMap(),
    /** True once the initial local-to-server merge finished; remote is authoritative afterwards. */
    val migrated: Boolean = false,
)

@Serializable
internal data class EpubBookmarkDocument(
    val books: Map<String, EpubBookmarkBookState> = emptyMap(),
) {
    /**
     * Books a background replay can drain: already seeded (so no chapter list is needed to seed
     * them) with at least one queued write. A book waiting for its first merge is left to the
     * reader that opens it.
     */
    fun replayableBookIds(): List<String> =
        books.filterValues { it.migrated && it.pending.isNotEmpty() }.keys.toList()
}

internal data class EpubBookmarkSnapshot(
    val bookmarks: List<EpubBookmark>,
    val pending: Map<String, EpubBookmarkPending>,
    val migrated: Boolean,
)

/**
 * EPUB bookmark persistence and offline write queue.
 *
 * The document is namespaced per server account ([serverInstanceKey]) because kmrs bookmarks are
 * per user and the same book DTO id can exist on two servers. The pre-remote single-map key is
 * adopted by the first active namespace; that older format had no instance identity, so this is
 * the only lossless choice available for existing installs.
 */
@Singleton
class EpubBookmarkStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val dataStore = context.epubBookmarkDataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val legacyKey = stringPreferencesKey("bookmarks_by_book_json")

    /** Bookmarks of one book in reading order; local rows are visible before migration completes. */
    fun bookmarks(cacheNamespace: String, bookDtoId: String): Flow<List<EpubBookmark>> = flow {
        migrateIfNeeded(cacheNamespace)
        emitAll(
            dataStore.data.map { prefs ->
                prefs[documentKey(cacheNamespace)]
                    ?.let { decodeDocument(it).books[bookDtoId]?.bookmarks.orEmpty() }
                    .orEmpty()
            }.distinctUntilChanged(),
        )
    }

    internal suspend fun snapshot(cacheNamespace: String, bookDtoId: String): EpubBookmarkSnapshot {
        migrateIfNeeded(cacheNamespace)
        val prefs = dataStore.data.first()
        val state = prefs[documentKey(cacheNamespace)]
            ?.let { decodeDocument(it).books[bookDtoId] }
            ?: EpubBookmarkBookState()
        return EpubBookmarkSnapshot(state.bookmarks, state.pending, state.migrated)
    }

    /** Books whose queue can be drained without a reader open; empty when nothing is waiting. */
    internal suspend fun pendingSyncBookIds(cacheNamespace: String): List<String> {
        migrateIfNeeded(cacheNamespace)
        val prefs = dataStore.data.first()
        return prefs[documentKey(cacheNamespace)]
            ?.let { decodeDocument(it).replayableBookIds() }
            .orEmpty()
    }

    /**
     * Inserts or replaces a bookmark. [queueRemote] records an upsert when the server supports the
     * capability; an already queued row is upgraded instead of losing its remote intent.
     */
    suspend fun save(
        cacheNamespace: String,
        bookDtoId: String,
        bookmark: EpubBookmark,
        queueRemote: Boolean,
    ) {
        updateBook(cacheNamespace, bookDtoId) { state ->
            val pending = state.pending.toMutableMap()
            if (queueRemote || pending.containsKey(bookmark.id)) {
                pending[bookmark.id] = EpubBookmarkPending(
                    bookmark = bookmark,
                    queuedAtMs = System.currentTimeMillis(),
                )
            }
            state.copy(
                bookmarks = (state.bookmarks.filterNot { it.id == bookmark.id } + bookmark)
                    .sortedWith(READING_ORDER),
                pending = pending,
            )
        }
    }

    /** Deletes locally; [queueRemote] records a durable server delete. */
    suspend fun delete(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
        queueRemote: Boolean,
    ) {
        updateBook(cacheNamespace, bookDtoId) { state ->
            val pending = state.pending.toMutableMap()
            if (queueRemote || pending.containsKey(bookmarkId)) {
                val now = System.currentTimeMillis()
                pending[bookmarkId] = EpubBookmarkPending(
                    deletedAtMs = now,
                    queuedAtMs = now,
                )
            }
            state.copy(
                bookmarks = state.bookmarks.filterNot { it.id == bookmarkId },
                pending = pending,
            )
        }
    }

    /**
     * Adds local-only rows to the durable queue for the initial server merge and records that merge.
     * A book counts as migrated once its local rows have been offered, even when there was nothing
     * to offer, so a server list emptied elsewhere is never re-seeded.
     */
    suspend fun enqueueUpserts(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarks: List<EpubBookmark>,
    ) {
        updateBook(cacheNamespace, bookDtoId) { state ->
            val now = System.currentTimeMillis()
            val pending = state.pending.toMutableMap()
            bookmarks.forEach { bookmark ->
                pending[bookmark.id] = EpubBookmarkPending(bookmark = bookmark, queuedAtMs = now)
            }
            val byId = (state.bookmarks + bookmarks).associateBy { it.id }
            state.copy(
                bookmarks = byId.values.sortedWith(READING_ORDER),
                pending = pending,
                migrated = true,
            )
        }
    }

    /**
     * Acknowledges a replayed write only while the queued intent is still the one that was sent.
     *
     * The reply can be older than the local state: a delete queued during an in-flight upsert, or a
     * re-save that reverts the content, must keep its own queue entry and be replayed again. This is
     * the client-side equivalent of the server's per-bookmark version check.
     */
    internal suspend fun acknowledge(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
        sent: EpubBookmarkPending,
    ): Boolean {
        val state = updateBook(cacheNamespace, bookDtoId) { state ->
            if (state.pending[bookmarkId] == sent) {
                state.copy(pending = state.pending - bookmarkId)
            } else {
                state
            }
        }
        return state.pending[bookmarkId] == null
    }

    /**
     * Full authoritative replacement, but only for a seeded book with no queued local write. The
     * check and the replacement happen in one DataStore edit, so a bookmark created during the
     * network request either lands before it (aborting the replacement) or after it (staying queued
     * for the next sync). This is what propagates another device's delete, with no tombstone needed.
     */
    suspend fun replaceFromRemote(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarks: List<EpubBookmark>,
    ): Boolean {
        val state = updateBook(cacheNamespace, bookDtoId) { state ->
            if (!state.migrated || state.pending.isNotEmpty()) {
                state
            } else {
                state.copy(bookmarks = bookmarks.sortedWith(READING_ORDER))
            }
        }
        return state.migrated && state.pending.isEmpty()
    }

    private suspend fun updateBook(
        cacheNamespace: String,
        bookDtoId: String,
        transform: (EpubBookmarkBookState) -> EpubBookmarkBookState,
    ): EpubBookmarkBookState {
        migrateIfNeeded(cacheNamespace)
        val key = documentKey(cacheNamespace)
        var result = EpubBookmarkBookState()
        dataStore.edit { prefs ->
            val document = prefs[key]?.let(::decodeDocument) ?: EpubBookmarkDocument()
            val next = transform(document.books[bookDtoId] ?: EpubBookmarkBookState())
            result = next
            val books = document.books.toMutableMap()
            // A migrated flag is state worth keeping even for a book with no bookmarks: it is what
            // stops the next sync from re-offering the whole cache to the server.
            if (next.bookmarks.isEmpty() && next.pending.isEmpty() && !next.migrated) {
                books.remove(bookDtoId)
            } else {
                books[bookDtoId] = next
            }
            prefs[key] = json.encodeToString(document.copy(books = books))
        }
        return result
    }

    /**
     * Adopts the pre-namespace single-map document once, for the first account that opens a reader.
     * No writes happen when the namespaced key already exists.
     */
    private suspend fun migrateIfNeeded(cacheNamespace: String) {
        val key = documentKey(cacheNamespace)
        dataStore.edit { prefs ->
            if (prefs[key] != null) return@edit
            val legacy = prefs[legacyKey]?.let(::decodeLegacy).orEmpty()
            val document = EpubBookmarkDocument(
                books = legacy.mapValues { (_, bookmarks) ->
                    EpubBookmarkBookState(bookmarks = bookmarks.sortedWith(READING_ORDER))
                },
            )
            prefs[key] = json.encodeToString(document)
            prefs.remove(legacyKey)
        }
    }

    private fun documentKey(cacheNamespace: String) =
        stringPreferencesKey("bookmarks_v2:${serverInstanceKey(cacheNamespace)}")

    private fun decodeDocument(raw: String): EpubBookmarkDocument =
        runCatching { json.decodeFromString<EpubBookmarkDocument>(raw) }
            .getOrDefault(EpubBookmarkDocument())

    private fun decodeLegacy(raw: String): Map<String, List<EpubBookmark>> =
        runCatching { json.decodeFromString<Map<String, List<EpubBookmark>>>(raw) }
            .getOrDefault(emptyMap())

    private companion object {
        val READING_ORDER: Comparator<EpubBookmark> =
            compareBy({ it.chapterIndex }, { it.chapterFraction })
    }
}
