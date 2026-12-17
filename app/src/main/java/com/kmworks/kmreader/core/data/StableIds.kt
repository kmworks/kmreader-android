package com.kmworks.kmreader.core.data

import java.util.concurrent.ConcurrentHashMap

/**
 * Assigns a process-unique Int stableId to each DTO (kind + string id).
 *
 * Hashing a Komga string id straight to 32 bits collides (two distinct books observed with the same hash —
 * after a collision LazyGrid keys duplicate and crash on scroll, and cover registry entries overwrite each
 * other). On collision, deterministically re-hash with salt until free; repeated mapping of the same DTO
 * reuses the assigned id, keeping it stable within a session.
 */
object StableIds {
    const val KIND_SERIES = "series"
    const val KIND_BOOK = "book"
    const val KIND_COLLECTION = "collection"
    const val KIND_READLIST = "readlist"
    const val KIND_SMARTLIST = "smartlist"

    private data class Owner(val kind: String, val dtoId: String)

    private val owners = ConcurrentHashMap<Int, Owner>()
    private val assignments = ConcurrentHashMap<String, Int>()

    @Synchronized
    fun of(kind: String, dtoId: String): Int {
        val key = "$kind:$dtoId"
        assignments[key]?.let { assigned ->
            val owner = owners[assigned]
            if (owner != null && owner.kind == kind && owner.dtoId == dtoId) return assigned
        }
        var candidate = dtoId.hashCode()
        var salt = 0
        while (true) {
            val owner = owners[candidate]
            if (owner == null || (owner.kind == kind && owner.dtoId == dtoId)) break
            salt++
            candidate = 31 * candidate + salt
        }
        owners[candidate] = Owner(kind, dtoId)
        assignments[key] = candidate
        return candidate
    }

    /**
     * Re-establishes [stableId] as the id of [dtoId] after process recreation. The ids saved in
     * Compose state came from this allocator before the process died; without reserving them here
     * a colliding DTO projected first could take the restored id and overwrite its registry
     * mapping. Returns false when [stableId] already belongs to a different DTO of this kind.
     */
    @Synchronized
    fun reserve(kind: String, stableId: Int, dtoId: String): Boolean {
        val owner = owners[stableId]
        if (owner != null && (owner.kind != kind || owner.dtoId != dtoId)) return false
        val key = "$kind:$dtoId"
        val previous = assignments[key]
        if (previous != null && previous != stableId) {
            val previousOwner = owners[previous]
            if (previousOwner != null && previousOwner.kind == kind && previousOwner.dtoId == dtoId) {
                owners.remove(previous)
            }
        }
        owners[stableId] = Owner(kind, dtoId)
        assignments[key] = stableId
        return true
    }

    /**
     * Claims [stableId] for [dtoId] during route restoration. Unlike [reserve], the id baked into
     * the restored Compose state cannot change, so a conflicting DTO that happened to allocate the
     * same id earlier in this process loses it: its assignment is dropped and its next [of] lookup
     * allocates a fresh id instead of two DTOs ever sharing one.
     */
    @Synchronized
    fun claim(kind: String, stableId: Int, dtoId: String) {
        val owner = owners[stableId]
        if (owner != null && (owner.kind != kind || owner.dtoId != dtoId)) {
            val ownerKey = "${owner.kind}:${owner.dtoId}"
            if (assignments[ownerKey] == stableId) assignments.remove(ownerKey)
            owners.remove(stableId)
        }
        val key = "$kind:$dtoId"
        val previous = assignments[key]
        if (previous != null && previous != stableId) {
            val previousOwner = owners[previous]
            if (previousOwner != null && previousOwner.kind == kind && previousOwner.dtoId == dtoId) {
                owners.remove(previous)
            }
        }
        owners[stableId] = Owner(kind, dtoId)
        assignments[key] = stableId
    }

    fun series(dtoId: String): Int = of(KIND_SERIES, dtoId)
    fun book(dtoId: String): Int = of(KIND_BOOK, dtoId)
    fun collection(dtoId: String): Int = of(KIND_COLLECTION, dtoId)
    fun readList(dtoId: String): Int = of(KIND_READLIST, dtoId)
    fun smartList(dtoId: String): Int = of(KIND_SMARTLIST, dtoId)

    fun reserveBook(stableId: Int, dtoId: String): Boolean = reserve(KIND_BOOK, stableId, dtoId)
    fun reserveReadList(stableId: Int, dtoId: String): Boolean = reserve(KIND_READLIST, stableId, dtoId)

    fun claimBook(stableId: Int, dtoId: String) = claim(KIND_BOOK, stableId, dtoId)
    fun claimReadList(stableId: Int, dtoId: String) = claim(KIND_READLIST, stableId, dtoId)
}
