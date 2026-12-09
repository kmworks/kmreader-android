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
)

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
                pending[bookmark.id] = EpubBookmarkPending(bookmark = bookmark)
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
                pending[bookmarkId] = EpubBookmarkPending(
                    deletedAtMs = System.currentTimeMillis(),
                )
            }
            state.copy(
                bookmarks = state.bookmarks.filterNot { it.id == bookmarkId },
                pending = pending,
            )
        }
    }

    /** Adds local-only rows to the durable queue for the initial server merge. */
    suspend fun enqueueUpserts(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarks: List<EpubBookmark>,
    ) {
        if (bookmarks.isEmpty()) return
        updateBook(cacheNamespace, bookDtoId) { state ->
            val pending = state.pending.toMutableMap()
            bookmarks.forEach { bookmark ->
                pending[bookmark.id] = EpubBookmarkPending(bookmark = bookmark)
            }
            val byId = (state.bookmarks + bookmarks).associateBy { it.id }
            state.copy(
                bookmarks = byId.values.sortedWith(READING_ORDER),
                pending = pending,
            )
        }
    }

    /**
     * Clears a successful upsert without disturbing a delete queued while the request was in
     * flight. The local row is already what the user asked for; the PUT only cleared the queue.
     */
    suspend fun clearPendingUpsert(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
    ): Boolean {
        val state = updateBook(cacheNamespace, bookDtoId) { state ->
            if (state.pending[bookmarkId]?.bookmark != null) {
                state.copy(pending = state.pending - bookmarkId)
            } else {
                state
            }
        }
        return state.pending[bookmarkId] == null
    }

    /** Clears a successful delete only when a newer upsert has not replaced it meanwhile. */
    suspend fun clearPendingDelete(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
    ): Boolean {
        val state = updateBook(cacheNamespace, bookDtoId) { state ->
            val pending = state.pending[bookmarkId]
            if (pending != null && pending.bookmark == null) {
                state.copy(pending = state.pending - bookmarkId)
            } else {
                state
            }
        }
        return state.pending[bookmarkId] == null
    }

    /**
     * Full authoritative replacement, but only while no local write is queued. The check and the
     * replacement happen in one DataStore edit, so a bookmark created during the network request
     * either lands before it (aborting the replacement) or after it (staying queued for the next
     * sync). This is what propagates another device's delete, with no tombstone needed.
     */
    suspend fun replaceFromRemote(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarks: List<EpubBookmark>,
    ): Boolean {
        val state = updateBook(cacheNamespace, bookDtoId) { state ->
            if (state.pending.isNotEmpty()) {
                state
            } else {
                state.copy(
                    bookmarks = bookmarks.sortedWith(READING_ORDER),
                    migrated = true,
                )
            }
        }
        return state.pending.isEmpty()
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
            if (next.bookmarks.isEmpty() && next.pending.isEmpty()) {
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
