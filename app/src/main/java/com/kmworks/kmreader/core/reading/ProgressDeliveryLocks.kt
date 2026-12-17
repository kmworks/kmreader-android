package com.kmworks.kmreader.core.reading

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex

/**
 * Per instance + book locks serializing remote progress delivery across every writer.
 *
 * Live deliveries (page reports, read/unread actions, EPUB progression) and
 * [ProgressSyncService]'s replay share one lock per namespace and book: a replay of an older
 * queued intent must never reach the server after a newer live upload and regress the stored
 * progress. Durable queue writes deliberately stay outside this lock so persisting the latest
 * intent never waits behind a slow upload.
 */
@Singleton
class ProgressDeliveryLocks @Inject constructor() {
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun forBook(cacheNamespace: String, bookDtoId: String): Mutex =
        locks.computeIfAbsent("$cacheNamespace\u0000$bookDtoId") { Mutex() }
}
