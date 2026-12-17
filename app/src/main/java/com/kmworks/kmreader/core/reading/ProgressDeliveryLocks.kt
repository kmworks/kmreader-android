package com.kmworks.kmreader.core.reading

import java.util.concurrent.ConcurrentHashMap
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
 */
@Singleton
class ProgressDeliveryLocks @Inject constructor() {
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val intentLocks = ConcurrentHashMap<String, Mutex>()
    private val intentGenerations = ConcurrentHashMap<String, Long>()

    private fun key(cacheNamespace: String, bookDtoId: String): String = "$cacheNamespace\u0000$bookDtoId"

    fun forBook(cacheNamespace: String, bookDtoId: String): Mutex =
        locks.computeIfAbsent(key(cacheNamespace, bookDtoId)) { Mutex() }

    private fun intentLock(cacheNamespace: String, bookDtoId: String): Mutex =
        intentLocks.computeIfAbsent(key(cacheNamespace, bookDtoId)) { Mutex() }

    /** Stores a new durable intent, bumps its generation and publishes the local change atomically. */
    suspend fun recordIntent(
        cacheNamespace: String,
        bookDtoId: String,
        enqueue: suspend () -> Unit,
        onQueued: (() -> Unit)? = null,
    ): Long = intentLock(cacheNamespace, bookDtoId).withLock {
        enqueue()
        val bookKey = key(cacheNamespace, bookDtoId)
        val generation = (intentGenerations[bookKey] ?: 0L) + 1L
        intentGenerations[bookKey] = generation
        onQueued?.invoke()
        generation
    }

    /** Current generation of the latest intent (0 when none was recorded in this process). */
    suspend fun currentGeneration(cacheNamespace: String, bookDtoId: String): Long =
        intentLock(cacheNamespace, bookDtoId).withLock {
            intentGenerations[key(cacheNamespace, bookDtoId)] ?: 0L
        }

    /** Runs [announce] only if [generation] is still the latest intent, serialized with enqueues. */
    suspend fun announceIfCurrent(
        cacheNamespace: String,
        bookDtoId: String,
        generation: Long,
        announce: () -> Unit,
    ) {
        intentLock(cacheNamespace, bookDtoId).withLock {
            if (intentGenerations[key(cacheNamespace, bookDtoId)] == generation) announce()
        }
    }
}
