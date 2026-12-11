package com.kmworks.kmreader.core.local.content

import java.util.concurrent.ConcurrentHashMap

/**
 * "This book has no cover" is an answer too, and it is worth remembering.
 *
 * A cover is derived by opening the source and decoding page 1 (or the declared EPUB cover). A book
 * whose archive cannot be opened, whose first page is not an image, or whose EPUB has no pictures
 * fails that every single time — so every grid pass used to pay for the same open and decode again.
 * A miss is cached for [ttlMs]; a success, or the book's derived content being dropped, clears it.
 */
class CoverMissCache(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private val misses = ConcurrentHashMap<String, Long>()

    /** True while a recent failure says another decode attempt would fail the same way. */
    fun shouldSkip(bookId: String): Boolean {
        val at = misses[bookId] ?: return false
        if (clock() - at < ttlMs) return true
        misses.remove(bookId)
        return false
    }

    fun recordMiss(bookId: String) {
        misses[bookId] = clock()
    }

    fun recordHit(bookId: String) {
        misses.remove(bookId)
    }

    fun clear(bookId: String) {
        misses.remove(bookId)
    }

    companion object {
        /** Ten minutes: long enough that scrolling a shelf does not re-decode, short enough to retry. */
        const val DEFAULT_TTL_MS = 10 * 60 * 1000L
    }
}
