package com.kmworks.kmreader.core.server

import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.awaitRawResponse
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Capability probing backbone (mirrors iOS ServerProfileService): with a session, probes /api/v1/server/info
 * once; 404/network errors are treated as stock Komga (empty feature set, no error surfaced); cleared when
 * the session disappears.
 */
@Singleton
class ServerProfileStore @Inject constructor(
    private val sessionManager: SessionManager,
    scope: CoroutineScope,
) {

    private val _profile = MutableStateFlow<ServerProfile?>(null)
    val profile: StateFlow<ServerProfile?> = _profile.asStateFlow()
    private var profileNamespace: String? = null

    init {
        scope.launch {
            sessionManager.clients.collectLatest { clients ->
                if (clients == null) {
                    profileNamespace = null
                    _profile.value = null
                } else {
                    // Never expose one account's capabilities under the next account while its
                    // probe is in flight. Endpoint changes keep the namespace and may keep the profile.
                    if (profileNamespace != clients.cacheNamespace) {
                        profileNamespace = clients.cacheNamespace
                        _profile.value = null
                    }
                    probe(clients)
                }
            }
        }
    }

    /** No profile (stock Komga or not yet probed) → everything false. */
    fun hasFeature(feature: ServerFeature): Boolean =
        _profile.value?.features?.contains(feature) == true

    /** Cutoff of the kmrs recent-reading window; null on stock Komga / when the window is off. */
    fun recentReadingCutoff(): java.time.Instant? = _profile.value?.recentReadingCutoff()

    /** Probe once again (mirrors iOS ServerProfileService.refresh(); called on capability changes such as komf 409). */
    suspend fun refresh() {
        sessionManager.clients.value?.let { probe(it) }
    }

    private suspend fun probe(clients: ApiClients) = withContext(Dispatchers.IO) {
        val probed = try {
            val response = clients.serverApi.getServerInfo().awaitRawResponse()
            if (response.isSuccessful) {
                val info = response.body()
                // kmrs settings (skipReadOnNext / recentReadingDays): on failure keep the previous values
                // (mirrors the degradation semantics of iOS ServerProfileService.fetchSettings).
                val previous = _profile.value
                val settings = try {
                    clients.serverApi.getServerSettings().awaitRawResponse().takeIf { it.isSuccessful }?.body()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                ServerProfile(
                    isKmrs = true,
                    features = info?.features.orEmpty()
                        .mapNotNull(ServerFeature::fromRaw)
                        .toSet(),
                    version = info?.version,
                    skipReadOnNext = settings?.skipReadOnNext ?: previous?.skipReadOnNext ?: false,
                    recentReadingDays = (settings?.recentReadingDays ?: previous?.recentReadingDays ?: 0)
                        .coerceAtLeast(0),
                )
            } else {
                stockProfile()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Network errors are likewise treated as stock; no error surfaces to the UI
            stockProfile()
        }
        // awaitRawResponse cancels the OkHttp call with collectLatest; the identity check is still
        // needed because an already-dispatched callback may race the next session's emission.
        if (sessionManager.isCurrent(clients)) {
            _profile.value = probed
        }
    }

    private fun stockProfile() = ServerProfile(
        isKmrs = false,
        features = emptySet(),
        version = null,
    )
}
