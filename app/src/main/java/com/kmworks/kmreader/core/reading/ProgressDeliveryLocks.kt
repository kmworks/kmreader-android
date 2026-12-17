package com.kmworks.kmreader.core.reading

import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared coordination for durable progress intents of one namespace + book.
 *
 * Delivery locks serialize remote writes across every writer (live reports, read/unread actions,
 * EPUB progression and [ProgressSyncService]'s replay): an older replay must never reach the
 * server after a newer live upload and regress the stored progress. Durable queue writes stay
 * outside this lock so persisting the latest intent never waits behind a slow upload.
 *
 * Intent generations order the local announcements: [recordIntent] stores a new intent and bumps
 * its generation, and a completed delivery announces only while that generation is still current.
 * A newer read/unread tap or progress report therefore cannot be overwritten by a late callback
 * for the intent it replaced, whether the newer upload is still in flight or waits offline.
 *
 * Both mutex tables are fixed-size stripes and the generation table is bounded, so a long session
 * that touches thousands of books (a batch "mark read" over the whole library) does not keep one
 * lock and one map entry per book forever. Books sharing a stripe serialize, which is harmless.
 */
@Singleton
class ProgressDeliveryLocks @Inject constructor() {
    private val deliveryLocks = Array(STRIPES) { Mutex() }
    private val intentLocks = Array(STRIPES) { Mutex() }

    private val generationsGuard = Any()
    /** Process-wide so a generation is never reused even after its map entry is evicted. */
    private val generationCounter = AtomicLong(0L)
    private val intentGenerations = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_TRACKED_BOOKS
    }

    private fun key(cacheNamespace: String, bookDtoId: String): String = "$cacheNamespace\u0000$bookDtoId"

    private fun stripe(bookKey: String): Int = (bookKey.hashCode() and Int.MAX_VALUE) % STRIPES

    fun forBook(cacheNamespace: String, bookDtoId: String): Mutex =
        deliveryLocks[stripe(key(cacheNamespace, bookDtoId))]

    private fun intentLock(cacheNamespace: String, bookDtoId: String): Mutex =
        intentLocks[stripe(key(cacheNamespace, bookDtoId))]

    /** Stores a new durable intent, bumps its generation and publishes the local change atomically. */
    suspend fun recordIntent(
        cacheNamespace: String,
        bookDtoId: String,
        enqueue: suspend () -> Unit,
        onQueued: (() -> Unit)? = null,
    ): Long = intentLock(cacheNamespace, bookDtoId).withLock {
        enqueue()
        val generation = synchronized(generationsGuard) {
            val next = generationCounter.incrementAndGet()
            intentGenerations[key(cacheNamespace, bookDtoId)] = next
            next
        }
        onQueued?.invoke()
        generation
    }

    /** Current generation of the latest intent (0 when none was recorded in this process). */
    suspend fun currentGeneration(cacheNamespace: String, bookDtoId: String): Long =
        intentLock(cacheNamespace, bookDtoId).withLock {
            synchronized(generationsGuard) { intentGenerations[key(cacheNamespace, bookDtoId)] ?: 0L }
        }

    /** Runs [announce] only if [generation] is still the latest intent, serialized with enqueues. */
    suspend fun announceIfCurrent(
        cacheNamespace: String,
        bookDtoId: String,
        generation: Long,
        announce: () -> Unit,
    ) {
        intentLock(cacheNamespace, bookDtoId).withLock {
            val current = synchronized(generationsGuard) {
                intentGenerations[key(cacheNamespace, bookDtoId)] ?: 0L
            }
            if (current == generation) announce()
        }
    }

    private companion object {
        const val STRIPES = 64

        /** Enough to cover every concurrently uploading book; older generations only matter for late callbacks. */
        const val MAX_TRACKED_BOOKS = 1024
    }
}
