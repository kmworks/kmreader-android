package com.kmworks.kmreader.core.sse

import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ApiClients
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener

/** Server-sent events long connection (mirrors Core/Network/SSEService.swift). */
@Singleton
class SseService @Inject constructor(
    private val scope: CoroutineScope,
    private val taskQueueStore: TaskQueueStore,
) {

    private val _connectionState = MutableStateFlow<SseConnectionState>(SseConnectionState.Disconnected)
    val connectionState = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<SseEvent>(extraBufferCapacity = 64)
    val events = _events.asSharedFlow()

    private val _lastEventAt = MutableStateFlow<Long?>(null)
    val lastEventAt = _lastEventAt.asStateFlow()

    /**
     * When a *content* frame last arrived. [lastEventAt] moves on the server's 10 s counter too, so it cannot tell
     * "the stream carries content" from "the socket is merely open": the watchdog in SseContentSync needs the
     * narrower fact and falls back to a re-read when the stream has been silent for longer than it should be.
     */
    private val _lastContentAt = MutableStateFlow<Long?>(null)
    val lastContentAt = _lastContentAt.asStateFlow()

    private val _streamGaps = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /**
     * Emitted every time the app (re)opens the stream, i.e. "whatever happened while this socket did not exist was
     * never delivered". Screens answer it by re-reading their own query once (see SseContentSync).
     *
     * The resume cursor cannot be trusted to cover that gap: the server's first frame of every connection is the
     * task-queue snapshot, which carries no id, and keep-alives are protocol comments, so a plain reconnect has
     * nothing to replay with. iOS does not rely on the cursor either — `scenePhase == .active` reconnects *and*
     * refreshes the dashboard sections — and the missing half of that pair here is why a change made on another
     * device (or in another app while this one was in the background) never showed up.
     */
    val streamGaps = _streamGaps.asSharedFlow()

    private var lastGapSignalAt = 0L

    /**
     * A stop()/restart() is always a hole: the socket did not exist for that stretch, so the next open announces a
     * gap regardless of [GAP_SIGNAL_MIN_INTERVAL_MS]. The rate limit exists only for the reconnect loop's own
     * retries, which can flap every few seconds on a bad network without anything having changed for the user.
     */
    private var gapPending = false

    private var connectJob: Job? = null
    private var eventSource: EventSource? = null
    private var lastEventId: String? = null

    /**
     * The server refused the credentials of the current attempt (401/403). Retrying cannot fix that, so [runLoop]
     * gives up instead of hammering the endpoint — and the self-heal in RootViewModel reads this so its
     * "eligible but not connected" guard does not spend every tick re-dialling a request that always answers 401.
     * Cleared by the next [start], i.e. by a re-login, an instance switch, or a foreground restart.
     */
    @Volatile
    var credentialsRejected: Boolean = false
        private set

    /**
     * Instance the cursor belongs to (mirrors the iOS `cursorInstanceId`): switching server or account clears the
     * resume point, because an event id from one stream means nothing to another.
     *
     * Keyed on [ApiClients.baseUrl] + account, not on the cache namespace: endpoint switching keeps the same
     * instance (and therefore the same cache namespace) but changes the host, and a `Last-Event-ID` issued by
     * the public address must not be replayed against the LAN one.
     */
    private var cursorInstance: String? = null
    private var activeClients: ApiClients? = null

    private val connectionLock = Any()

    @Volatile
    private var connectionGeneration = 0L

    private fun isCurrent(generation: Long): Boolean = connectionGeneration == generation

    /** Run a non-suspending state mutation only if its OkHttp callback still owns the connection. */
    private fun ifCurrent(generation: Long, action: () -> Unit): Boolean = synchronized(connectionLock) {
        if (!isCurrent(generation)) return@synchronized false
        action()
        true
    }

    /** Stream identity for the resume cursor: host + account. */
    private fun streamIdentity(clients: ApiClients): String =
        "${clients.baseUrl}#${clients.config.username}"

    /**
     * Open (or rebuild after switching instance) the long connection; repeated calls for the same instance are idempotent.
     *
     * A rebuild keeps the cursor on purpose: the server replays what the previous socket missed, so the seconds spent
     * reconnecting do not become events the screens never hear about.
     */
    fun start(clients: ApiClients) {
        synchronized(connectionLock) {
            // Another server instance / account / address never resumes the previous stream's cursor
            val identity = streamIdentity(clients)
            if (cursorInstance != identity) {
                lastEventId = null
                cursorInstance = identity
            }
            // Only the same object keeps the existing loop. SessionManager already deduplicates
            // unrelated writes, and a rebuilt client owns a new reachability generation that this
            // loop must use even when URL/credentials and the SSE cursor stay compatible.
            if (connectJob != null && activeClients === clients) return
            // Invalidate the retired attempt before cancel() can invoke its listener synchronously.
            val generation = ++connectionGeneration
            cancelLoop("rebuilt client")
            activeClients = clients
            credentialsRejected = false
            val job = scope.launch { runLoop(clients, generation) }
            connectJob = job
            // The loop can also end on its own (rejected credentials); forget the job so a later start() is not a no-op
            job.invokeOnCompletion {
                synchronized(connectionLock) {
                    if (connectJob === job) connectJob = null
                }
            }
        }
    }

    /**
     * Disconnect and stop reconnecting (logout, toggle off, or the app leaving the foreground).
     *
     * [reason] is carried into the log. The gate in RootViewModel is the only thing that ever dials, so
     * "the stream stopped" on its own answers nothing: which of its inputs failed decides whether anything
     * will dial again — that is the difference between a 2 s hole and a stream that stays dead for the rest
     * of the session.
     *
     * [preserveCursor] keeps the `Last-Event-ID` resume point. Only an explicit logout or an instance change drops it
     * (mirrors iOS `disconnect(resettingCursor:)`); a plain disconnect, including the background trip iOS performs in
     * `scenePhase == .background`, must keep it or the server has nothing to replay on the way back.
     */
    fun stop(reason: String = "unspecified", preserveCursor: Boolean = true) {
        synchronized(connectionLock) {
            // Invalidate callbacks before cancelling the socket: OkHttp may report that cancellation
            // from another thread, and none of those late callbacks belongs to the next connection.
            connectionGeneration++
            cancelLoop(reason)
            activeClients = null
            gapPending = true
            if (!preserveCursor) {
                lastEventId = null
                cursorInstance = null
            }
            // The queue belonged to this socket; see TaskQueueStore.clear() (iOS does the same in `disconnect`).
            taskQueueStore.clear()
            _connectionState.value = SseConnectionState.Disconnected
        }
    }

    /**
     * Drop the current socket and open a fresh one against the same instance (foreground return, tap-to-retry).
     *
     * Needed because a silently dead socket produces no failure at all: the read timeout notices it eventually, but
     * after a background trip or a network switch the app can be back on screen long before that. Re-entering
     * `connect()` on foreground is what the iOS app does, and reusing the cursor makes the gap free.
     */
    fun restart(clients: ApiClients, reason: String = "restart") {
        stop(reason)
        start(clients)
    }

    private fun cancelLoop(reason: String) {
        val hadLoop = connectJob != null
        connectJob?.cancel()
        connectJob = null
        eventSource?.cancel()
        eventSource = null
        // Named so the log answers "what tore the stream down" instead of leaving it to guesswork: the lifecycle
        // trip, the logout, a start() that really did switch instance — and now which input the gate rejected.
        if (hadLoop) AppLog.d(TAG, "SSE loop stopped ($reason) from ${callerTag()}")
    }

    private suspend fun runLoop(clients: ApiClients, generation: Long) {
        // A loop superseded before its first dial used to disappear without a single line: the "SSE connecting" below
        // sits inside the generation guard, so the log read as "loop stopped" followed by silence — indistinguishable
        // from a stop that nothing undid. Say it out loud instead.
        if (!currentCoroutineContext().isActive || !isCurrent(generation)) {
            AppLog.d(TAG, "SSE loop #$generation superseded before dialling")
            return
        }
        var backoffMs = INITIAL_BACKOFF_MS
        while (currentCoroutineContext().isActive && isCurrent(generation)) {
            AppLog.d(TAG, "SSE connecting to ${clients.baseUrl}/sse/v1/events")
            if (!ifCurrent(generation) { _connectionState.value = SseConnectionState.Connecting }) break
            val attempt = connectOnce(clients, generation)
            if (!currentCoroutineContext().isActive || !isCurrent(generation)) break
            if (attempt.rejected) {
                // Credentials the server refuses cannot be fixed by retrying. Leave the switch alone and wait for a
                // re-login / foreground restart instead of hammering the endpoint with a request that always fails.
                AppLog.w(TAG, "SSE stopped: the server rejected the credentials")
                ifCurrent(generation) {
                    _connectionState.value = SseConnectionState.Disconnected
                    activeClients = null
                    credentialsRejected = true
                }
                return
            }
            if (attempt.opened) backoffMs = INITIAL_BACKOFF_MS
            val retrySeconds = (backoffMs / 1000L).toInt()
            if (!ifCurrent(generation) {
                    _connectionState.value = SseConnectionState.Retrying(retrySeconds)
                }
            ) break
            AppLog.d(TAG, "SSE retrying in ${retrySeconds}s")
            delay(backoffMs)
            if (!attempt.opened) backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    /** One attempt: whether it opened the stream, and whether the server refused the credentials. */
    private class Attempt(val opened: Boolean, val rejected: Boolean = false)

    /** A single connection; suspends until the connection drops and reports what that attempt produced. */
    private suspend fun connectOnce(clients: ApiClients, generation: Long): Attempt {
        var didOpen = false
        var rejected = false
        var frameCount = 0
        var contentCount = 0
        val closed = CompletableDeferred<Unit>()
        if (!isCurrent(generation)) return Attempt(opened = false)
        val resumeId = synchronized(connectionLock) { lastEventId }
        val request = Request.Builder()
            .url(clients.baseUrl + "/sse/v1/events")
            .header("Accept", "text/event-stream")
            .apply { resumeId?.let { header("Last-Event-ID", it) } }
            .build()
        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                val accepted = ifCurrent(generation) {
                    didOpen = true
                    _connectionState.value = SseConnectionState.Connected
                    signalGap()
                }
                if (!accepted) {
                    eventSource.cancel()
                    closed.complete(Unit)
                    return
                }
                AppLog.i(TAG, "SSE connected (${clients.baseUrl})")
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                val name = type ?: "message"
                val now = System.currentTimeMillis()
                ifCurrent(generation) {
                    // A live frame is stronger evidence than a failed unrelated API call: only this
                    // current socket may clear the verdict, never a retired connection's late frame.
                    clients.recordReachable()
                    if (id != null) lastEventId = id
                    _lastEventAt.value = now
                    _events.tryEmit(SseEvent(name = name, data = data, atMillis = now))
                    frameCount++
                    // Keep-alives stay out of the log (the server ticks its task counter every 10 s, which would be pure
                    // noise); the per-connection summary below still reports how many frames the stream carried, so
                    // "silent socket" and "healthy stream" remain distinguishable. Content events are rare enough to log.
                    // The task counter is still delivered to [events]: SseContentSync turns it into the queue badge.
                    if (name != TASK_QUEUE_STATUS) {
                        contentCount++
                        _lastContentAt.value = now
                        AppLog.d(TAG, "SSE event $name id=${id ?: "-"}")
                    }
                }
            }

            override fun onClosed(eventSource: EventSource) {
                if (isCurrent(generation)) AppLog.d(TAG, "SSE stream closed by the server")
                closed.complete(Unit)
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                val code = response?.code
                response?.close()
                if (!isCurrent(generation)) {
                    closed.complete(Unit)
                    return
                }
                when {
                    code == 401 || code == 403 -> {
                        rejected = true
                        AppLog.w(TAG, "SSE rejected: HTTP $code (credentials refused or session expired)")
                    }
                    // "Canceled" here is our own stop()/restart tearing the in-flight call down, not a connection
                    // problem; logging it as a failure is what used to bury the real errors in the log.
                    t is IOException && t.message.equals("Canceled", ignoreCase = true) ->
                        AppLog.d(TAG, "SSE attempt cancelled")

                    else -> AppLog.w(TAG, "SSE connection failed: ${t?.message ?: "HTTP $code"}")
                }
                closed.complete(Unit)
            }
        }
        val source = clients.newEventSource(request, listener)
        val registered = synchronized(connectionLock) {
            if (!isCurrent(generation)) {
                false
            } else {
                eventSource = source
                true
            }
        }
        if (!registered) {
            source.cancel()
            return Attempt(opened = false)
        }
        return try {
            // Critical: hold the connection until it drops; returning at onOpen would leak a new connection
            // every 2s, and once OkHttp's 5-per-host limit is reached every request (incl. covers) starves
            closed.await()
            Attempt(didOpen, rejected)
        } finally {
            // One line per connection answers the only question the log could not: did the stream sit idle
            // (product of a dead socket) or was it just never handed a content frame.
            if (didOpen) AppLog.d(TAG, "SSE connection ended: $frameCount frames, $contentCount content")
            source.cancel()
            synchronized(connectionLock) {
                // A retired attempt must never clear the replacement's socket reference.
                if (eventSource === source) eventSource = null
            }
        }
    }

    /**
     * Announce that this stream starts with a hole. Rate limited: a flapping network makes the loop reconnect
     * every few seconds, and a re-read for each of them would cost more than the freshness it buys.
     */
    private fun signalGap() {
        val now = System.currentTimeMillis()
        val forced = gapPending
        if (!forced && now - lastGapSignalAt < GAP_SIGNAL_MIN_INTERVAL_MS) return
        gapPending = false
        lastGapSignalAt = now
        AppLog.d(TAG, "SSE gap announced: screens will re-read")
        _streamGaps.tryEmit(Unit)
    }

    /** `Class.method` of the nearest caller outside this class, so a stop in the log names its trigger. */
    private fun callerTag(): String =
        Throwable().stackTrace.firstOrNull {
            it.className.startsWith("com.kmworks") && !it.className.endsWith("SseService")
        }?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "unknown"

    internal companion object {
        const val TAG = "SseService"
        const val INITIAL_BACKOFF_MS = 2_000L
        const val MAX_BACKOFF_MS = 60_000L

        /**
         * The server's admin-only task counter, re-sent every 10 s while the queue is non-empty: it is both the
         * cheapest keep-alive the stream has and the queue snapshot [TaskQueueStore] publishes. It carries no content
         * delta, so it stays out of the content-frame accounting and out of the event log.
         */
        internal const val TASK_QUEUE_STATUS = "TaskQueueStatus"

        /** Quiet period between two gap announcements, so a flapping stream cannot turn into a re-read storm. */
        const val GAP_SIGNAL_MIN_INTERVAL_MS = 20_000L
    }
}
