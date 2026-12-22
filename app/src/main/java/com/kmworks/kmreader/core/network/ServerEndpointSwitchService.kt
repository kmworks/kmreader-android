package com.kmworks.kmreader.core.network

import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.logging.AppLog
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** Outcome of a requested switch (iOS keeps the alert distinction: unreachable vs refused). */
enum class EndpointSwitchResult { Switched, Unreachable, Unauthorized, NotActiveInstance }

/**
 * Switches the active network route of a Komga instance in place (mirrors iOS
 * `ServerEndpointSwitchService`): the saved session keeps its identity, caches, pins and the open
 * reader; only the address the requests go to changes.
 *
 * Where iOS has to re-establish a host-scoped session token, Android only rewrites the active
 * configuration: credentials are valid on every address, and [SessionManager] rebuilds [ApiClients]
 * from the new base URL, which also re-dials SSE (the stream identity includes the host).
 */
@Singleton
class ServerEndpointSwitchService @Inject constructor(
    private val configStore: ServerConfigStore,
    private val probeService: ServerEndpointProbeService,
) {

    private val switchMutex = Mutex()
    private val failoverGuard = AtomicBoolean(false)

    @Volatile
    private var lastFailover: FailoverOutcome? = null

    private data class FailoverOutcome(
        val failedUrl: String,
        val succeeded: Boolean,
        val completedAt: Long,
    )

    /**
     * Switch [instance] to [endpoint]. [validate] probes the target first (manual switches do; a
     * failover already proved the address reachable).
     */
    suspend fun switchEndpoint(
        instance: ServerInstance,
        endpoint: ServerEndpoint,
        validate: Boolean = true,
    ): EndpointSwitchResult = switchMutex.withLock {
        val target = endpoint.normalizedUrl
        if (target.isEmpty()) return@withLock EndpointSwitchResult.Unreachable

        // On My Device has no route to switch, and a late probe must not act on the server config
        // that is merely saved for the way back.
        if (configStore.activeSession.first() !is ActiveSession.Komga) {
            return@withLock EndpointSwitchResult.NotActiveInstance
        }
        val current = configStore.config.first() ?: return@withLock EndpointSwitchResult.NotActiveInstance
        // Only the instance the session is actually signed in to may be switched; a stale row from
        // the list must not hijack another server's session.
        if (current.username != instance.username || !instance.containsUrl(current.normalizedBaseUrl)) {
            return@withLock EndpointSwitchResult.NotActiveInstance
        }
        if (current.normalizedBaseUrl == target) {
            val headers = CustomHttpHeader.normalized(endpoint.customHeaders)
            if (current.customHeaders == headers) return@withLock EndpointSwitchResult.Switched
            // A same-address selection can still repair an active snapshot after the saved row changed.
            val synced = configStore.saveIfCurrent(current, current.copy(customHeaders = headers))
            return@withLock if (synced) EndpointSwitchResult.Switched else EndpointSwitchResult.NotActiveInstance
        }

        if (validate) {
            when (val status = probeService.probe(current, endpoint, PROBE_TIMEOUT_SECONDS)) {
                is ServerEndpointProbeStatus.Reachable, ServerEndpointProbeStatus.Checking -> Unit
                ServerEndpointProbeStatus.Unauthorized -> return@withLock EndpointSwitchResult.Unauthorized
                ServerEndpointProbeStatus.Unreachable -> return@withLock EndpointSwitchResult.Unreachable
            }
        }

        // Same cache anchor, new address: nothing downstream may treat this as another server.
        // The probe above suspends, so commit only if another login/switch has not replaced the
        // session in the meantime; the switchMutex alone cannot exclude those other writers.
        val switched = configStore.saveIfCurrent(
            expected = current,
            config = current.copy(
                baseUrl = target,
                cacheKeyUrl = instance.normalizedCacheKeyUrl,
                customHeaders = CustomHttpHeader.normalized(endpoint.customHeaders),
            ),
        )
        if (!switched) return@withLock EndpointSwitchResult.NotActiveInstance
        // Keep the instance row's active address in step, so the list shows where it is connected.
        configStore.updateInstanceActiveEndpoint(instance.id, target)
        AppLog.i(TAG, "Switched ${instance.displayName} to $target")
        EndpointSwitchResult.Switched
    }

    /**
     * Probe every other address of [config]'s instance concurrently and switch to the first reachable
     * one in priority order (mirrors iOS `attemptFailover`).
     *
     * Concurrent callers collapse: only one failover runs at a time, and an immediate repeat for the
     * address that just failed replays the outcome instead of probing the whole list again.
     */
    suspend fun attemptFailover(config: ServerConfig, instance: ServerInstance): Boolean {
        val currentUrl = config.normalizedBaseUrl
        lastFailover?.let { last ->
            if (last.failedUrl == currentUrl && System.currentTimeMillis() - last.completedAt < FAILOVER_REPEAT_WINDOW_MS) {
                return last.succeeded
            }
        }
        if (!failoverGuard.compareAndSet(false, true)) return false
        try {
            val alternates = instance.allEndpoints
                .filter { it.normalizedUrl.isNotEmpty() && it.normalizedUrl != currentUrl }
            if (alternates.isEmpty()) return false

            val results = coroutineScope {
                alternates.map { endpoint ->
                    async { endpoint to probeService.probe(config, endpoint, PROBE_TIMEOUT_SECONDS) }
                }.awaitAll()
            }
            val winner = results.firstOrNull { (_, status) -> status.isReachable }?.first
            val switched = winner != null &&
                switchEndpoint(instance, winner, validate = false) == EndpointSwitchResult.Switched
            lastFailover = FailoverOutcome(currentUrl, switched, System.currentTimeMillis())
            if (switched) {
                AppLog.i(TAG, "Failed over to ${winner.normalizedUrl}")
            } else {
                AppLog.d(TAG, "Failover found no reachable alternate for ${instance.displayName}")
            }
            return switched
        } finally {
            failoverGuard.set(false)
        }
    }

    private companion object {
        const val TAG = "EndpointSwitch"
        const val PROBE_TIMEOUT_SECONDS = 4L

        /** A second caller arriving right after a failed attempt reuses the verdict for a moment. */
        const val FAILOVER_REPEAT_WINDOW_MS = 5_000L
    }
}

/**
 * Turns "the active address has been unreachable [ServerReachability.OFFLINE_THRESHOLD] times" into
 * "try the other addresses before showing the app as offline" (iOS does the same inside
 * `APIClient.handleNetworkError`).
 *
 * Failure-driven on purpose: there is no launch probe. The first screen's requests surface the
 * problem within seconds, and a launch probe would add a round trip (or several, one per address)
 * to every cold start for the rare case of a changed network.
 */
@Singleton
class ServerFailoverCoordinator @Inject constructor(
    private val configStore: ServerConfigStore,
    private val reachability: ServerReachability,
    private val switchService: ServerEndpointSwitchService,
    private val scope: CoroutineScope,
) {

    private val started = AtomicBoolean(false)

    /** Begin reacting to the offline verdict; idempotent, called once by the root view model. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            reachability.offline.collect { offline ->
                if (offline) attemptFailover()
            }
        }
    }

    /** @return true when the session moved to a reachable address (the offline flag clears itself). */
    suspend fun attemptFailover(): Boolean {
        // The saved Komga config is not an active route while On My Device owns the session.
        if (configStore.activeSession.first() !is ActiveSession.Komga) return false
        val config = configStore.config.first() ?: return false
        val instance = configStore.instances.first().firstOrNull {
            it.username == config.username && it.containsUrl(config.normalizedBaseUrl)
        } ?: return false
        if (instance.allEndpoints.size < 2) return false
        val switched = switchService.attemptFailover(config, instance)
        if (switched) reachability.recordSuccess()
        return switched
    }
}
