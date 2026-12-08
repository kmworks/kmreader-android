package com.kmworks.kmreader.core.reading

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.serverInstanceKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private val Context.readListReadingStore by preferencesDataStore(name = "read_list_reading")

/**
 * Per-instance read-list-reading states (the original keeps them in a SQLite table).
 *
 * Every document lives under a namespace key, and every read/modify/write runs in one DataStore
 * transaction so a sync that captured server A can never overwrite or upload server B's document.
 * The exposed flow is the active instance's warm snapshot for reader/UI hot paths.
 */
@Singleton
class ReadListReadingStore @Inject constructor(
    @ApplicationContext context: Context,
    scope: CoroutineScope,
    sessionManager: SessionManager,
) {

    private val store = context.readListReadingStore

    private val _document = MutableStateFlow(ReadListReadingDocument())
    val document: StateFlow<ReadListReadingDocument> = _document.asStateFlow()

    @Volatile
    private var activeNamespace: String? = null

    /** The unscoped pre-migration document may be adopted by one session only. */
    @Volatile
    private var legacyClaimed = false

    init {
        scope.launch {
            combine(sessionManager.clients, store.data) { clients, prefs -> clients to prefs }
                .collect { (clients, prefs) ->
                    val namespace = clients?.cacheNamespace
                    activeNamespace = namespace
                    if (namespace == null) {
                        _document.value = ReadListReadingDocument()
                        return@collect
                    }
                    val key = documentKey(namespace)
                    prefs[key]?.let { raw ->
                        legacyClaimed = true
                        _document.value = decode(raw)
                        return@collect
                    }
                    if (legacyClaimed) {
                        _document.value = ReadListReadingDocument()
                        return@collect
                    }

                    // Migration safety: the first active session may retain the old local view, but
                    // legacy dirty bits are stripped because their owning account is unknowable.
                    // Keep the legacy key untouched; the new namespaced key prevents later adoption.
                    legacyClaimed = true
                    val adopted = decode(prefs[Keys.DOCUMENT]).asSafeLegacyAdoption()
                    if (adopted.entries.isNotEmpty()) {
                        scope.launch {
                            store.edit { mutable ->
                                if (mutable[key] == null) mutable[key] = encode(adopted.entries)
                            }
                        }
                    }
                    _document.value = adopted
                }
        }
    }

    /** Non-suspending read of the active instance's warm snapshot. */
    fun snapshot(): ReadListReadingDocument = _document.value

    /** Reads one captured session's document, regardless of which instance is active now. */
    suspend fun snapshot(cacheNamespace: String): ReadListReadingDocument =
        decode(store.data.first()[documentKey(cacheNamespace)])

    /** Inserts or replaces one read list's state in [cacheNamespace]. */
    suspend fun put(entry: ReadListReadingEntry, cacheNamespace: String) {
        update(cacheNamespace) { entries ->
            entries.filter { it.readListId != entry.readListId } + entry
        }
    }

    /** Marks a read list as stopped (a tombstone uploaded by the next sync of the same instance). */
    suspend fun stop(readListId: String, stoppedAtMs: Long, cacheNamespace: String) {
        update(cacheNamespace) { entries ->
            val current = entries.firstOrNull { it.readListId == readListId }
            if (current != null && current.stopped && current.readAtMs >= stoppedAtMs) {
                entries
            } else {
                entries.filter { it.readListId != readListId } +
                    ReadListReadingEntry(readListId = readListId, readAtMs = stoppedAtMs, stopped = true, dirty = true)
            }
        }
    }

    /** Applies a merged document (pull result) to [cacheNamespace]. */
    suspend fun replace(entries: List<ReadListReadingEntry>, cacheNamespace: String) {
        update(cacheNamespace) { entries }
    }

    /** Marks uploaded entries clean in the same instance that uploaded them. */
    suspend fun markClean(readListIds: Set<String>, cacheNamespace: String) {
        if (readListIds.isEmpty()) return
        update(cacheNamespace) { entries ->
            entries.map { entry ->
                if (entry.readListId in readListIds) entry.copy(dirty = false) else entry
            }
        }
    }

    /** Drops stopped tombstones whose remote key is gone from this instance. */
    suspend fun dropStopped(readListIds: Set<String>, cacheNamespace: String) {
        if (readListIds.isEmpty()) return
        update(cacheNamespace) { entries ->
            entries.filterNot { it.stopped && it.readListId in readListIds }
        }
    }

    private suspend fun update(
        cacheNamespace: String,
        transform: (List<ReadListReadingEntry>) -> List<ReadListReadingEntry>,
    ) {
        if (cacheNamespace.isBlank()) return
        val key = documentKey(cacheNamespace)
        var updated = ReadListReadingDocument()
        store.edit { prefs ->
            val entries = transform(decode(prefs[key]).entries)
                .sortedByDescending { it.readAtMs }
            updated = ReadListReadingDocument(entries)
            prefs[key] = encode(entries)
        }
        if (activeNamespace == cacheNamespace) {
            _document.value = updated
        }
    }

    private fun documentKey(cacheNamespace: String) =
        stringPreferencesKey("states_v2:${serverInstanceKey(cacheNamespace)}")

    private fun decode(raw: String?): ReadListReadingDocument {
        if (raw.isNullOrBlank()) return ReadListReadingDocument()
        return runCatching { Json.decodeFromString(ReadListReadingDocument.serializer(), raw) }
            .onFailure { AppLog.w(TAG, "read list reading states unreadable: ${it.message}") }
            .getOrDefault(ReadListReadingDocument())
    }

    private fun encode(entries: List<ReadListReadingEntry>): String =
        Json.encodeToString(ReadListReadingDocument.serializer(), ReadListReadingDocument(entries))

    private object Keys {
        val DOCUMENT = stringPreferencesKey("states")
    }

    private companion object {
        const val TAG = "ReadListReading"
        val Json = Json { ignoreUnknownKeys = true }
    }
}
