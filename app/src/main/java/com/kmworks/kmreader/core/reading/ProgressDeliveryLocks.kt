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
 * lock and one map entry per book forever. Books that hash to the same stripe serialize their
 * uploads; with 64 stripes this is rare, but a batch over a large library can occasionally queue an
 * unrelated book behind one slow upload. That is a throughput trade-off, not a correctness one.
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

    /** What [recordIntent] stored: the new intent's [generation] and the intent it replaced. */
    data class IntentRecord(val generation: Long, val previous: PendingProgress?)

    /** Stores a new durable intent, bumps its generation and publishes the local change atomically. */
    suspend fun recordIntent(
        cacheNamespace: String,
        bookDtoId: String,
        enqueue: suspend () -> Unit,
        onQueued: (() -> Unit)? = null,
        readPrevious: (suspend () -> PendingProgress?)? = null,
    ): IntentRecord = intentLock(cacheNamespace, bookDtoId).withLock {
        val previous = readPrevious?.invoke()
        enqueue()
        val generation = nextGeneration(cacheNamespace, bookDtoId)
        onQueued?.invoke()
        IntentRecord(generation, previous)
    }

    /**
     * Puts the intent a failed write superseded back only while [failed] is still the book's
     * pending intent. Serialized with enqueueing, so a newer local write that arrived meanwhile is
     * left untouched. Used by throwing batch actions: the item is reported as failed, so neither
     * the failed intent may stay queued nor may the older resume point it replaced be lost.
     */
    suspend fun restoreIntent(
        cacheNamespace: String,
        bookDtoId: String,
        failed: PendingProgress,
        current: suspend () -> PendingProgress?,
        restore: suspend () -> Unit,
    ): Boolean = intentLock(cacheNamespace, bookDtoId).withLock {
        if (current() != failed) return@withLock false
        restore()
        true
    }

    private fun nextGeneration(cacheNamespace: String, bookDtoId: String): Long =
        synchronized(generationsGuard) {
            val next = generationCounter.incrementAndGet()
            intentGenerations[key(cacheNamespace, bookDtoId)] = next
            next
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
