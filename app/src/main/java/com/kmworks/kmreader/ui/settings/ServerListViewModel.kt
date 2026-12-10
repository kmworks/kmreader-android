package com.kmworks.kmreader.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.data.CoverUrlRegistry
import com.kmworks.kmreader.core.network.EndpointSwitchResult
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerEndpointHealthStore
import com.kmworks.kmreader.core.network.ServerEndpointSwitchService
import com.kmworks.kmreader.core.network.ServerInstance
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Server list screen state (mirrors iOS ServerListView: sorted by lastUsedAt descending, current instance checked). */
@HiltViewModel
class ServerListViewModel @Inject constructor(
    private val configStore: ServerConfigStore,
    private val switchService: ServerEndpointSwitchService,
    private val healthStore: ServerEndpointHealthStore,
) : ViewModel() {

    val instances: StateFlow<List<ServerInstance>> = configStore.instances
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeConfig: StateFlow<ServerConfig?> = configStore.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Which instance owns the app, including On My Device (a saved config alone no longer means "signed in"). */
    val activeSession: StateFlow<ActiveSession> = configStore.activeSession
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveSession.SignedOut)

    private val _switchingInstanceId = MutableStateFlow<String?>(null)

    /** Instance currently being activated; the card shows a progress indicator (iOS isSwitching). */
    val switchingInstanceId: StateFlow<String?> = _switchingInstanceId.asStateFlow()

    private val _switchingEndpointId = MutableStateFlow<String?>(null)

    /** Endpoint currently being switched to inside the active card. */
    val switchingEndpointId: StateFlow<String?> = _switchingEndpointId.asStateFlow()

    /** Live probe results shared by every card's address rows. */
    val endpointStatuses = healthStore.statuses

    /** One-shot feedback after an address switch (resolved to text in the UI layer). */
    enum class EndpointSwitchNotice { Switched, Unreachable, Unauthorized }

    data class SwitchNotice(val kind: EndpointSwitchNotice, val endpointName: String)

    private val _switchNotice = MutableStateFlow<SwitchNotice?>(null)
    val switchNotice: StateFlow<SwitchNotice?> = _switchNotice.asStateFlow()

    fun consumeSwitchNotice() {
        _switchNotice.value = null
    }

    /**
     * Switches the active instance (mirrors iOS switchTo): writes the instance credentials back
     * to the active config, SessionManager's clients flow rebuilds automatically (SSE reconnects
     * with it), and lastUsedAt is refreshed.
     */
    fun switchTo(instance: ServerInstance) {
        if (_switchingInstanceId.value != null) return
        _switchingInstanceId.value = instance.id
        viewModelScope.launch {
            try {
                // Stale instance ids must not leak onto another server
                CoverUrlRegistry.clear()
                // Cached rows are keyed per server instance and deliberately kept: switching back to a
                // previously used server lets CatalogCache seed the first screen immediately (mirrors
                // iOS, which keeps a per-instance cache namespace instead of dropping it on switch).
                configStore.save(instance.toConfig())
                configStore.touchInstance(instance.toConfig())
            } finally {
                _switchingInstanceId.value = null
            }
        }
    }

    /** Probe every saved address of the listed instances (badges; throttled inside the store). */
    fun probeEndpoints(instances: List<ServerInstance>) {
        healthStore.probeInstances(instances)
    }

    fun probeInstance(instance: ServerInstance, force: Boolean = true) {
        healthStore.probeInstances(listOf(instance), force)
    }

    /**
     * Move the active instance to another of its addresses without logging out (iOS switchEndpoint):
     * the address is probed first, and a refused credential keeps the current address.
     */
    suspend fun switchEndpoint(instance: ServerInstance, endpoint: ServerEndpoint): EndpointSwitchResult {
        if (_switchingEndpointId.value != null) return EndpointSwitchResult.NotActiveInstance
        _switchingEndpointId.value = endpoint.id
        return try {
            val result = switchService.switchEndpoint(instance, endpoint)
            when (result) {
                EndpointSwitchResult.Switched ->
                    _switchNotice.value = SwitchNotice(EndpointSwitchNotice.Switched, endpoint.displayName)
                EndpointSwitchResult.Unreachable ->
                    _switchNotice.value = SwitchNotice(EndpointSwitchNotice.Unreachable, endpoint.displayName)
                EndpointSwitchResult.Unauthorized ->
                    _switchNotice.value = SwitchNotice(EndpointSwitchNotice.Unauthorized, endpoint.displayName)
                EndpointSwitchResult.NotActiveInstance -> Unit
            }
            result
        } finally {
            _switchingEndpointId.value = null
        }
    }

    /** Deletes an instance row (including its credentials). Logging out the active instance is performed first by the caller (RootViewModel.logout). */
    fun delete(instance: ServerInstance) {
        viewModelScope.launch { configStore.deleteInstance(instance.id) }
    }
}
