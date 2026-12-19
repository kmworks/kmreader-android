package com.kmworks.kmreader.core.reading

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.ReadProgressUpdateDto
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.RemoteWriteResult
import com.kmworks.kmreader.core.data.awaitBodyOrThrow
import com.kmworks.kmreader.core.data.awaitRemoteWrite
import com.kmworks.kmreader.core.data.booksChanged
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.epub.EpubProgressionDto
import com.kmworks.kmreader.core.epub.EpubRepository
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import retrofit2.HttpException

private enum class ReplayOutcome { Replayed, Dropped, Keep }

/**
 * Drains the durable progress queue and keeps the offline-readable mirror converging with the server.
 *
 * The iOS counterpart is `ProgressSyncService.syncPendingProgress`. Replay is serialized, gated on
 * the instance that was active when the work was scheduled, and never moves a book backwards: a
 * server write newer than the queued intent wins. A transient failure keeps the intent for the next
 * reconnect/foreground trip; a permanent rejection drops it so it cannot be retried forever.
 */
@Singleton
class ProgressSyncService @Inject constructor(
    private val sessionManager: SessionManager,
    private val reachability: ServerReachability,
    private val detailRepository: DetailRepository,
    private val epubRepository: EpubRepository,
    private val store: OfflineProgressStore,
    private val deliveryLocks: ProgressDeliveryLocks,
    private val contentChangeBus: ContentChangeBus,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    /** Number of queued writes that reached a terminal state (replayed or deliberately dropped). */
    suspend fun syncPending(cacheNamespace: String): Int = withContext(Dispatchers.IO) {
        if (!canSync(cacheNamespace) || reachability.offline.value) return@withContext 0
        mutex.withLock {
            var settled = 0
            for (bookId in store.pendingBookIds(cacheNamespace)) {
                if (!canSync(cacheNamespace)) break
                val pending = store.state(cacheNamespace, bookId).pending ?: continue
                when (replayOne(cacheNamespace, bookId, pending)) {
                    ReplayOutcome.Replayed, ReplayOutcome.Dropped -> settled++
                    ReplayOutcome.Keep -> Unit
                }
            }
            settled
        }
    }

    /** Releases only the open book after its remote-progress choice settles, not the whole shelf. */
    suspend fun syncPendingBook(cacheNamespace: String, bookDtoId: String): Int = withContext(Dispatchers.IO) {
        if (!canSync(cacheNamespace) || reachability.offline.value) return@withContext 0
        mutex.withLock {
            val pending = store.state(cacheNamespace, bookDtoId).pending ?: return@withLock 0
            when (replayOne(cacheNamespace, bookDtoId, pending)) {
                ReplayOutcome.Replayed, ReplayOutcome.Dropped -> 1
                ReplayOutcome.Keep -> 0
            }
        }
    }

    /**
     * An SSE progress event carries only an id. Reading the book back is what makes a change made
     * on another device visible to the next offline session: the mirror is updated only while no
     * local write is queued, so it can never overwrite the user's latest action.
     */
    suspend fun refreshFromSse(cacheNamespace: String, eventName: String, entityId: String) =
        withContext(Dispatchers.IO) {
            val clients = currentClients(cacheNamespace) ?: return@withContext
            val ids = when (eventName) {
                "ReadProgressChanged", "ReadProgressDeleted" -> listOf(entityId)
                "ReadProgressSeriesChanged", "ReadProgressSeriesDeleted" -> {
                    val mirrored = store.mirrorBookIds(cacheNamespace)
                    detailRepository.seriesBooks(entityId)
                        .mapNotNull { it.id.takeIf { id -> id in mirrored } }
                        .take(MAX_SERIES_BOOKS)
                }
                else -> emptyList()
            }
            ids.forEach { bookId ->
                if (currentClients(cacheNamespace) == null) return@withContext
                refreshMirror(clients, cacheNamespace, bookId)
            }
        }

    /** Best-effort single-book mirror refresh; public so a successful replay can converge immediately. */
    suspend fun refreshMirror(cacheNamespace: String, bookDtoId: String) = withContext(Dispatchers.IO) {
        val clients = currentClients(cacheNamespace) ?: return@withContext
        refreshMirror(clients, cacheNamespace, bookDtoId)
    }

    private suspend fun refreshMirror(clients: ApiClients, cacheNamespace: String, bookDtoId: String) {
        val existing = store.state(cacheNamespace, bookDtoId)
        if (existing.pending != null) return
        val book = fetchBook(clients, bookDtoId).getOrNull() ?: return
        store.updateMirror(
            cacheNamespace,
            bookDtoId,
            OfflineProgressResolver.mirrorFromServer(
                server = book.readProgress ?: return,
                progressionJson = existing.mirror?.progressionJson,
            ),
        )
    }

    private suspend fun replayOne(
        cacheNamespace: String,
        bookDtoId: String,
        pending: PendingProgress,
    ): ReplayOutcome = deliveryLocks.forBook(cacheNamespace, bookDtoId).withLock {
        // Capture the intent generation before rechecking the pending intent. recordIntent enqueues
        // under the intent lock before bumping the generation, so reading generation first can only
        // pair an old generation with an old pending value; the reverse order (pending then
        // generation) could pair a newer generation with the old pending and let this replay claim
        // ownership of an intent it no longer represents.
        val generation = deliveryLocks.currentGeneration(cacheNamespace, bookDtoId)
        // Recheck the durable intent under the shared delivery lock: a live upload may have
        // acknowledged or superseded the captured intent since syncPending read it, and uploading
        // it now would regress the server with nothing queued to repair it.
        if (store.state(cacheNamespace, bookDtoId).pending != pending) {
            return@withLock ReplayOutcome.Keep
        }
        replayLocked(cacheNamespace, bookDtoId, pending, generation)
    }

    private suspend fun replayLocked(
        cacheNamespace: String,
        bookDtoId: String,
        pending: PendingProgress,
        generation: Long,
    ): ReplayOutcome {
        val clients = currentClients(cacheNamespace) ?: return ReplayOutcome.Keep
        val fetched = fetchBook(clients, bookDtoId)
        val book = fetched.getOrNull()
        if (book == null) {
            val code = (fetched.exceptionOrNull() as? HttpException)?.code()
            // Gone or invalid id: no point retrying forever. An outage keeps the intent.
            return if (code != null && OfflineProgressResolver.isPermanentRejection(code)) {
                store.discard(cacheNamespace, bookDtoId, pending)
                ReplayOutcome.Dropped
            } else {
                ReplayOutcome.Keep
            }
        }

        val serverProgress = book.readProgress
        if (OfflineProgressResolver.isStale(serverProgress?.lastModified, pending.createdAtMs)) {
            AppLog.i(TAG, "dropping stale progress for $bookDtoId queued at ${pending.createdAtMs}")
            val mirror = serverProgress?.let { OfflineProgressResolver.mirrorFromServer(it) }
            if (store.discard(cacheNamespace, bookDtoId, pending, mirror)) {
                deliveryLocks.announceIfCurrent(cacheNamespace, bookDtoId, generation) {
                    announce(bookDtoId, pending)
                }
            }
            return ReplayOutcome.Dropped
        }

        val result = when (pending.intent) {
            ProgressIntent.EPUB -> {
                val progression = runCatching {
                    json.decodeFromString<EpubProgressionDto>(pending.progressionJson.orEmpty())
                }.getOrNull()
                if (progression == null) {
                    RemoteWriteResult.Rejected(400)
                } else {
                    // Replay through the upload-only boundary: reportProgressionResult would replace
                    // the pending value, making the acknowledgement/discard below miss its target.
                    // Pass the captured session's clients so a server switch mid-replay cannot send
                    // this namespace's locator to a different instance.
                    epubRepository.uploadProgression(clients, bookDtoId, progression)
                }
            }
            ProgressIntent.PAGE -> clients.books.markBookReadProgress(
                bookDtoId,
                ReadProgressUpdateDto(page = pending.page, completed = if (pending.completed) true else null),
            ).awaitRemoteWrite()
            ProgressIntent.MARK_READ -> clients.books.markBookReadProgress(
                bookDtoId,
                ReadProgressUpdateDto(completed = true),
            ).awaitRemoteWrite()
            ProgressIntent.MARK_UNREAD -> clients.books.deleteBookReadProgress(bookDtoId).awaitRemoteWrite()
        }

        when (result) {
            is RemoteWriteResult.Accepted -> {
                // Only announce when this exact intent was still the pending one and no newer
                // local write replaced it since the lock was taken; that write owns the UI state.
                if (store.acknowledge(cacheNamespace, bookDtoId, pending)) {
                    deliveryLocks.announceIfCurrent(cacheNamespace, bookDtoId, generation) {
                        announce(bookDtoId, pending)
                    }
                }
                refreshMirror(clients, cacheNamespace, bookDtoId)
                return ReplayOutcome.Replayed
            }
            is RemoteWriteResult.Rejected -> {
                if (OfflineProgressResolver.isPermanentRejection(result.code)) {
                    AppLog.w(TAG, "dropping rejected progress for $bookDtoId: HTTP ${result.code}")
                    val mirror = serverProgress?.let { OfflineProgressResolver.mirrorFromServer(it) }
                    if (store.discard(cacheNamespace, bookDtoId, pending, mirror)) {
                        deliveryLocks.announceIfCurrent(cacheNamespace, bookDtoId, generation) {
                            announce(bookDtoId, pending)
                        }
                    }
                    return ReplayOutcome.Dropped
                }
            }
            RemoteWriteResult.Unavailable -> Unit
        }
        return ReplayOutcome.Keep
    }

    private fun announce(bookDtoId: String, pending: PendingProgress) {
        if (pending.intent == ProgressIntent.PAGE || pending.intent == ProgressIntent.EPUB) return
        contentChangeBus.notify(
            booksChanged(
                listOf(bookDtoId),
                ContentChangeKind.ReadStateChanged,
                read = pending.intent == ProgressIntent.MARK_READ,
            ),
        )
    }

    private suspend fun fetchBook(clients: ApiClients, bookDtoId: String): Result<BookDto?> =
        runCatching { clients.books.getBookById(bookDtoId).awaitBodyOrThrow() }

    private fun currentClients(cacheNamespace: String): ApiClients? =
        sessionManager.clients.value?.takeIf {
            it.cacheNamespace == cacheNamespace &&
                sessionManager.activeSession.value is ActiveSession.Komga
        }

    private fun canSync(cacheNamespace: String): Boolean = currentClients(cacheNamespace) != null

    private companion object {
        const val TAG = "ProgressSync"

        /** A series can hold a large shelf; only books with a mirror have offline state to converge. */
        const val MAX_SERIES_BOOKS = 200
    }
}
