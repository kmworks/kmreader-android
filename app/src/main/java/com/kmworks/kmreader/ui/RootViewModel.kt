package com.kmworks.kmreader.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.download.DownloadedIndex
import com.kmworks.kmreader.core.local.linked.LocalLinkedLibraryManager
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.local.session.InstanceCapabilities
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.SessionTokenStore
import com.kmworks.kmreader.core.network.ServerFailoverCoordinator
import com.kmworks.kmreader.core.reader.EpubBookmarkRepository
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.core.sse.SseConnectionState
import com.kmworks.kmreader.core.sse.SseContentSync
import com.kmworks.kmreader.core.sse.SseEventKind
import com.kmworks.kmreader.core.sse.SseService
import com.kmworks.kmreader.core.sse.TaskQueueStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
) : ViewModel() {

    val config: StateFlow<ServerConfig?> = configStore.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Explicit active instance; Local Mode is signed in without a [ServerConfig]. */
    val activeSession: StateFlow<ActiveSession> = configStore.activeSession
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveSession.SignedOut)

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

    /** True while a tap on the offline indicator has a probe request in flight. */
    val probingServer: StateFlow<Boolean> get() = _probingServer
    private val _probingServer = MutableStateFlow(false)

    /** Part of the SSE gate: a client rebuild while backgrounded must not reopen the socket. */
    private val foreground = MutableStateFlow(false)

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
        if (!serverReachability.offline.value && foreground.value && sseEnabled.value) {
            sessionManager.clients.value?.let { sseService.restart(it) }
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
        // The collector below opens a fresh stream after the ON_STOP disconnect. When the server was
        // unreachable, probe independently of that stream so disabling SSE does not disable recovery.
        foreground.value = true
        viewModelScope.launch(Dispatchers.IO) {
            if (configStore.activeSession.first() is ActiveSession.Local) {
                localLibraries.scanOnForeground()
            }
        }
        if (!serverReachability.offline.value) return
        viewModelScope.launch(Dispatchers.IO) { recoverConnection() }
    }

    /**
     * The app left the foreground: drop the socket instead of letting it rot while nothing is on screen (mirrors the
     * iOS disconnect in `scenePhase == .background`). The cursor is kept, so the return trip resumes the stream.
     */
    fun onBackground() {
        foreground.value = false
        sseService.stop()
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
        viewModelScope.launch {
            combine(sessionManager.clients, appSettings.sseEnabled, foreground) { clients, enabled, isForeground ->
                Triple(clients, enabled, isForeground)
            }
                .distinctUntilChanged()
                .collect { (clients, enabled, isForeground) ->
                    if (clients != null && enabled && isForeground) {
                        sseService.start(clients)
                    } else {
                        sseService.stop()
                    }
                    // Bookmarks queued while offline outlive the reader that made them, so they are
                    // drained whenever a session becomes active — even with the live stream off.
                    if (clients != null && isForeground) replayPendingBookmarks()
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
            configStore.clearActiveSession()
        }
        // The session ends here: drop the resume cursor too, so the next sign-in starts from a live stream instead of
        // replaying events addressed to the account that just left (iOS resets it on explicit logout the same way).
        sseService.stop(preserveCursor = false)
    }

    // The long connection outlives this ViewModel on purpose. SseService is application-scoped, while this
    // ViewModel dies with the activity — a system reclaim while the app is backgrounded, or a recreated activity,
    // used to cancel the socket with nothing left to restart it, so the next foreground trip found a dead stream
    // until the whole activity was rebuilt. "Nothing is on screen" is already handled by onBackground() (ON_STOP),
    // which keeps the cursor; nothing here has to undo the connection.
}
