package com.kmworks.kmreader.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.auth.ProtectedAccessController
import com.kmworks.kmreader.core.auth.ProtectedAccessGate
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.download.DownloadedIndex
import com.kmworks.kmreader.core.local.linked.LocalLinkedLibraryManager
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.local.session.InstanceCapabilities
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.SessionTokenStore
import com.kmworks.kmreader.core.network.ServerFailoverCoordinator
import com.kmworks.kmreader.core.reader.EpubBookmarkRepository
import com.kmworks.kmreader.core.reading.ProgressSyncService
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.core.sse.SseConnectionState
import com.kmworks.kmreader.core.sse.SseContentSync
import com.kmworks.kmreader.core.sse.SseEventKind
import com.kmworks.kmreader.core.sse.SseService
import com.kmworks.kmreader.core.sse.TaskQueueStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Startup session gate.
 *
 * The saved server config lives in DataStore, so its first value only arrives after the disk read.
 * Starting the gate at "signed out" would therefore flash the login page for a frame on every cold
 * start (and, on a slow device, for long enough to see); [Loading] keeps that frame empty instead.
 */
enum class SessionGate { Loading, SignedIn, SignedOut }

/** Session gating: a configured Komga instance or On My Device counts as signed in; also drives SSE startup. */
@HiltViewModel
class RootViewModel @Inject constructor(
    private val configStore: ServerConfigStore,
    private val appSettings: AppSettingsStore,
    private val sseService: SseService,
    private val sseContentSync: SseContentSync,
    private val taskQueueStore: TaskQueueStore,
    private val sessionManager: SessionManager,
    private val detailRepository: DetailRepository,
    private val downloadRepository: DownloadRepository,
    private val serverReachability: ServerReachability,
    private val sessionTokens: SessionTokenStore,
    private val failoverCoordinator: ServerFailoverCoordinator,
    private val bookmarkRepository: EpubBookmarkRepository,
    private val localLibraries: LocalLinkedLibraryManager,
    private val progressSyncService: ProgressSyncService,
    val protectedAccess: ProtectedAccessController,
) : ViewModel() {

    /** Protected-server access gate: the root renders an instance only once this allows it. */
    val protectedGate: StateFlow<ProtectedAccessGate> = protectedAccess.gate

    /** Drives FLAG_SECURE while a protected server is unlocked with background-lock enabled. */
    val maskSnapshots: StateFlow<Boolean> = protectedAccess.maskSnapshots

    val config: StateFlow<ServerConfig?> = configStore.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Explicit active instance; Local Mode is signed in without a [ServerConfig]. */
    val activeSession: StateFlow<ActiveSession> = configStore.activeSession
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveSession.SignedOut)

    /**
     * Monotonic instance-identity epoch. Bumped whenever the active instance changes (switch / login /
     * local / logout), so the tab skeleton can drop every tab's saved scroll state on a switch — even
     * when switching back to a server whose [ActiveSession] value compares equal. Same-instance writes
     * (lastUsedAt, endpoint) leave it untouched.
     */
    val sessionEpoch: StateFlow<Long> = configStore.sessionEpoch
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    /** Feature gates for the active instance (server transports vs local ownership). */
    val capabilities: StateFlow<InstanceCapabilities> = activeSession
        .map(InstanceCapabilities::of)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            InstanceCapabilities.of(ActiveSession.SignedOut),
        )

    /** Eagerly collected so the gate is already resolved when the first frame is drawn. */
    val sessionGate: StateFlow<SessionGate> = configStore.activeSession
        .map { session -> if (session.isSignedIn) SessionGate.SignedIn else SessionGate.SignedOut }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionGate.Loading)

    /** Server reachability: drives the global offline indicator, but never while On My Device owns the session. */
    val serverOffline: StateFlow<Boolean> = combine(
        serverReachability.offline,
        activeSession,
    ) { offline, session ->
        offline && session is ActiveSession.Komga
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * The server's task queue as the live stream last announced it (empty once disconnected). Read by the settings
     * entry and the server screens, so "the server is scanning" is visible without opening a page that polls for it.
     */
    val taskQueue: StateFlow<TaskQueueStore.Snapshot> = taskQueueStore.snapshot

    /** Whether this exact book can be read from a complete download owned by the active instance. */
    suspend fun isBookDownloadedForActiveInstance(bookDtoId: String): Boolean {
        val namespace = sessionManager.clients.value?.cacheNamespace ?: return false
        return downloadRepository.isBookDownloaded(bookDtoId, namespace)
    }

    /** True while a tap on the offline indicator has a probe request in flight. */
    val probingServer: StateFlow<Boolean> get() = _probingServer
    private val _probingServer = MutableStateFlow(false)

    /** Part of the SSE gate: a client rebuild while backgrounded must not reopen the socket. */
    private val foreground = MutableStateFlow(false)

    /** When the health guard first noticed "eligible but not connected"; 0 while the stream is fine or idle. */
    private var notConnectedSince = 0L

    /**
     * Tap-to-retry on the offline indicator: fire one lightweight authenticated request. The OkHttp
     * interceptor does the bookkeeping (a response of any status clears the offline flag, another
     * network failure keeps it); on success the SSE loop — possibly asleep in exponential backoff —
     * is restarted so the live connection comes back immediately instead of at the next retry tick.
     */
    fun retryConnection() {
        if (_probingServer.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _probingServer.value = true
            try {
                recoverConnection()
            } finally {
                _probingServer.value = false
            }
        }
    }

    /** Try alternate addresses first, then the active one. Recovery itself must not depend on SSE being enabled. */
    private suspend fun recoverConnection() {
        // A reachable backup address is the better answer: its new client activates a fresh
        // reachability generation, and the regular session gate starts SSE when appropriate.
        if (failoverCoordinator.attemptFailover()) return
        val clients = sessionManager.clients.value ?: return
        try {
            clients.serverApi.getServerInfo().execute()
        } catch (_: Exception) {
            // Still unreachable: the interceptor already counted the failure.
        }
        if (!serverReachability.offline.value) {
            // The probe is the proof we are back: queued progress from the offline stretch is
            // replayed here as well as on the regular session/foreground gate.
            replayPendingProgress()
            if (foreground.value && sseEnabled.value) {
                sessionManager.clients.value?.let { sseService.restart(it, reason = "probe succeeded") }
            }
        }
    }

    /**
     * The app came back to the foreground (wired to the activity lifecycle in AppRoot, the Android counterpart of the
     * iOS `scenePhase == .active` handling).
     *
     * A socket that died while the app was not visible rarely reports anything: Wi-Fi power save, a NAT table drop or
     * a server restart leaves it half-open, and from the outside that is indistinguishable from a healthy idle stream.
     * Opening a fresh connection on foreground is the only reliable proof, and the kept cursor means the server replays
     * whatever happened while the app was away, so the screens catch up instead of silently staying stale.
     *
     * On My Device gets the same treatment for its own content, exactly as iOS does in
     * `InstanceLifecycleCoordinator.handleScenePhase`: linked folders are rescanned here (30 s throttled, see
     * `LocalLinkedLibraryManager.scanOnForeground`), because nothing else would ever notice a file the user dropped
     * into one of them — this app schedules no periodic scan.
     */
    fun onForeground() {
        // The protected-server gate sees the same trip (iOS sceneDidBecomeActive): a server locked
        // in the background either prompts once or leaves for the configured safe instance.
        protectedAccess.onForeground()
        // The collector below opens a fresh stream after the ON_STOP disconnect. When the server was
        // unreachable, probe independently of that stream so disabling SSE does not disable recovery.
        val alreadyForeground = foreground.value
        foreground.value = true
        // On My Device refreshes its own content on the same trip, independently of SSE: linked folders
        // are rescanned here (30 s throttled, see LocalLinkedLibraryManager.scanOnForeground).
        viewModelScope.launch(Dispatchers.IO) {
            if (configStore.activeSession.first() is ActiveSession.Local) {
                localLibraries.scanOnForeground()
            }
        }
        if (serverReachability.offline.value) {
            viewModelScope.launch(Dispatchers.IO) { recoverConnection() }
            return
        }
        // The collector only acts on a *change* of its triple, so a trip that arrives while it is already
        // "foreground" — the ON_STOP was missed, the ViewModel outlived the activity that reported it, a
        // stream was stopped by something nobody undoes — leaves nobody to dial. On every such trip, prove
        // the link here the way iOS re-enters `connect()` on `scenePhase == .active`. When the flip did go
        // through, the collector is already dialling and this is a no-op.
        if (alreadyForeground) healLiveStream()
    }

    /**
     * The app left the foreground: drop the socket instead of letting it rot while nothing is on screen (mirrors the
     * iOS disconnect in `scenePhase == .background`). The cursor is kept, so the return trip resumes the stream.
     */
    fun onBackground() {
        // Lock a protected server before anything else (iOS sceneDidEnterBackground): the cover
        // goes up and the cached authentication is revoked for the next return.
        protectedAccess.onBackground()
        // Stop first, so the log names the lifecycle trip ("background") instead of the collector's echo of it.
        sseService.stop("background")
        foreground.value = false
    }

    /**
     * Re-dial a stream that should be live and is not.
     *
     * The invariant this enforces is the one nothing else owns: *eligible* (a client, the switch on, the app in the
     * foreground) has to mean *connected*. Everything else in the app reacts to events — the gate to a change of its
     * triple, the loop to its own failures, the content watchdog to silence on a socket it believes is open — so a
     * stop whose cause has since vanished (a missed ON_START, a client rebuild that landed between two emissions, a
     * socket that gave up) used to leave the stream dead for the rest of the session, with a log that only said
     * "SSE loop stopped from RootViewModel$1$2.emit".
     */
    private fun healLiveStream(now: Long = System.currentTimeMillis()) {
        // Nothing to prove off-screen, switched off, signed out — or while the server is known to be down, where
        // the loop's own exponential backoff already owns the stretch and an extra dial every half minute would
        // only add noise to a real outage.
        if (!foreground.value || !sseEnabled.value || serverReachability.offline.value) {
            notConnectedSince = 0L
            return
        }
        // A locked (or still unlocking) protected instance stays silent: no dial until the gate opens.
        if (protectedAccess.gate.value !is ProtectedAccessGate.Unlocked) {
            notConnectedSince = 0L
            return
        }
        // Signed in to a *server*: On My Device has no stream, and a logout in flight (config cleared a moment
        // later) must not be undone by a dial of its own.
        if (sessionManager.activeSession.value !is ActiveSession.Komga) {
            notConnectedSince = 0L
            return
        }
        val clients = sessionManager.clients.value ?: run {
            notConnectedSince = 0L
            return
        }
        // Refused credentials are the one state retrying cannot improve: leave it to a re-login or a foreground
        // restart, exactly like the loop does (mirrors iOS, which stops reconnecting on 401 as well).
        if (sseService.credentialsRejected) return
        when (sseService.connectionState.value) {
            is SseConnectionState.Connected -> notConnectedSince = 0L
            // Nothing is scheduled at all in this state (stopped, or the loop gave up): dial at once.
            SseConnectionState.Disconnected -> reDial(clients)
            // Connecting / Retrying are in-progress: give the loop its backoff before stepping on it, and only
            // step in once the stretch is long enough that the loop itself is the problem.
            else -> {
                if (notConnectedSince == 0L) notConnectedSince = now
                if (now - notConnectedSince < STUCK_STREAM_MS) return
                reDial(clients)
            }
        }
    }

    private fun reDial(clients: ApiClients) {
        notConnectedSince = 0L
        AppLog.d(TAG, "SSE guard: eligible but not connected; re-dialling")
        sseService.restart(clients, reason = "stream guard")
    }

    /**
     * The only replay path for books that are not open. The session gate below fires on startup,
     * on sign-in and on every return to the foreground, so one call site covers all three.
     */
    private fun replayPendingBookmarks() {
        val namespace = bookmarkRepository.currentCacheNamespace() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            bookmarkRepository.replayAllPending(namespace)
        }
    }

    /** Same gate as bookmarks: startup, sign-in and every return to the foreground. */
    private fun replayPendingProgress() {
        val namespace = sessionManager.clients.value?.cacheNamespace ?: return
        viewModelScope.launch(Dispatchers.IO) {
            progressSyncService.syncPending(namespace)
        }
    }

    val sseConnectionState: StateFlow<SseConnectionState> = sseService.connectionState

    val sseLastEventAt: StateFlow<Long?> = sseService.lastEventAt

    val sseEnabled: StateFlow<Boolean> = appSettings.sseEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Downloaded books (and series aggregates) for the card badges; refreshed whenever a download finishes or is removed. */
    val downloadedIndex: StateFlow<DownloadedIndex> = downloadRepository.downloadedIndex
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadedIndex())

    init {
        // Before showing the app as offline, try the instance's other addresses.
        failoverCoordinator.start()
        // SSE: hold the long connection only while a session exists, the switch is on and the app
        // is foregrounded. In particular, a failover/client rebuild during ON_STOP must not dial again.
        // The protected-server gate joins the same condition (iOS activates the instance only after
        // the unlock): a locked or not-yet-unlocked instance keeps no live connection at all.
        viewModelScope.launch {
            combine(
                sessionManager.clients,
                appSettings.sseEnabled,
                foreground,
                protectedAccess.gate,
            ) { clients, enabled, isForeground, gate ->
                Triple(clients, enabled, isForeground && gate is ProtectedAccessGate.Unlocked)
            }
                .distinctUntilChanged()
                .collect { (clients, enabled, isForeground) ->
                    if (clients != null && enabled && isForeground) {
                        sseService.start(clients)
                    } else {
                        // Named: this collector is the only thing that ever dials, so which input failed is
                        // what decides whether anything will dial again — a 2 s hole or a stream that stays
                        // dead until the next foreground trip. Without it the log only said "stopped".
                        sseService.stop(
                            when {
                                clients == null -> "no active client"
                                !enabled -> "updates switched off"
                                else -> "not foreground"
                            },
                        )
                    }
                    // Bookmarks queued while offline outlive the reader that made them, so they are
                    // drained whenever a session becomes active — even with the live stream off.
                    if (clients != null && isForeground) {
                        replayPendingBookmarks()
                        replayPendingProgress()
                    }
                }
        }
        // The last resort for the one failure nothing else can see: eligible (session, switch on, foreground) but
        // not connected. The collector above only reacts to *changes* of its triple, `runLoop` never re-arms
        // itself, the content watchdog only re-reads data while Connected, and the offline pill's retry needs
        // the pill on screen — so a stream stopped by a condition that has since gone away used to stay dead for
        // the rest of the session.
        viewModelScope.launch {
            while (currentCoroutineContext().isActive) {
                delay(STREAM_GUARD_INTERVAL_MS)
                healLiveStream()
            }
        }
        // Turn the events on that connection into row-level changes for the screens that show those rows
        sseContentSync.start()
        // SessionExpired event -> automatic logout (logout is idempotent: SSE stops along with it)
        viewModelScope.launch {
            sseService.events.collect { event ->
                if (event.kind == SseEventKind.Session) logout()
            }
        }
    }

    /** "Visit Series" navigation: book -> owning series stableId. */
    suspend fun seriesStableIdForBook(bookStableId: Int): Int? =
        detailRepository.seriesStableIdForBook(bookStableId)

    /** Oneshot series navigation (mirrors iOS navDestination.oneshotDetail): enter the single-book detail with its only book. */
    suspend fun oneshotBookForSeries(seriesStableId: Int): Book? =
        detailRepository.seriesDtoId(seriesStableId)
            ?.let { detailRepository.seriesBooks(it) }
            ?.firstOrNull()
            ?.toUiBook()

    fun setSseEnabled(enabled: Boolean) {
        viewModelScope.launch { appSettings.setSseEnabled(enabled) }
    }

    /**
     * Switch to On My Device. The saved Komga configuration is deliberately kept: it is the way back,
     * and it means entering Local Mode never asks for a password again.
     */
    fun enterLocalMode() {
        viewModelScope.launch(Dispatchers.IO) { configStore.activateLocal() }
    }

    /** Logout: clear the active session key but keep saved instance rows (mirrors the iOS default logout; you can switch back afterwards). */
    fun logout() {
        // On My Device has no server session to end and must never be cleared through the Komga
        // logout path: doing so would turn a local library into "signed out" and hide user data.
        if (sessionManager.activeSession.value is ActiveSession.Local) return
        val clients = sessionManager.clients.value
        // The session token belongs to the session that is ending: drop it with the credential so the
        // next sign-in never rides on a token the server may still consider valid (iOS logout does the
        // same). Saved instances keep their own tokens keyed by host + account.
        val identity = clients?.config?.sessionIdentity.orEmpty()
        // Stop accepting token writes from the session that is ending before the config clears:
        // an in-flight response must not restore a token the user just signed out of.
        sessionTokens.setActive("")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                clients?.serverApi?.logout()?.execute()
            } catch (_: Exception) {
                // fire-and-forget: a failure does not block the local logout
            }
        }
        viewModelScope.launch {
            if (identity.isNotEmpty()) sessionTokens.clear(identity)
            protectedAccess.onExplicitLogout()
            configStore.clearActiveSession()
        }
        // The session ends here: drop the resume cursor too, so the next sign-in starts from a live stream instead of
        // replaying events addressed to the account that just left (iOS resets it on explicit logout the same way).
        sseService.stop(reason = "logout", preserveCursor = false)
    }

    // The long connection outlives this ViewModel on purpose. SseService is application-scoped, while this
    // ViewModel dies with the activity — a system reclaim while the app is backgrounded, or a recreated activity,
    // used to cancel the socket with nothing left to restart it, so the next foreground trip found a dead stream
    // until the whole activity was rebuilt. "Nothing is on screen" is already handled by onBackground() (ON_STOP),
    // which keeps the cursor; nothing here has to undo the connection.

    private companion object {
        const val TAG = "RootViewModel"

        /** How often the health guard re-checks the "eligible must mean connected" invariant. */
        const val STREAM_GUARD_INTERVAL_MS = 30_000L

        /**
         * How long Connecting/Retrying may run before the guard stops trusting the loop. Generous on purpose: a
         * dial has the configured read timeout, and the backoff tops out at 60 s, so anything beyond this really is
         * stuck rather than slow.
         */
        const val STUCK_STREAM_MS = 120_000L
    }
}
