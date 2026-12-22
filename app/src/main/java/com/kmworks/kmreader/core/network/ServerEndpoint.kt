package com.kmworks.kmreader.core.network

import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * One address of a saved server (mirrors iOS `ServerEndpoint`).
 *
 * A Komga instance is often reachable through several routes — the public URL, a LAN address, a
 * Tailscale host — and which one works depends on where the user is. The list on [ServerInstance]
 * is ordered by priority: the first reachable one wins, and the active one is the instance's
 * `baseUrl`. Each address carries an optional label for display.
 */
@Serializable
data class ServerEndpoint(
    val id: String = UUID.randomUUID().toString(),
    /** Optional user-facing label ("Home", "Tailscale"); blank falls back to the host. */
    val name: String = "",
    val url: String,
    /** Secret HTTP headers sent only to this address (mirrors iOS `customHeaders`). */
    val customHeaders: List<CustomHttpHeader> = emptyList(),
) {
    val normalizedUrl: String get() = normalizeServerUrl(url)

    /** Display name: the custom label, else the scheme-less URL. */
    val displayName: String
        get() = name.trim().ifBlank { displayUrl }

    /** Scheme-less URL for display (`https://host:25600/komga` → `host:25600/komga`). */
    val displayUrl: String
        get() = displayUrlOf(normalizedUrl)

    companion object {
        /** Trim whitespace and the trailing slash so the same address is one endpoint. */
        fun normalizeServerUrl(url: String): String = url.trim().trimEnd('/')

        fun displayUrlOf(url: String): String {
            val normalized = normalizeServerUrl(url)
            val separator = normalized.indexOf("://")
            return if (separator >= 0) normalized.substring(separator + 3) else normalized
        }

        /**
         * Drop blank and duplicate addresses, keep priority order, and trim labels. The first
         * occurrence keeps its id and label, which is what the edit screen shows while the user is
         * still typing a URL that temporarily collides with another row.
         */
        fun normalized(endpoints: List<ServerEndpoint>): List<ServerEndpoint> {
            val seen = HashSet<String>()
            val result = ArrayList<ServerEndpoint>(endpoints.size)
            for (endpoint in endpoints) {
                val url = endpoint.normalizedUrl
                if (url.isEmpty() || !seen.add(url)) continue
                result.add(
                    endpoint.copy(
                        name = endpoint.name.trim(),
                        url = url,
                        customHeaders = CustomHttpHeader.normalized(endpoint.customHeaders),
                    ),
                )
            }
            return result
        }
    }
}
