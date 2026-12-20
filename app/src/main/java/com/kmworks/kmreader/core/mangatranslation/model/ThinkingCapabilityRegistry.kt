package com.kmworks.kmreader.core.mangatranslation.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Identity of one provider/model pair whose reasoning capabilities are being learned. */
data class ThinkingProviderKey(
    val baseUrl: String,
    val format: ApiFormat,
    val model: String,
)

/** Capabilities observed from real responses; no model-name assumptions are involved. */
data class ObservedThinkingCapability(
    val rejectedEfforts: Set<String> = emptySet(),
) {
    /** A rejected `none` proves that reasoning cannot be disabled on this provider/model. */
    val alwaysThinks: Boolean get() = "none" in rejectedEfforts
}

/**
 * Session-scoped registry of server-reported reasoning capabilities. Responses-compatible APIs do
 * not expose a standard capability-discovery endpoint, so an HTTP 400 rejecting an effort is the
 * only reliable cross-provider signal. The request client records it, retries without that value,
 * and the provider dialog observes this flow to update its switch and tier list immediately.
 */
object ThinkingCapabilityRegistry {
    private val _capabilities = MutableStateFlow<Map<ThinkingProviderKey, ObservedThinkingCapability>>(emptyMap())
    val capabilities: StateFlow<Map<ThinkingProviderKey, ObservedThinkingCapability>> = _capabilities.asStateFlow()

    fun capability(key: ThinkingProviderKey): ObservedThinkingCapability =
        _capabilities.value[key] ?: ObservedThinkingCapability()

    /** Returns true when this is new information and the caller should rebuild/retry the request. */
    fun recordRejectedEffort(key: ThinkingProviderKey, effort: String): Boolean {
        val normalized = effort.lowercase()
        var added = false
        _capabilities.update { current ->
            val old = current[key] ?: ObservedThinkingCapability()
            if (normalized in old.rejectedEfforts) {
                current
            } else {
                added = true
                current + (key to old.copy(rejectedEfforts = old.rejectedEfforts + normalized))
            }
        }
        return added
    }

    internal fun clear() = _capabilities.update { emptyMap() }
}
