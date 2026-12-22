package com.kmworks.kmreader.core.network

import com.kmworks.kmreader.core.api.model.UserDto
import com.kmworks.kmreader.core.logging.AppLog
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/** Live health of one server address (iOS `ServerEndpointProbeStatus`). */
sealed interface ServerEndpointProbeStatus {
    data object Checking : ServerEndpointProbeStatus

    /** Answer arrived from a real Komga user endpoint; [milliseconds] is the measured round trip. */
    data class Reachable(val milliseconds: Int) : ServerEndpointProbeStatus

    /** The host answered but refused this credential (wrong account, revoked key, expired token). */
    data object Unauthorized : ServerEndpointProbeStatus

    /** Nothing usable answered: connection error, timeout, a non-Komga 200 (SSO page, proxy fallback). */
    data object Unreachable : ServerEndpointProbeStatus
}

/** The host is up and ours. */
val ServerEndpointProbeStatus.isReachable: Boolean
    get() = this is ServerEndpointProbeStatus.Reachable

/**
 * Stateless health + latency probe for a single address (mirrors iOS `ServerEndpointProbeService`).
 *
 * Deliberately not built on [ApiClients]: the probe must not feed [ServerReachability] (a backup address
 * being down says nothing about the active one), must not inherit the active client's authenticator, and
 * must time out in seconds rather than in the configured request timeout.
 */
@Singleton
class ServerEndpointProbeService @Inject constructor(
    private val sessionTokens: SessionTokenStore,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    /**
     * Probe one address with the credentials of [config].
     *
     * A 2xx only counts when the body actually decodes to a Komga user with an id: a reverse proxy,
     * an SSO login page or an unrelated service on the same host answers 200 without one, and treating
     * that as "reachable" would fail app traffic over to a host that never served Komga.
     */
    suspend fun probe(
        config: ServerConfig,
        endpoint: ServerEndpoint,
        timeoutSeconds: Long = DEFAULT_PROBE_TIMEOUT_SECONDS,
    ): ServerEndpointProbeStatus = withContext(Dispatchers.IO) {
        val baseUrl = endpoint.normalizedUrl
        if (baseUrl.isEmpty()) return@withContext ServerEndpointProbeStatus.Unreachable

        // Session tokens are host scoped: only the token issued for this address may be used,
        // and the account is part of the identity.
        val token = sessionTokens.token("$baseUrl#${config.username}")
        val headers = komgaAuthHeaders(config.copy(baseUrl = baseUrl), token)
        val request = Request.Builder()
            .url("$baseUrl/api/v2/users/me")
            .header("User-Agent", ApiClients.USER_AGENT)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .get()
            .build()

        val startedAt = System.nanoTime()
        try {
            clientFor(timeoutSeconds, endpoint).newCall(request).execute().use { response ->
                val milliseconds = ((System.nanoTime() - startedAt) / 1_000_000L).toInt().coerceAtLeast(1)
                if (!response.isSuccessful) {
                    return@use if (response.code == 401 || response.code == 403) {
                        ServerEndpointProbeStatus.Unauthorized
                    } else {
                        ServerEndpointProbeStatus.Unreachable
                    }
                }
                val body = response.body?.string().orEmpty()
                val user = runCatching { json.decodeFromString<UserDto>(body) }.getOrNull()
                if (user?.id.orEmpty().isBlank()) {
                    AppLog.w(TAG, "Probe got a non-Komga 200 from $baseUrl")
                    ServerEndpointProbeStatus.Unreachable
                } else {
                    ServerEndpointProbeStatus.Reachable(milliseconds)
                }
            }
        } catch (e: IOException) {
            AppLog.d(TAG, "Probe failed for $baseUrl: ${e.message}")
            ServerEndpointProbeStatus.Unreachable
        }
    }

    private fun clientFor(timeoutSeconds: Long, endpoint: ServerEndpoint): OkHttpClient =
        client.newBuilder()
            .apply {
                if (timeoutSeconds != DEFAULT_PROBE_TIMEOUT_SECONDS) {
                    connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
                    readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                }
            }
            // Each probe uses its own address's headers, including on redirect follow-ups.
            .addNetworkInterceptor(CustomHeadersInterceptor(endpoint.normalizedUrl, endpoint.customHeaders))
            .build()

    private companion object {
        const val TAG = "EndpointProbe"
        const val DEFAULT_PROBE_TIMEOUT_SECONDS = 4L

        /**
         * No interceptors, no authenticator, no connection recycling across hosts: a probe is a
         * one-shot question and must not disturb the active session's client.
         */
        val client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(DEFAULT_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(DEFAULT_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(DEFAULT_PROBE_TIMEOUT_SECONDS + 2, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
