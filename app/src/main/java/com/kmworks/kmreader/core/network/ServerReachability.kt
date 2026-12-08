package com.kmworks.kmreader.core.network

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * App-wide server reachability, reported by the shared OkHttp client of the active instance
 * ([ApiClients] calls [recordSuccess]/[recordFailure] from its auth interceptor, so every API and
 * SSE request contributes — including failures that happen while the app is already running).
 *
 * Mirrors the iOS `OfflineFailureTracker` (APIClient.swift): a single failure can be a fluke, so
 * the offline flag only flips after [OFFLINE_THRESHOLD] consecutive network failures; any HTTP
 * response — even an error status — proves the server answered and immediately restores online.
 * The flag drives the global offline indicator and is otherwise advisory: view models still
 * attempt their loads and fall back to the disk cache when they fail.
 */
@Singleton
class ServerReachability @Inject constructor() {

    private val _offline = MutableStateFlow(false)

    /** True while the configured server is considered unreachable. */
    val offline: StateFlow<Boolean> = _offline

    private val lock = Any()
    private var activeSession = 0L
    private var consecutiveFailures = 0

    /** An HTTP response arrived (any status code): the current server is reachable. */
    fun recordSuccess() {
        synchronized(lock) {
            consecutiveFailures = 0
            _offline.value = false
        }
    }

    /** A response from [session] arrived; ignore it if that client has already been replaced. */
    fun recordSuccess(session: Long) {
        synchronized(lock) {
            if (session != activeSession) return
            consecutiveFailures = 0
            _offline.value = false
        }
    }

    /** A request from [session] died at the network layer (no response at all). */
    fun recordFailure(session: Long) {
        synchronized(lock) {
            // Checking the URL inside ApiClients is not enough: its baseUrl never changes, even
            // after SessionManager has activated another account or server. The generation keeps
            // a late response from that retired client out of the new server's failure counter.
            if (session != activeSession) return
            consecutiveFailures += 1
            if (consecutiveFailures >= OFFLINE_THRESHOLD) {
                _offline.value = true
            }
        }
    }

    /** Activate a newly built client and return the generation its requests must report with. */
    fun activate(): Long = synchronized(lock) {
        activeSession += 1
        consecutiveFailures = 0
        _offline.value = false
        activeSession
    }

    companion object {
        /** Consecutive network failures before the app calls the server unreachable (iOS uses 3). */
        private const val OFFLINE_THRESHOLD = 3
    }
}
