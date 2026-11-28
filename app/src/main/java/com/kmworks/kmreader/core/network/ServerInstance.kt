package com.kmworks.kmreader.core.network

import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * A saved server instance (mirrors iOS KomgaInstance).
 * The instance list persists under the ServerConfigStore `instances_json` key; the "currently active
 * instance" still uses the original single-value keys (base_url/username/…). Switching = writing the
 * selected instance back to the active keys; SessionManager's clients flow rebuilds automatically and
 * the consumer chain needs no changes.
 */
@Serializable
data class ServerInstance(
    val id: String = UUID.randomUUID().toString(),
    /** Display name; falls back to the host when empty (mirrors iOS defaultName). */
    val name: String = "",
    /** Active address — the one the session is currently using. */
    val baseUrl: String,
    /** Every saved address of this server, in failover priority order (active one included). */
    val endpoints: List<ServerEndpoint> = emptyList(),
    /**
     * Address anchoring this instance's caches (mirrors the iOS instanceId role for local state).
     * Blank on rows written before endpoints existed: those fall back to [baseUrl], which is the
     * key every cache already uses, so an upgrade needs no migration.
     */
    val cacheKeyUrl: String = "",
    val username: String = "",
    val password: String = "",
    val apiKey: String = "",
    val isAdmin: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = System.currentTimeMillis(),
) {
    val normalizedBaseUrl: String get() = baseUrl.trimEnd('/')

    val useApiKey: Boolean get() = apiKey.isNotBlank()

    /** Address that anchors the caches (see [cacheKeyUrl]). */
    val normalizedCacheKeyUrl: String get() = cacheKeyUrl.trimEnd('/').ifBlank { normalizedBaseUrl }

    /** Saved addresses, guaranteed to contain the active one. */
    val allEndpoints: List<ServerEndpoint>
        get() = ServerEndpoint.normalized(endpoints + ServerEndpoint(url = normalizedBaseUrl))

    /** Whether [url] is one of this instance's addresses (the dedupe key of the instance list). */
    fun containsUrl(url: String): Boolean {
        val normalized = ServerEndpoint.normalizeServerUrl(url)
        return normalized.isNotEmpty() && allEndpoints.any { it.normalizedUrl == normalized }
    }

    /** Fill in the endpoint list and cache anchor for rows/grandfathered data that predate them. */
    fun normalized(): ServerInstance = copy(
        baseUrl = normalizedBaseUrl,
        endpoints = allEndpoints,
        cacheKeyUrl = normalizedCacheKeyUrl,
    )

    /** List display name (mirrors iOS ServerDisplayItem: empty name falls back to host). */
    val displayName: String
        get() = name.ifBlank {
            runCatching { java.net.URI(normalizedBaseUrl).host }.getOrNull() ?: normalizedBaseUrl
        }

    /** Host + account identity of this instance's Komga session token (see [ServerConfig.sessionIdentity]). */
    val sessionIdentity: String get() = "$normalizedBaseUrl#$username"

    /** Convert to the active session configuration (written back to the ServerConfig single-value keys). */
    fun toConfig(): ServerConfig = ServerConfig(
        baseUrl = normalizedBaseUrl,
        username = username,
        password = password,
        apiKey = apiKey,
        isAdmin = isAdmin,
        cacheKeyUrl = normalizedCacheKeyUrl,
    )

    companion object {
        /** Build an instance from the active configuration after a successful login (upsert dedup key = any endpoint + username). */
        fun fromConfig(
            config: ServerConfig,
            existingId: String? = null,
            createdAt: Long? = null,
            name: String = "",
            endpoints: List<ServerEndpoint> = emptyList(),
            cacheKeyUrl: String = "",
        ): ServerInstance {
            // The address used to sign in is always part of the list; duplicates collapse in normalized().
            val addresses = ServerEndpoint.normalized(endpoints + ServerEndpoint(url = config.normalizedBaseUrl))
            return ServerInstance(
                id = existingId ?: UUID.randomUUID().toString(),
                name = name,
                baseUrl = config.normalizedBaseUrl,
                endpoints = addresses,
                cacheKeyUrl = cacheKeyUrl.trimEnd('/').ifBlank { config.normalizedBaseUrl },
                username = config.username,
                password = config.password,
                apiKey = config.apiKey,
                isAdmin = config.isAdmin,
                createdAt = createdAt ?: System.currentTimeMillis(),
                lastUsedAt = System.currentTimeMillis(),
            )
        }
    }
}
