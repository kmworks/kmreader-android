package com.kmworks.kmreader.core.network

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * App-wide cache of endpoint probe results (mirrors iOS `ServerEndpointHealthStore`).
 *
 * Statuses are keyed by endpoint id and shared by every screen that draws a latency badge, so the
 * Settings card, the server list and the edit screen never probe the same address three times.
 * Probes are throttled per endpoint and de-duplicated while one is in flight.
 */
@Singleton
class ServerEndpointHealthStore @Inject constructor(
    private val probeService: ServerEndpointProbeService,
    private val scope: CoroutineScope,
) {

    private val lock = Any()
    private val jobs = HashMap<String, Job>()
    private val lastProbedAt = HashMap<String, Long>()

    private val _statuses = MutableStateFlow<Map<String, ServerEndpointProbeStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, ServerEndpointProbeStatus>> = _statuses.asStateFlow()

    /** Latest known status of [endpointId], or null when it was never probed. */
    fun statusFor(endpointId: String?): ServerEndpointProbeStatus? =
        endpointId?.let { _statuses.value[it] }

    /** Probe every address of the saved instances (server list / settings card). */
    fun probeInstances(instances: List<ServerInstance>, force: Boolean = false) {
        instances.forEach { instance ->
            val config = instance.toConfig()
            instance.allEndpoints.forEach { probeEndpoint(config, it, force) }
        }
    }

    /** Probe the addresses currently being edited, with the credentials of [config]. */
    fun probeEndpoints(config: ServerConfig, endpoints: List<ServerEndpoint>, force: Boolean = false) {
        endpoints.forEach { probeEndpoint(config, it, force) }
    }

    fun probeEndpoint(config: ServerConfig, endpoint: ServerEndpoint, force: Boolean = false) {
        val url = endpoint.normalizedUrl
        if (url.isEmpty()) return
        synchronized(lock) {
            // Already in flight; the caller will get the result through [statuses].
            if (jobs[endpoint.id] != null) return
            if (!force) {
                val last = lastProbedAt[endpoint.id]
                if (last != null && System.currentTimeMillis() - last < MIN_REFRESH_INTERVAL_MS) return
            }
            lastProbedAt[endpoint.id] = System.currentTimeMillis()
            _statuses.update { it + (endpoint.id to ServerEndpointProbeStatus.Checking) }
            val target = endpoint.copy(url = url)
            jobs[endpoint.id] = scope.launch {
                val result = probeService.probe(config, target)
                synchronized(lock) { jobs.remove(endpoint.id) }
                _statuses.update { it + (endpoint.id to result) }
            }
        }
    }

    /**
     * Forget everything known about one address (its URL was edited, or it was removed).
     * The in-flight probe is cancelled so a stale result cannot overwrite the cleared state.
     */
    fun clear(endpointId: String) {
        synchronized(lock) {
            jobs.remove(endpointId)?.cancel()
            lastProbedAt.remove(endpointId)
        }
        _statuses.update { it - endpointId }
    }

    fun clearAll() {
        synchronized(lock) {
            jobs.values.forEach { it.cancel() }
            jobs.clear()
            lastProbedAt.clear()
        }
        _statuses.value = emptyMap()
    }

    private companion object {
        /** Re-probing is cheap but not free; badges do not need second-level freshness. */
        const val MIN_REFRESH_INTERVAL_MS = 10_000L
    }
}
