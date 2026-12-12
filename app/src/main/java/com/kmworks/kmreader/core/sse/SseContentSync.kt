package com.kmworks.kmreader.core.sse

import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.ThumbnailCache
import com.kmworks.kmreader.core.data.booksChanged
import com.kmworks.kmreader.core.data.collectionsChanged
import com.kmworks.kmreader.core.data.readListsChanged
import com.kmworks.kmreader.core.data.seriesChanged
import com.kmworks.kmreader.core.data.smartListsChanged
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.reading.ProgressSyncService
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Forwards SSE events onto [ContentChangeBus] so screens can patch by id instead of reloading themselves.
 *
 * Before this class each screen subscribed to [SseService] on its own and re-read its whole query three seconds
 * after any relevant event: a reply on one book reloaded the entire library page. The server's payload already says
 * *which* entity changed, so the same information can travel down the local-write channel and reach the screen as a
 * row-level patch.
 *
 * Events are not forwarded one by one: a burst (a series import touches hundreds of books) is accumulated for
 * [WINDOW_MILLIS] and sent as one change carrying the union of ids. Past [MAX_IDS_PER_CHANGE] the union stops being
 * useful — no screen should issue hundreds of row requests — so it degrades to a single "reload" signal.
 */
@Singleton
class SseContentSync @Inject constructor(
    private val sseService: SseService,
    private val parser: SseChangeParser,
    private val contentChangeBus: ContentChangeBus,
    private val thumbnailCache: ThumbnailCache,
    private val taskQueueStore: TaskQueueStore,
    private val scope: CoroutineScope,
    private val sessionManager: SessionManager,
    private val progressSyncService: ProgressSyncService,
) {

    private var job: Job? = null

    /** A change that could not be classified: the next flush sends one reload instead of ids. */
    private var unknown = false
    private val mutex = Mutex()
    private val pending = LinkedHashMap<Carrier, Pending>()
    private val flushSignal = Channel<Unit>(Channel.CONFLATED)

    /** Idempotent; called once per process start (RootViewModel), the connection itself is still owned by SseService. */
    fun start() {
        if (job != null) return
        job = scope.launch {
            coroutineScope {
                launch { collectEvents() }
                launch { collectGaps() }
                launch { watchdog() }
                launch { flushSignal.receiveAsFlow().debounce(WINDOW_MILLIS).collect { flush() } }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        flushSignal.trySend(Unit)
    }

    /**
     * A (re)opened stream starts with a hole (see [SseService.streamGaps]): whatever changed while the socket did
     * not exist was never delivered and cannot be replayed, because the server's first frame carries no id.
     *
     * The answer is the same one iOS gives when the scene becomes active — re-read the current state instead of
     * waiting for an announcement. It goes out as an unclassifiable change on both channels, so every screen that
     * observes changes re-reads its own query once (debounced) and the dashboard takes it as a full refresh.
     */
    private suspend fun collectGaps() {
        sseService.streamGaps.collect {
            contentChangeBus.notify(ContentChange.Unknown)
        }
    }

    /**
     * A stream can be open and still never hand the app a single content frame (the server keeps the socket busy with
     * its own keep-alives, or something between the two drops the payload frames while leaving the connection alive).
     * No failure ever surfaces in that state, so nothing would re-read: the app would show "connected" and stale data
     * indefinitely.
     *
     * This watchdog is the answer to that: while connected, if not one content frame has arrived for
     * [SILENCE_RESYNC_MILLIS], treat the stream as useless and re-read once, repeating until it proves it can deliver.
     * The moment one content frame arrives the watchdog stops firing, so a healthy stream costs nothing.
     */
    private suspend fun watchdog() {
        while (currentCoroutineContext().isActive) {
            delay(SILENCE_RESYNC_MILLIS)
            if (sseService.connectionState.value !is SseConnectionState.Connected) continue
            // One content frame is proof the path carries content: after it, only a real event triggers a re-read.
            if (sseService.lastContentAt.value != null) continue
            AppLog.d(TAG, "SSE silent since connecting; screens asked to re-read")
            contentChangeBus.notify(ContentChange.Unknown)
        }
    }

    private suspend fun collectEvents() {
        sseService.events.collect { event ->
            // The queue snapshot is not a content change: no row it names can be patched, and the ids it carries are
            // task classes, not entities. It is the only live "the server is working" signal, so it goes to the
            // store the server screens read. Being the first frame of every connection, it also refills the badge
            // after a reconnect without an extra request.
            if (event.name == SseService.TASK_QUEUE_STATUS) {
                parser.parseTaskQueue(event.data)?.let { queue ->
                    taskQueueStore.update(queue.count, queue.countByType)
                }
                return@collect
            }
            // Progress events carry ids only. Re-read the book so the mirror (and therefore an
            // offline resume) converges with a change made on the web UI or another device. The
            // store refuses to overwrite a pending local write, so this cannot undo the reader.
            parser.readProgressEntity(event)?.let { (name, entityId) ->
                val namespace = sessionManager.clients.value?.cacheNamespace ?: return@let
                scope.launch(Dispatchers.IO) {
                    progressSyncService.refreshFromSse(namespace, name, entityId)
                }
            }
            val parsed = runCatching { parser.parse(event) }.getOrNull() ?: return@collect
            if (parsed.coverDtoIds.isNotEmpty()) refreshCovers(event, parsed)
            val change = parsed.change ?: return@collect
            // A library change is configuration, not a row. The screens that cache the library list (browse scope,
            // download filters, stats, tracker settings, media management) listen for this kind by name, and the
            // screens that observe changes reload on anything they cannot patch — so it is forwarded as itself
            // instead of being folded into the batched reload below (carrierOf has no carrier for it).
            if (change is ContentChange.Libraries) {
                contentChangeBus.notify(change, fromSse = true)
                return@collect
            }
            mutex.withLock { accumulate(change) }
            flushSignal.trySend(Unit)
        }
    }

    private fun accumulate(change: ContentChange) {
        val carrier = carrierOf(change)
        if (carrier == null) {
            unknown = true
            return
        }
        val entry = pending.getOrPut(carrier) { Pending() }
        entry.ids += change.dtoIds
        when (change) {
            is ContentChange.Books -> entry.libraryIds += change.libraryId
            is ContentChange.Series -> entry.libraryIds += change.libraryId
            else -> Unit
        }
        entry.kinds += change.kind
        if (change.kind == ContentChangeKind.ReadStateChanged && change.read == false) entry.unread = true
    }

    private suspend fun flush() {
        val (snapshot, sawUnknown) = mutex.withLock {
            val copy = pending.toList()
            pending.clear()
            val flag = unknown
            unknown = false
            copy to flag
        }
        if (sawUnknown) {
            contentChangeBus.notify(ContentChange.Unknown)
            // An unknown change already costs every screen a reload; the accumulated ids would only add requests.
            if (snapshot.isEmpty()) return
        }
        snapshot.forEach { (carrier, entry) -> notifyCarrier(carrier, entry) }
    }

    private fun notifyCarrier(carrier: Carrier, entry: Pending) {
        val ids = entry.ids
        if (ids.isEmpty()) return
        val kind = mergedKind(entry.kinds)
        if (ids.size > MAX_IDS_PER_CHANGE || kind == null) {
            contentChangeBus.notify(ContentChange.Unknown)
            return
        }
        // One library id means every row in the union belongs to it; several mean the union is unscoped.
        val libraryId = entry.libraryIds.singleOrNull()
        val change = when (carrier) {
            Carrier.Books -> booksChanged(ids, kind, read = entry.unread.takeIf { it }, libraryId = libraryId)
            Carrier.Series -> seriesChanged(ids, kind, read = entry.unread.takeIf { it }, libraryId = libraryId)
            Carrier.Collections -> collectionsChanged(ids, kind)
            Carrier.ReadLists -> readListsChanged(ids, kind)
            Carrier.SmartLists -> smartListsChanged(ids, kind)
        }
        // Marked as SSE-originated: the dashboard owns this event through its direct collector (and its
        // auto-refresh switch), so the bus copy must not refresh it a second time or with the switch off.
        contentChangeBus.notify(change, fromSse = true)
    }

    /** Deletion dominates; a create mixed with other changes cannot be expressed as a patch, so it becomes unknown. */
    private fun mergedKind(kinds: Set<ContentChangeKind>): ContentChangeKind? = when {
        kinds.isEmpty() -> null
        kinds.size == 1 -> kinds.first()
        ContentChangeKind.Deleted in kinds -> ContentChangeKind.Deleted
        ContentChangeKind.Created in kinds -> null
        else -> ContentChangeKind.Touched
    }

    /**
     * Drops the cached image of every cover an event touched. A cover-only event carries no [ContentChange] (the
     * rows themselves did not change), so the entity kind falls back to the event name.
     */
    private fun refreshCovers(event: SseEvent, parsed: ParsedSseChange) {
        val carrier = parsed.change?.let { carrierOf(it) } ?: carrierOfName(event.name) ?: return
        parsed.coverDtoIds.forEach { dtoId ->
            val stableId = when (carrier) {
                Carrier.Books -> DetailIdRegistry.bookStableId(dtoId)
                Carrier.Series -> DetailIdRegistry.seriesStableId(dtoId)
                Carrier.Collections -> DetailIdRegistry.collectionStableId(dtoId)
                Carrier.ReadLists -> DetailIdRegistry.readListStableId(dtoId)
                Carrier.SmartLists -> DetailIdRegistry.smartListStableId(dtoId)
            }
            // Not registered yet (no screen showed it) means no cached cover to drop.
            stableId?.let { thumbnailCache.refresh(it) }
        }
    }

    /** Entity kind of a cover-only event, for the events that carry no [ContentChange] of their own. */
    private fun carrierOfName(name: String): Carrier? = when {
        name.startsWith("SmartListThumbnail") -> Carrier.SmartLists
        name.startsWith("ThumbnailSeriesCollection") -> Carrier.Collections
        name.startsWith("ThumbnailReadList") -> Carrier.ReadLists
        name.startsWith("ThumbnailBook") -> Carrier.Books
        name.startsWith("ThumbnailSeries") -> Carrier.Series
        else -> null
    }

    private fun carrierOf(change: ContentChange): Carrier? = when (change) {
        is ContentChange.Books -> Carrier.Books
        is ContentChange.Series -> Carrier.Series
        is ContentChange.Collections -> Carrier.Collections
        is ContentChange.ReadLists -> Carrier.ReadLists
        is ContentChange.SmartLists -> Carrier.SmartLists
        // No cover cache entry is keyed by library.
        is ContentChange.Libraries -> null
        ContentChange.Unknown -> null
    }

    private class Pending {
        val ids: MutableSet<String> = mutableSetOf()
        val kinds: MutableSet<ContentChangeKind> = mutableSetOf()
        /** Null is kept: an event without a library id makes the whole batch unscoped. */
        val libraryIds: MutableSet<String?> = mutableSetOf()
        var unread: Boolean = false
    }

    private enum class Carrier { Books, Series, Collections, ReadLists, SmartLists }

    private companion object {
        /**
         * Quiet time before a burst is forwarded. Long enough that a multi-entity change (a collection edit adding
         * twenty series) arrives as one signal, short enough that the screen still feels immediate.
         */
        const val WINDOW_MILLIS = 350L

        /** Above this, patch-per-row stops being cheaper than the reload it replaces. */
        const val MAX_IDS_PER_CHANGE = 100

        /**
         * How long a connected stream may stay silent before the watchdog re-reads on its behalf. Longer than the
         * server's 15 s keep-alive and its 10 s task counter so a merely quiet moment is never mistaken for a stuck
         * stream.
         */
        const val SILENCE_RESYNC_MILLIS = 45_000L

        const val TAG = "SseContentSync"
    }
}
