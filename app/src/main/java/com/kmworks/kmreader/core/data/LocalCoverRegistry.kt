package com.kmworks.kmreader.core.data

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Covers of On My Device books and series, keyed by DTO id.
 *
 * A local cover is a file in the app's cache, not a URL, so it cannot go through the server cover
 * URL builder. The registry is the one bridge: the catalog projection registers a cover when it
 * exists, and [CoverUrlRegistry] answers local ids from here even while no server session exists.
 *
 * Entries are dropped when the file is gone (the cache may be cleared at any time): a cover is
 * rebuildable, so a missing one must degrade to the placeholder, never to a broken image.
 */
object LocalCoverRegistry {

    private val paths = ConcurrentHashMap<String, String>()

    fun put(dtoId: String, file: File?) {
        if (dtoId.isBlank()) return
        val changed = if (file == null) {
            paths.remove(dtoId) != null
        } else {
            paths.put(dtoId, file.path) != file.path
        }
        // A cover that was not resolvable at composition time must wake the cards that gave up on it
        // (see [CoverUrlRegistry.versionFor]); re-registering the same path is not a change. Only the
        // cards whose ref points at this dto id are woken, not every cover on screen.
        if (changed) CoverUrlRegistry.bumpVersionForDto(dtoId)
    }

    /** `file://` URI of the cover, or null when unknown or already evicted from the cache. */
    fun uri(dtoId: String): String? {
        val path = paths[dtoId] ?: return null
        val file = File(path)
        if (!file.isFile) {
            paths.remove(dtoId)
            return null
        }
        return file.toURI().toString()
    }

    fun remove(dtoId: String) {
        if (paths.remove(dtoId) != null) CoverUrlRegistry.bumpVersionForDto(dtoId)
    }

    fun clear() {
        if (paths.isEmpty()) return
        // Wake the cards for every dto id that had a local cover. Clearing a whole local library can
        // drop many covers at once, so this still touches many cards — but only the ones that were
        // actually backed by a local file, never the whole server shelf.
        val affected = paths.keys.toList()
        paths.clear()
        affected.forEach(CoverUrlRegistry::bumpVersionForDto)
    }
}
