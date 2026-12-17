package com.kmworks.kmreader.core.reading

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
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.offlineProgressDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "offline_progress",
)

/** Which server endpoint a queued write has to reach. A book has at most one pending write. */
@Serializable
enum class ProgressIntent {
    /** PUT `page` to the Komga read-progress endpoint (DIVINA/PDF). */
    PAGE,
    /** PUT a Readium progression document to the WebPub endpoint (EPUB). */
    EPUB,
    /** PUT `completed = true`; a queued read must not be overwritten by a later page report. */
    MARK_READ,
    /** DELETE the read progress. */
    MARK_UNREAD,
}

/** Last progress the server acknowledged, kept so a downloaded book can resume while offline. */
@Serializable
data class ProgressMirror(
    val page: Int = 0,
    val completed: Boolean = false,
    val lastModifiedIso: String = "",
    /** Raw Readium progression JSON; Komga's BookDto has no field for it. */
    val progressionJson: String? = null,
)

/** One durable local write that has not been acknowledged by the server yet. */
@Serializable
data class PendingProgress(
    val intent: ProgressIntent = ProgressIntent.PAGE,
    val page: Int = 0,
    val completed: Boolean = false,
    /** Local queue time, compared against the server's `lastModified` with a clock-skew tolerance. */
    val createdAtMs: Long = 0L,
    /** Non-null only for [ProgressIntent.EPUB]. */
    val progressionJson: String? = null,
)

@Serializable
data class ProgressBookState(
    val mirror: ProgressMirror? = null,
    val pending: PendingProgress? = null,
)

@Serializable
data class OfflineProgressDocument(
    val books: Map<String, ProgressBookState> = emptyMap(),
) {
    fun pendingBookIds(): List<String> = books.filterValues { it.pending != null }.keys.toList()

    fun mirrorBookIds(): Set<String> = books.filterValues { it.mirror != null }.keys
}

/**
 * Durable progress mirror and offline write queue for *server* books, including downloaded ones.
 *
 * A downloaded book keeps its Komga DTO id, so it is still a server entity: without this store its
 * progress write had no local destination and its resume had no local source. The document is
 * namespaced by [serverInstanceKey] because the same book id can exist on two servers, and On My
 * Device never uses it (its progress lives in `kmreader_local.db`).
 *
 * This deliberately does not live in `kmreader_cache.db`: that database has a destructive migration
 * fallback, so a schema change there would erase unacked writes.
 */
@Singleton
class OfflineProgressStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val dataStore = context.offlineProgressDataStore
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun state(cacheNamespace: String, bookDtoId: String): ProgressBookState {
        val prefs = dataStore.data.first()
        return prefs[key(cacheNamespace)]
            ?.let(::decodeDocument)
            ?.books?.get(bookDtoId)
            ?: ProgressBookState()
    }

    suspend fun pendingBookIds(cacheNamespace: String): List<String> {
        val prefs = dataStore.data.first()
        return prefs[key(cacheNamespace)]?.let(::decodeDocument)?.pendingBookIds().orEmpty()
    }

    suspend fun mirrorBookIds(cacheNamespace: String): Set<String> {
        val prefs = dataStore.data.first()
        return prefs[key(cacheNamespace)]?.let(::decodeDocument)?.mirrorBookIds().orEmpty()
    }

    /**
     * Replaces the queued write for a book (last write wins, mirroring the iOS composite-id upsert),
     * or removes it when [pending] is null.
     */
    suspend fun queue(
        cacheNamespace: String,
        bookDtoId: String,
        pending: PendingProgress?,
    ) {
        updateBook(cacheNamespace, bookDtoId) { state -> state.copy(pending = pending) to Unit }
    }

    /**
     * Replaces the stored mirror without touching a pending write. A server answer arriving while a
     * newer local write is queued must not make that local write disappear.
     */
    suspend fun updateMirror(
        cacheNamespace: String,
        bookDtoId: String,
        mirror: ProgressMirror?,
    ) {
        updateBook(cacheNamespace, bookDtoId) { state -> state.copy(mirror = mirror) to Unit }
    }

    /**
     * Clears a pending write only while it is still the exact intent that was sent, and folds it
     * into the mirror. An in-flight acknowledgement that arrives after a newer write therefore
     * clears nothing (the same rule the EPUB bookmark queue uses).
     */
    suspend fun acknowledge(
        cacheNamespace: String,
        bookDtoId: String,
        sent: PendingProgress,
    ): Boolean {
        val result = updateBookResult(cacheNamespace, bookDtoId) { state ->
            if (state.pending != sent) {
                state to false
            } else {
                val mirror = when (sent.intent) {
                    ProgressIntent.MARK_UNREAD -> null
                    else -> ProgressMirror(
                        page = sent.page,
                        completed = sent.completed,
                        // A page ack carries no EPUB locator; keep the locator already mirrored.
                        progressionJson = sent.progressionJson ?: state.mirror?.progressionJson,
                    )
                }
                state.copy(pending = null, mirror = mirror) to true
            }
        }
        return result as Boolean
    }

    /**
     * Drops a pending write the server permanently rejected or that the server has already moved
     * past. [mirror] is optional: a stale write is discarded in favour of the authoritative server
     * state when the caller has it. Returns true only when [sent] was still the pending intent.
     */
    suspend fun discard(
        cacheNamespace: String,
        bookDtoId: String,
        sent: PendingProgress,
        mirror: ProgressMirror? = null,
    ): Boolean {
        val result = updateBookResult(cacheNamespace, bookDtoId) { state ->
            if (state.pending == sent) {
                state.copy(
                    pending = null,
                    mirror = mirror ?: state.mirror,
                ) to true
            } else {
                state to false
            }
        }
        return result as Boolean
    }

    suspend fun clear(cacheNamespace: String, bookDtoId: String) {
        updateBook(cacheNamespace, bookDtoId) { ProgressBookState() to Unit }
    }

    private suspend fun updateBook(
        cacheNamespace: String,
        bookDtoId: String,
        transform: (ProgressBookState) -> Pair<ProgressBookState, Any?>,
    ) {
        updateBookResult(cacheNamespace, bookDtoId, transform)
    }

    private suspend fun updateBookResult(
        cacheNamespace: String,
        bookDtoId: String,
        transform: (ProgressBookState) -> Pair<ProgressBookState, Any?>,
    ): Any? {
        val storageKey = key(cacheNamespace)
        var result: Any? = null
        dataStore.edit { prefs ->
            val document = prefs[storageKey]?.let(::decodeDocument) ?: OfflineProgressDocument()
            val current = document.books[bookDtoId] ?: ProgressBookState()
            val (next, value) = transform(current)
            result = value
            val books = document.books.toMutableMap()
            if (next.mirror == null && next.pending == null) {
                books.remove(bookDtoId)
            } else {
                books[bookDtoId] = next
            }
            prefs[storageKey] = json.encodeToString(document.copy(books = books))
        }
        return result
    }

    private fun key(cacheNamespace: String) =
        stringPreferencesKey("progress_v1:${serverInstanceKey(cacheNamespace)}")

    private fun decodeDocument(raw: String): OfflineProgressDocument =
        runCatching { json.decodeFromString<OfflineProgressDocument>(raw) }
            .getOrDefault(OfflineProgressDocument())
}
