package com.kmworks.kmreader.core.data

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Per-cover stamp subscriptions, kept out of [CoverCacheStamps] so the fan-out behaviour is a plain
 * JVM type that can be unit-tested without DataStore/Android.
 *
 * A cover key (the `cv` cache-key stamp) lives in one shared table, but each visible card must read
 * only *its own* entry. When every card collected the whole table, minting the first stamp of one
 * newly scrolled-in cover swapped the map reference and re-keyed every other cover on screen — a
 * recomposition + request storm that looks like a race but is really a broadcast fan-out. Here each
 * identity gets its own [StateFlow], so a write touches only the one card that cares.
 *
 * Value semantics mirror what `CoverArt` needs:
 * - `null`  — the persisted table has not loaded yet; do not start a cover request.
 * - `0L`    — table loaded, this cover has no stamp yet (first sighting).
 * - `> 0L`  — the cover's stamp, used as its Coil cache key.
 */
internal class CoverStampFlows {

    private val perIdentity = ConcurrentHashMap<String, MutableStateFlow<Long?>>()

    /** Id-less covers (local fallback / plain imageUrl) have no stamp: a constant zero flow. */
    private val noIdentity = MutableStateFlow<Long?>(0L)

    /** The flow for one identity, seeded from the current table on first subscription. */
    fun flow(identity: String?, table: Map<String, Long>?): StateFlow<Long?> {
        if (identity == null) return noIdentity
        return perIdentity.getOrPut(identity) { MutableStateFlow(valueOf(identity, table)) }
    }

    fun valueOf(identity: String, table: Map<String, Long>?): Long? =
        if (table == null) null else (table[identity] ?: 0L)

    /**
     * The backing table was merged/replaced. Bring every live subscription to its new value, but
     * skip unchanged entries so StateFlow emits nothing and no card recomposes for no reason.
     */
    fun refresh(table: Map<String, Long>?) {
        perIdentity.forEach { (identity, flow) ->
            val value = valueOf(identity, table)
            if (flow.value != value) flow.value = value
        }
    }

    /** A single identity was stamped: update only that card's flow. */
    fun published(identity: String, stamp: Long) {
        perIdentity[identity]?.value = stamp
    }
}
