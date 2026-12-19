package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.BookMetadataUpdateDto
import com.kmworks.kmreader.core.api.model.CollectionUpdateDto
import com.kmworks.kmreader.core.api.model.ReadListUpdateDto
import com.kmworks.kmreader.core.api.model.ReadProgressUpdateDto
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.local.importer.LocalSeriesMetadata
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.reading.OfflineProgressResolver
import com.kmworks.kmreader.core.reading.OfflineProgressStore
import com.kmworks.kmreader.core.reading.PendingProgress
import com.kmworks.kmreader.core.reading.ProgressDeliveryLocks
import com.kmworks.kmreader.core.reading.ProgressIntent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Write operations repository: mark read/unread, read-progress reporting, add to collection/read list.
 *
 * Komga answers these endpoints with 204 No Content (or 202 Accepted), so success is the HTTP status
 * alone: [awaitSuccess], never `awaitBody() != null`. Retrofit hands a 204 back as a null body, which
 * would read every successful write as a failure — and [notifyOn] would then skip the local broadcast
 * that patches the affected rows.
 */
@Singleton
class ActionRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val reachability: ServerReachability,
    private val contentChangeBus: ContentChangeBus,
    private val localCatalog: com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository,
    private val progressStore: OfflineProgressStore,
    private val deliveryLocks: ProgressDeliveryLocks,
    private val appScope: CoroutineScope,
) {
    private companion object {
        const val TAG = "Actions"
    }


    suspend fun markSeriesRead(seriesDtoId: String): Boolean = actionOrFalse {
        markSeriesReadOrThrow(seriesDtoId)
    }

    suspend fun markSeriesReadOrThrow(seriesDtoId: String) {
        if (com.kmworks.kmreader.core.local.LocalIds.isSeries(seriesDtoId)) {
            localCatalog.setSeriesCompleted(seriesDtoId, completed = true)
            contentChangeBus.notify(
                seriesChanged(listOf(seriesDtoId), ContentChangeKind.ReadStateChanged, read = true),
            )
            return
        }
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        clients.series.markSeriesAsRead(seriesDtoId).awaitSuccessOrThrow()
        ensureCurrentSession(clients)
        contentChangeBus.notify(
            seriesChanged(listOf(seriesDtoId), ContentChangeKind.ReadStateChanged, read = true),
        )
    }

    suspend fun markSeriesUnread(seriesDtoId: String): Boolean = actionOrFalse {
        markSeriesUnreadOrThrow(seriesDtoId)
    }

    suspend fun markSeriesUnreadOrThrow(seriesDtoId: String) {
        if (com.kmworks.kmreader.core.local.LocalIds.isSeries(seriesDtoId)) {
            localCatalog.setSeriesCompleted(seriesDtoId, completed = false)
            contentChangeBus.notify(
                seriesChanged(listOf(seriesDtoId), ContentChangeKind.ReadStateChanged, read = false),
            )
            return
        }
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        clients.series.markSeriesAsUnread(seriesDtoId).awaitSuccessOrThrow()
        ensureCurrentSession(clients)
        contentChangeBus.notify(
            seriesChanged(listOf(seriesDtoId), ContentChangeKind.ReadStateChanged, read = false),
        )
    }

    /** Single-book actions queue durably: a read/unread tap must survive being offline. */
    suspend fun markBookRead(bookDtoId: String): Boolean = actionOrFalse {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            markBookReadOrThrow(bookDtoId)
            return@actionOrFalse
        }
        val change = booksChanged(listOf(bookDtoId), ContentChangeKind.ReadStateChanged, read = true)
        val queued = queueAndPush(
            bookDtoId,
            PendingProgress(
                intent = ProgressIntent.MARK_READ,
                completed = true,
                createdAtMs = System.currentTimeMillis(),
            ),
            // Patch local rows as soon as the intent is durable (works offline), then announce
            // again once the server accepted it so aggregates re-read the updated state.
            onQueued = { contentChangeBus.notify(change) },
            onDelivered = { contentChangeBus.notify(change) },
        ) { clients ->
            clients.books.markBookReadProgress(
                bookDtoId,
                ReadProgressUpdateDto(completed = true),
            ).awaitRemoteWrite()
        }
        if (!queued) throw NoActiveSessionException()
    }

    /**
     * Throwing counterpart used by batch actions: it still owns a durable pending intent (so a
     * reader PUT cannot land after it or leave an older queued intent behind) and uploads under
     * the shared delivery lock, while keeping the caller's remote-error contract by rethrowing
     * the HTTP/network failure. Because the caller reports this item as failed, a failed upload
     * drops the intent again: nothing may stay queued to apply later behind the batch result's
     * back (offline single-book actions use the non-throwing path, which keeps its intent queued
     * and announces the local change immediately).
     */
    suspend fun markBookReadOrThrow(bookDtoId: String) = markBookReadStateOrThrow(bookDtoId, read = true)

    suspend fun markBookUnreadOrThrow(bookDtoId: String) = markBookReadStateOrThrow(bookDtoId, read = false)

    private suspend fun markBookReadStateOrThrow(bookDtoId: String, read: Boolean) {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            localCatalog.setCompleted(bookDtoId, completed = read)
            contentChangeBus.notify(
                booksChanged(listOf(bookDtoId), ContentChangeKind.ReadStateChanged, read = read),
            )
            return
        }
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        val namespace = clients.cacheNamespace
        val pending = PendingProgress(
            intent = if (read) ProgressIntent.MARK_READ else ProgressIntent.MARK_UNREAD,
            completed = read,
            createdAtMs = System.currentTimeMillis(),
        )
        // Persist first so this intent supersedes any queued reader page intent, then wait for
        // the shared delivery lock so an in-flight reader PUT cannot finish after this delete.
        // The replaced intent is captured atomically with the enqueue so a transient failure can
        // put it back instead of losing a previously queued resume point.
        val record = enqueueProgress(namespace, bookDtoId, pending, readPrevious = true)
        val generation = record.generation
        val change = booksChanged(listOf(bookDtoId), ContentChangeKind.ReadStateChanged, read = read)
        val failure: Exception? = deliveryLocks.forBook(namespace, bookDtoId).withLock {
            if (progressStore.state(namespace, bookDtoId).pending != pending) {
                throw IllegalStateException("Book read state was superseded while the write was waiting")
            }
            // Compare namespaces rather than ApiClients identity: a settings change (network
            // timeout) rebuilds the client for the same server and must not fail a batch item.
            // Another account/server or On My Device changes the namespace instead.
            val activeClients = sessionManager.clients.value?.takeIf { it.cacheNamespace == namespace }
            if (activeClients == null) {
                return@withLock rollbackBatchIntent(
                    namespace = namespace,
                    bookDtoId = bookDtoId,
                    failed = pending,
                    previous = record.previous,
                    failure = IllegalStateException("Active server changed while the write was waiting"),
                )
            }
            val uploadFailure = try {
                if (read) {
                    activeClients.books
                        .markBookReadProgress(bookDtoId, ReadProgressUpdateDto(completed = true))
                        .awaitSuccessOrThrow()
                } else {
                    activeClients.books.deleteBookReadProgress(bookDtoId).awaitSuccessOrThrow()
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            if (uploadFailure != null) {
                // Restore while still holding the delivery lock: releasing it first would let
                // ProgressSyncService acquire it, replay the intent this caller reports as failed,
                // and acknowledge it before the rollback ran.
                return@withLock rollbackBatchIntent(
                    namespace = namespace,
                    bookDtoId = bookDtoId,
                    failed = pending,
                    previous = record.previous,
                    failure = uploadFailure,
                )
            }
            val acknowledged = progressStore.acknowledge(namespace, bookDtoId, pending)
            // A server switch after the upload is not a failed item: the write already succeeded
            // and its pending intent was acknowledged. Only skip the local announcement, which
            // belongs to an instance that is no longer on screen.
            if (acknowledged && sessionManager.clients.value?.cacheNamespace == namespace) {
                announceIfCurrent(namespace, bookDtoId, generation) { contentChangeBus.notify(change) }
            }
            null
        }
        if (failure != null) {
            // The batch controller reports this item as failed, so a transient failure must not
            // leave its intent queued for ProgressSyncService to apply later without any local
            // notification. rollbackBatchIntent (run under the delivery lock above) puts back the
            // intent this write replaced only while `pending` is still current: a queued reader
            // resume point survives the failed batch item, and a newer local write is left intact.
            throw failure
        }
    }

    /**
     * Undoes a failed batch intent while the caller still holds the book's delivery lock: puts
     * back the intent the failed write replaced (only while [failed] is still the pending one)
     * and returns [failure] so the caller can rethrow it after releasing the lock.
     */
    private suspend fun rollbackBatchIntent(
        namespace: String,
        bookDtoId: String,
        failed: PendingProgress,
        previous: PendingProgress?,
        failure: Exception,
    ): Exception {
        deliveryLocks.restoreIntent(
            cacheNamespace = namespace,
            bookDtoId = bookDtoId,
            failed = failed,
            current = { progressStore.state(namespace, bookDtoId).pending },
            restore = { progressStore.queue(namespace, bookDtoId, previous) },
        )
        return failure
    }

    suspend fun markBookUnread(bookDtoId: String): Boolean = actionOrFalse {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            markBookUnreadOrThrow(bookDtoId)
            return@actionOrFalse
        }
        val change = booksChanged(listOf(bookDtoId), ContentChangeKind.ReadStateChanged, read = false)
        val queued = queueAndPush(
            bookDtoId,
            PendingProgress(
                intent = ProgressIntent.MARK_UNREAD,
                createdAtMs = System.currentTimeMillis(),
            ),
            onQueued = { contentChangeBus.notify(change) },
            onDelivered = { contentChangeBus.notify(change) },
        ) { clients -> clients.books.deleteBookReadProgress(bookDtoId).awaitRemoteWrite() }
        if (!queued) throw NoActiveSessionException()
    }

    /**
     * Not broadcast per page: the reader reports progress on every settled page, so callers get the
     * debounced SSE path. [onQueued] is the local announcement hook for the one report worth
     * showing: it runs as soon as the intent is durable (immediately for On My Device), so the
     * shelves update even when the write is only queued offline. [onDelivered] is the convergence
     * hook on server books: it runs once the write has actually been accepted, so screens that
     * re-read server aggregates after the announcement never read the pre-write state.
     *
     * The write is durable before it is attempted: a downloaded book is still a server entity, and
     * an offline PUT used to vanish without a trace. Returning true after a queued write lets the
     * reader close without waiting for the network; the durable intent stays queued for replay.
     *
     * [upload] is false for the reader's per-page checkpoints: those still replace the durable pending
     * intent, but only the exit flush performs an immediate PUT. This avoids a burst of near-simultaneous
     * writes on a slow connection (and three incidental failures being mistaken for a dead server).
     */
    suspend fun updateBookReadProgress(
        bookDtoId: String,
        page: Int,
        completed: Boolean = false,
        upload: Boolean = true,
        namespace: String? = null,
        onQueued: (() -> Unit)? = null,
        onDelivered: (() -> Unit)? = null,
    ): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            val updated = deliveryLocks.forBook("local", bookDtoId).withLock {
                localCatalog.updateProgress(bookDtoId, page, completed)
            }
            // On My Device the catalog write is already the final state; announce once.
            if (updated) onQueued?.invoke()
            return updated
        }
        val ownerNamespace = namespace ?: currentProgressNamespace() ?: return false
        val pending = PendingProgress(
            intent = ProgressIntent.PAGE,
            page = page,
            completed = completed,
            createdAtMs = System.currentTimeMillis(),
        )
        // Persist before any upload serializer: a slow PUT for an earlier page must not keep the
        // latest resume point only in memory (process death would lose it), and the read/unread
        // path waiting on the same book must not delay its durable queue either.
        val generation = enqueueProgress(ownerNamespace, bookDtoId, pending, onQueued).generation
        if (upload) {
            // Deliver asynchronously, serialized per book; superseded intents are skipped inside.
            launchDelivery(ownerNamespace, bookDtoId, pending, generation, onDelivered) { clients ->
                clients.books.markBookReadProgress(
                    bookDtoId,
                    ReadProgressUpdateDto(completed = if (pending.completed) true else null, page = pending.page),
                ).awaitRemoteWrite()
            }
        }
        return true
    }

    private fun currentProgressNamespace(): String? =
        (sessionManager.activeSession.value as? ActiveSession.Komga)?.config?.cacheNamespace

    /**
     * Stores the pending intent and bumps its per-book generation under the shared intent lock,
     * then runs [onQueued] inside that same lock. Ordering the local announcement with the
     * generation bump means a later intent's local change can never be overwritten by an earlier
     * delivery's [announceIfCurrent] callback. [readPrevious] also captures the pending intent
     * this write replaced, atomically with the enqueue, for failure rollback.
     */
    private suspend fun enqueueProgress(
        namespace: String,
        bookDtoId: String,
        pending: PendingProgress,
        onQueued: (() -> Unit)? = null,
        readPrevious: Boolean = false,
    ): ProgressDeliveryLocks.IntentRecord = deliveryLocks.recordIntent(
        cacheNamespace = namespace,
        bookDtoId = bookDtoId,
        enqueue = { progressStore.queue(namespace, bookDtoId, pending) },
        onQueued = onQueued,
        readPrevious = if (readPrevious) {
            { progressStore.state(namespace, bookDtoId).pending }
        } else {
            null
        },
    )

    /**
     * Runs a delivery announcement only if [generation] is still the latest durable intent for the
     * book, serialized with enqueueing through the shared intent lock. A stale accepted delivery
     * (the user already queued the opposite read state or a newer page) is dropped instead of
     * patching the screens back to the old value while the newer intent uploads or waits offline.
     */
    private suspend fun announceIfCurrent(
        namespace: String,
        bookDtoId: String,
        generation: Long,
        onDelivered: (() -> Unit)?,
    ) {
        if (onDelivered == null) return
        deliveryLocks.announceIfCurrent(namespace, bookDtoId, generation, onDelivered)
    }

    /**
     * Runs one remote delivery on the application scope. The coroutine outlives its caller (the
     * reader may already be closing), so every failure has to stay inside it: an uncaught store
     * read or acknowledgement error would crash the process, while the durable intent remains in
     * the queue for `ProgressSyncService` to replay.
     */
    private fun launchDelivery(
        namespace: String,
        bookDtoId: String,
        pending: PendingProgress,
        generation: Long,
        onDelivered: (() -> Unit)?,
        request: suspend (ApiClients) -> RemoteWriteResult,
    ) {
        appScope.launch {
            try {
                deliverIfCurrent(namespace, bookDtoId, pending, generation, onDelivered, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.w(TAG, "progress delivery failed for $bookDtoId: ${e.message}")
            }
        }
    }

    /**
     * Serializes remote delivery per book and drops an intent that a newer local write already
     * superseded, so uploads follow durable intent order and a stale request cannot overwrite the
     * server or clear a newer pending value. The acknowledgement itself still compares the exact
     * pending value (compare-on-acknowledgement) for requests that were superseded mid-flight.
     * [onDelivered] runs outside the lock only when this exact write was accepted by the server.
     */
    private suspend fun deliverIfCurrent(
        namespace: String,
        bookDtoId: String,
        pending: PendingProgress,
        generation: Long,
        onDelivered: (() -> Unit)?,
        request: suspend (ApiClients) -> RemoteWriteResult,
    ) {
        val delivered = deliveryLocks.forBook(namespace, bookDtoId).withLock {
            if (progressStore.state(namespace, bookDtoId).pending != pending) return@withLock false
            // The durable intent stays queued while the server is known to be down. Live writes use
            // the same gate as replay instead of adding fresh failures to an active outage.
            if (reachability.offline.value) return@withLock false
            val clients = sessionManager.clients.value
            if (clients == null || clients.cacheNamespace != namespace) return@withLock false
            when (val result = request(clients)) {
                is RemoteWriteResult.Accepted -> {
                    // A superseded acknowledgement (a newer local intent replaced this one while
                    // the request was in flight) must not announce the old outcome.
                    progressStore.acknowledge(namespace, bookDtoId, pending)
                }
                is RemoteWriteResult.Rejected -> {
                    if (OfflineProgressResolver.isPermanentRejection(result.code)) {
                        progressStore.discard(namespace, bookDtoId, pending)
                    }
                    false
                }
                RemoteWriteResult.Unavailable -> false
            }
        }
        if (delivered) announceIfCurrent(namespace, bookDtoId, generation, onDelivered)
    }

    /**
     * Stores the intent first, then tries the server once. A permanent rejection is dropped, a
     * transient failure stays queued for `ProgressSyncService`, and a newer local write is never
     * overwritten by a late acknowledgement (the store compares the whole pending value).
     * [onQueued] publishes the local change once the intent is durable (works offline);
     * [onDelivered] fires only after an accepted, still-current delivery, so convergence
     * notifications tell screens to re-read aggregates the server has already updated.
     */
    private suspend fun queueAndPush(
        bookDtoId: String,
        pending: PendingProgress,
        onQueued: (() -> Unit)? = null,
        onDelivered: (() -> Unit)? = null,
        request: suspend (ApiClients) -> RemoteWriteResult,
    ): Boolean {
        val namespace = currentProgressNamespace() ?: return false
        // The durable intent is stored first and independently of the upload lock: a read/unread
        // tap following a slow reader PUT still writes its pending row immediately.
        val generation = enqueueProgress(namespace, bookDtoId, pending, onQueued).generation
        launchDelivery(namespace, bookDtoId, pending, generation, onDelivered, request)
        return true
    }

    /**
     * Announces the single progress report a reader flushes when it closes. [updateBookReadProgress] stays silent
     * because per-page reports would flood every screen; the report made on the way out is the one worth showing,
     * so it is broadcast like any other write and the screens patch their rows instead of waiting for SSE.
     */
    fun announceBookProgress(bookDtoId: String, completed: Boolean, progress: Float) {
        val change = if (completed) {
            booksChanged(listOf(bookDtoId), ContentChangeKind.ReadStateChanged, read = true)
        } else {
            booksChanged(
                listOf(bookDtoId),
                ContentChangeKind.ProgressChanged,
                progress = progress.coerceIn(0f, 1f),
            )
        }
        contentChangeBus.notify(change)
    }

    suspend fun addSeriesToCollection(collectionDtoId: String, seriesDtoId: String): Boolean =
        addSeriesToCollection(collectionDtoId, listOf(seriesDtoId))

    /**
     * Batch-add in selection/display order with one read-modify-write cycle. Repeating the old
     * single-series call would GET and PATCH the same collection once per selected row, multiplying
     * both requests and the chance of overwriting a concurrent membership change.
     *
     * On My Device the whole round trip is local: the catalog row is the list, and the write keeps the
     * user's intent (`LocalListOrigin.USER`) so a later scan cannot derive it away.
     */
    suspend fun addSeriesToCollection(
        collectionDtoId: String,
        seriesDtoIds: Collection<String>,
    ): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isCollection(collectionDtoId)) {
            val ok = localCatalog.addSeriesToCollection(collectionDtoId, seriesDtoIds)
            return notifyOn(ok) {
                collectionsChanged(listOf(collectionDtoId), ContentChangeKind.MembershipChanged)
            }
        }
        val clients = sessionManager.clients.value ?: return false
        val current = clients.collections.getCollectionById(collectionDtoId).awaitBody() ?: return false
        val newIds = memberIdsToAppend(current.seriesIds, seriesDtoIds)
        if (newIds.isEmpty()) return true
        val ids = current.seriesIds + newIds
        val ok = clients.collections
            .updateCollectionById(collectionDtoId, CollectionUpdateDto(seriesIds = ids))
            .awaitSuccess()
        if (ok && sessionManager.clients.value !== clients) return false
        return notifyOn(ok) { collectionsChanged(listOf(collectionDtoId), ContentChangeKind.MembershipChanged) }
    }

    suspend fun addBookToReadList(readListDtoId: String, bookDtoId: String): Boolean {
        return addBooksToReadList(readListDtoId, listOf(bookDtoId))
    }

    /** Batch-add to a read list; keeps server order and filters already-present entries. */
    suspend fun addBooksToReadList(readListDtoId: String, bookDtoIds: List<String>): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isReadList(readListDtoId)) {
            val ok = localCatalog.addBooksToReadList(readListDtoId, bookDtoIds)
            return notifyOn(ok) {
                readListsChanged(listOf(readListDtoId), ContentChangeKind.MembershipChanged)
            }
        }
        val clients = sessionManager.clients.value ?: return false
        val current = clients.readlists.getReadListById(readListDtoId).awaitBody() ?: return false
        val newIds = memberIdsToAppend(current.bookIds, bookDtoIds)
        if (newIds.isEmpty()) return true
        val ids = current.bookIds + newIds
        val ok = clients.readlists
            .updateReadListById(readListDtoId, ReadListUpdateDto(bookIds = ids))
            .awaitSuccess()
        if (ok && sessionManager.clients.value !== clients) return false
        return notifyOn(ok) { readListsChanged(listOf(readListDtoId), ContentChangeKind.MembershipChanged) }
    }

    /** Re-analyze a book (POST /api/v1/books/{bookId}/analyze, admin). */
    suspend fun analyzeBook(bookDtoId: String): Boolean {
        val clients = sessionManager.clients.value ?: return false
        val ok = clients.books.bookAnalyze(bookDtoId).awaitSuccess()
        return notifyOn(ok) { booksChanged(listOf(bookDtoId), ContentChangeKind.MetadataChanged) }
    }

    /** Refresh book metadata (POST /api/v1/books/{bookId}/metadata/refresh, admin). */
    suspend fun refreshBookMetadata(bookDtoId: String): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            // On My Device this is a real operation: re-read the file and rebuild the cover.
            val ok = localCatalog.refreshBookMetadata(bookDtoId)
            return notifyOn(ok) { booksChanged(listOf(bookDtoId), ContentChangeKind.MetadataChanged) }
        }
        val clients = sessionManager.clients.value ?: return false
        val ok = clients.books.bookRefreshMetadata(bookDtoId).awaitSuccess()
        return notifyOn(ok) { booksChanged(listOf(bookDtoId), ContentChangeKind.MetadataChanged) }
    }

    /** Re-analyze a series (POST /api/v1/series/{seriesId}/analyze, admin). */
    suspend fun analyzeSeries(seriesDtoId: String): Boolean {
        val clients = sessionManager.clients.value ?: return false
        val ok = clients.series.seriesAnalyze(seriesDtoId).awaitSuccess()
        return notifyOn(ok) { seriesChanged(listOf(seriesDtoId), ContentChangeKind.MetadataChanged) }
    }

    /** Refresh series metadata (POST /api/v1/series/{seriesId}/metadata/refresh, admin). */
    suspend fun refreshSeriesMetadata(seriesDtoId: String): Boolean {
        val clients = sessionManager.clients.value ?: return false
        val ok = clients.series.seriesRefreshMetadata(seriesDtoId).awaitSuccess()
        return notifyOn(ok) { seriesChanged(listOf(seriesDtoId), ContentChangeKind.MetadataChanged) }
    }

    /** Delete the series file (DELETE /api/v1/series/{seriesId}/file, admin). */
    suspend fun deleteSeries(seriesDtoId: String): Boolean = actionOrFalse {
        deleteSeriesOrThrow(seriesDtoId)
    }

    suspend fun deleteSeriesOrThrow(seriesDtoId: String) {
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        clients.series.deleteSeriesFile(seriesDtoId).awaitSuccessOrThrow()
        ensureCurrentSession(clients)
        contentChangeBus.notify(seriesChanged(listOf(seriesDtoId), ContentChangeKind.Deleted))
    }

    /** Komga's book deletion maps to deleting the book file (DELETE /api/v1/books/{bookId}/file). */
    suspend fun deleteBook(bookDtoId: String): Boolean = actionOrFalse {
        deleteBookOrThrow(bookDtoId)
    }

    suspend fun deleteBookOrThrow(bookDtoId: String) {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            // The reconciler removes the managed original before the rows; a failed file delete must
            // keep the book visible rather than leave a row pointing at bytes that are still there.
            if (!localCatalog.deleteBook(bookDtoId)) {
                throw java.io.IOException("The book file could not be deleted")
            }
            contentChangeBus.notify(booksChanged(listOf(bookDtoId), ContentChangeKind.Deleted))
            return
        }
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        clients.books.deleteBookFile(bookDtoId).awaitSuccessOrThrow()
        ensureCurrentSession(clients)
        contentChangeBus.notify(booksChanged(listOf(bookDtoId), ContentChangeKind.Deleted))
    }

    /** Update book metadata (PATCH /api/v1/books/{bookId}/metadata; only locked fields are sent). */
    suspend fun updateBookMetadata(bookDtoId: String, body: BookMetadataUpdateDto): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(bookDtoId)) {
            // On My Device the catalog row is the metadata: write it, keep it across rescans.
            val ok = localCatalog.updateBookMetadata(bookDtoId) { current ->
                current.copy(
                    title = body.title ?: current.title,
                    number = body.number ?: current.number,
                    summary = body.summary ?: current.summary,
                    writers = body.authors?.filter { it.role == "writer" }?.map { it.name } ?: current.writers,
                    genres = body.tags?.toList() ?: current.genres,
                    year = body.releaseDate?.take(4)?.toIntOrNull() ?: current.year,
                )
            }
            return notifyOn(ok) { booksChanged(listOf(bookDtoId), ContentChangeKind.MetadataChanged) }
        }
        val clients = sessionManager.clients.value ?: return false
        val ok = clients.books.updateBookMetadata(bookDtoId, body).awaitSuccess()
        return notifyOn(ok) { booksChanged(listOf(bookDtoId), ContentChangeKind.MetadataChanged) }
    }

    /** JSON body variant that preserves the difference between an omitted field and an explicit clear. */
    suspend fun updateBookMetadata(bookDtoId: String, body: JsonObject): Boolean = actionOrFalse {
        updateBookMetadataOrThrow(bookDtoId, body)
    }

    suspend fun updateBookMetadataOrThrow(bookDtoId: String, body: JsonObject) {
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        clients.metadata.updateBookMetadata(bookDtoId, body).awaitSuccessOrThrow()
        ensureCurrentSession(clients)
        contentChangeBus.notify(booksChanged(listOf(bookDtoId), ContentChangeKind.MetadataChanged))
    }

    /**
     * Update series metadata (PATCH /api/v1/series/{seriesId}/metadata; only locked fields are sent).
     *
     * The body is already JSON: Komga reads an explicit null as "unset this field" and an omitted
     * field as "leave it alone", and the typed DTO cannot express the former. See [MetadataApi].
     */
    suspend fun updateSeriesMetadata(seriesDtoId: String, body: JsonObject): Boolean = actionOrFalse {
        updateSeriesMetadataOrThrow(seriesDtoId, body)
    }

    suspend fun updateSeriesMetadataOrThrow(seriesDtoId: String, body: JsonObject) {
        if (com.kmworks.kmreader.core.local.LocalIds.isSeries(seriesDtoId)) {
            val patch = LocalSeriesMetadata(
                title = body["title"]?.jsonPrimitive?.contentOrNull,
                summary = body["summary"]?.jsonPrimitive?.contentOrNull,
                publisher = body["publisher"]?.jsonPrimitive?.contentOrNull,
                genres = body["genres"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull },
                writers = body["authors"]?.jsonArray?.mapNotNull {
                    it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                },
                year = body["year"]?.jsonPrimitive?.intOrNull,
            )
            if (!localCatalog.updateSeriesMetadata(seriesDtoId, patch)) {
                throw IllegalStateException("Local series not found: $seriesDtoId")
            }
            contentChangeBus.notify(seriesChanged(listOf(seriesDtoId), ContentChangeKind.MetadataChanged))
            return
        }
        val clients = sessionManager.clients.value ?: throw NoActiveSessionException()
        clients.metadata.updateSeriesMetadata(seriesDtoId, body).awaitSuccessOrThrow()
        ensureCurrentSession(clients)
        contentChangeBus.notify(seriesChanged(listOf(seriesDtoId), ContentChangeKind.MetadataChanged))
    }

    suspend fun removeSeriesFromCollection(collectionDtoId: String, seriesDtoIds: List<String>): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isCollection(collectionDtoId)) {
            val ok = localCatalog.removeSeriesFromCollection(collectionDtoId, seriesDtoIds)
            return notifyOn(ok) {
                collectionsChanged(listOf(collectionDtoId), ContentChangeKind.MembershipChanged)
            }
        }
        val clients = sessionManager.clients.value ?: return false
        val current = clients.collections.getCollectionById(collectionDtoId).awaitBody() ?: return false
        val ids = current.seriesIds.filterNot { it in seriesDtoIds }
        if (ids.size == current.seriesIds.size) return true
        // Use the same snapshot as the PATCH for the kmweb/iOS guard against emptying the collection.
        if (current.seriesIds.isNotEmpty() && ids.isEmpty()) return false
        val ok = clients.collections
            .updateCollectionById(collectionDtoId, CollectionUpdateDto(seriesIds = ids))
            .awaitSuccess()
        if (ok && sessionManager.clients.value !== clients) return false
        return notifyOn(ok) { collectionsChanged(listOf(collectionDtoId), ContentChangeKind.MembershipChanged) }
    }

    suspend fun removeBooksFromReadList(readListDtoId: String, bookDtoIds: List<String>): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isReadList(readListDtoId)) {
            val ok = localCatalog.removeBooksFromReadList(readListDtoId, bookDtoIds)
            return notifyOn(ok) {
                readListsChanged(listOf(readListDtoId), ContentChangeKind.MembershipChanged)
            }
        }
        val clients = sessionManager.clients.value ?: return false
        val current = clients.readlists.getReadListById(readListDtoId).awaitBody() ?: return false
        val ids = current.bookIds.filterNot { it in bookDtoIds }
        if (ids.size == current.bookIds.size) return true
        if (current.bookIds.isNotEmpty() && ids.isEmpty()) return false
        val ok = clients.readlists
            .updateReadListById(readListDtoId, ReadListUpdateDto(bookIds = ids))
            .awaitSuccess()
        if (ok && sessionManager.clients.value !== clients) return false
        return notifyOn(ok) { readListsChanged(listOf(readListDtoId), ContentChangeKind.MembershipChanged) }
    }

    /**
     * Commit a manual member order (drag reordering). The caller sends the *whole* membership in its
     * new sequence, which is what Komga's PATCH takes and what a local list renumbers from. A local
     * collection also becomes ordered: its manual sequence would mean nothing otherwise.
     */
    suspend fun reorderCollectionSeries(collectionDtoId: String, seriesDtoIds: List<String>): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isCollection(collectionDtoId)) {
            val ok = localCatalog.reorderCollection(collectionDtoId, seriesDtoIds)
            return notifyOn(ok) {
                collectionsChanged(listOf(collectionDtoId), ContentChangeKind.MembershipChanged)
            }
        }
        val clients = sessionManager.clients.value ?: return false
        val ok = runCatching {
            clients.collections
                .updateCollectionById(collectionDtoId, CollectionUpdateDto(seriesIds = seriesDtoIds, ordered = true))
                .awaitSuccess()
        }.getOrElse { error ->
            AppLog.w(TAG, "reorder collection $collectionDtoId threw: ${error.message}")
            false
        }
        AppLog.i(TAG, "reorder collection $collectionDtoId members=${seriesDtoIds.size} ok=$ok")
        if (ok && sessionManager.clients.value !== clients) return false
        return notifyOn(ok) { collectionsChanged(listOf(collectionDtoId), ContentChangeKind.MembershipChanged) }
    }

    /** Commit a read list's manual order. See [reorderCollectionSeries]. */
    suspend fun reorderReadListBooks(readListDtoId: String, bookDtoIds: List<String>): Boolean {
        if (com.kmworks.kmreader.core.local.LocalIds.isReadList(readListDtoId)) {
            val ok = localCatalog.reorderReadList(readListDtoId, bookDtoIds)
            return notifyOn(ok) {
                readListsChanged(listOf(readListDtoId), ContentChangeKind.MembershipChanged)
            }
        }
        val clients = sessionManager.clients.value ?: return false
        val ok = runCatching {
            clients.readlists
                .updateReadListById(readListDtoId, ReadListUpdateDto(bookIds = bookDtoIds, ordered = true))
                .awaitSuccess()
        }.getOrElse { error ->
            AppLog.w(TAG, "reorder read list $readListDtoId threw: ${error.message}")
            false
        }
        AppLog.i(TAG, "reorder read list $readListDtoId members=${bookDtoIds.size} ok=$ok")
        if (ok && sessionManager.clients.value !== clients) return false
        return notifyOn(ok) { readListsChanged(listOf(readListDtoId), ContentChangeKind.MembershipChanged) }
    }

    /** Do not publish an old account's completed write into a newly active account's screens. */
    private fun ensureCurrentSession(clients: ApiClients) {
        if (sessionManager.clients.value !== clients) {
            throw IllegalStateException("Active server changed while the write was in flight")
        }
    }

    /** Preserve the legacy Boolean API for single-item menus without swallowing coroutine cancellation. */
    private suspend fun actionOrFalse(action: suspend () -> Unit): Boolean = try {
        action()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /**
     * Propagate a successful write to the screens showing that content. The change is built lazily so a
     * failed call allocates nothing.
     */
    private inline fun notifyOn(ok: Boolean, change: () -> ContentChange): Boolean {
        if (ok) contentChangeBus.notify(change())
        return ok
    }

    private class NoActiveSessionException : IllegalStateException("No active server session")
}
