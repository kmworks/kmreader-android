package com.kmworks.kmreader.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val Context.coverStampStore by preferencesDataStore(name = "cover_cache_stamps")

/**
 * The `id → timestamp` table behind the cover refresh interval (mirrors iOS `coverCacheExpirationDays`).
 *
 * The stamp is handed to Coil as the `cv` query parameter of the cover URL, so a new stamp is also a
 * new cache key: bumping it makes the next load miss the disk cache and refetch from the server while
 * the plain URL stays stable for everything else. iOS implements the same behaviour with a version
 * parameter; keeping the timestamp in a side table (instead of probing the modification time of the
 * cache file, whose name is the SHA-256 of the URL) lets a composable decide before it starts loading.
 *
 * The in-memory [stamps] map mirrors the DataStore copy so cover rendering never waits on disk; writes
 * are fire-and-forget, and an interrupted write only costs one extra cover fetch after a restart.
 *
 * [stamps] is null until the persisted snapshot has been read. Callers must treat null as "not ready":
 * stamping an identity or building a cover cache key before the table is loaded invents a stamp that
 * the snapshot then contradicts — and every stamp is a Coil cache key, so a contradicting stamp throws
 * away the cover already on screen and refetches it (the visible flash-then-reload).
 *
 * Composition must **not** collect [stamps] wholesale: every identity share this one table, so any
 * single first-sighting or merge would swap the map reference and re-key every visible cover. Cards
 * subscribe to [stampFlow] instead — one flow per identity — so a write touches only the card it
 * belongs to. [stamps] stays public only for the one-shot, non-composing lookup in `ThumbnailCache`.
 */
@Singleton
class CoverCacheStamps @Inject constructor(
    @ApplicationContext private val context: Context,
    private val scope: CoroutineScope,
) {

    private val _stamps = MutableStateFlow<Map<String, Long>?>(null)

    /** Cover identity → last allowed display time (epoch millis); null while the snapshot is loading. */
    val stamps: StateFlow<Map<String, Long>?> = _stamps.asStateFlow()

    /** Per-identity subscriptions, so one cover's stamp never re-keys another cover. */
    private val flows = CoverStampFlows()

    /** Subscribe to a single cover's cache stamp; null identity yields a constant zero flow. */
    fun stampFlow(identity: String?): StateFlow<Long?> = flows.flow(identity, _stamps.value)

    init {
        scope.launch {
            runCatching {
                context.coverStampStore.data.collect { prefs ->
                    val persisted = buildMap {
                        prefs.asMap().forEach { (key, value) ->
                            val name = key.name
                            if (name.startsWith(KEY_PREFIX) && value is Long) {
                                put(name.removePrefix(KEY_PREFIX), value)
                            }
                        }
                    }
                    // Merge instead of replacing: a stamp minted in memory after this snapshot was read
                    // is newer than the snapshot and must survive it. The write re-emits through this
                    // same collect once it lands, so the merged view converges.
                    _stamps.update { current ->
                        if (current == null) persisted else persisted + current
                    }
                    // A merge only changes values this process already stamped in memory; bring the
                    // affected per-identity flows along without touching the ones that stayed equal.
                    flows.refresh(_stamps.value)
                }
            }
        }
    }

    /** Current stamp of [identity]; a cover seen for the first time is stamped now. */
    fun stamp(identity: String): Long {
        _stamps.value?.get(identity)?.let { return it }
        val now = System.currentTimeMillis()
        publish(identity, now)
        persist(identity, now)
        return now
    }

    /**
     * New stamp when the cached cover of [identity] is older than [days], null while it is still fresh.
     * Callers evict [Refresh.previous]'s cache entry before rendering the new key.
     */
    fun refreshIfExpired(identity: String, days: Int): Refresh? {
        val previous = _stamps.value?.get(identity) ?: return null
        val now = System.currentTimeMillis()
        if (now - previous <= days.coerceAtLeast(1) * DAY_MS) return null
        publish(identity, now)
        persist(identity, now)
        return Refresh(previous = previous, current = now)
    }

    /** Update the shared table and only the flow of the identity whose stamp changed. */
    private fun publish(identity: String, stamp: Long) {
        _stamps.update { (it ?: emptyMap()) + (identity to stamp) }
        flows.published(identity, stamp)
    }

    private fun persist(identity: String, stamp: Long) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                context.coverStampStore.edit { prefs ->
                    prefs[longPreferencesKey(KEY_PREFIX + identity)] = stamp
                }
            }
        }
    }

    /** The stamp of a cover that just expired, and the replacement to render with. */
    data class Refresh(val previous: Long, val current: Long)

    companion object {
        private const val KEY_PREFIX = "cover:"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
