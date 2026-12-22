package com.kmworks.kmreader.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.auth.DeviceAuthenticator
import com.kmworks.kmreader.core.data.CoverUrlRegistry
import com.kmworks.kmreader.core.network.EndpointSwitchResult
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerEndpointHealthStore
import com.kmworks.kmreader.core.network.ServerEndpointSwitchService
import com.kmworks.kmreader.core.network.ServerInstance
import com.kmworks.kmreader.core.settings.AppSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Server list screen state (mirrors iOS ServerListView: sorted by lastUsedAt descending, current instance checked). */
@HiltViewModel
class ServerListViewModel @Inject constructor(
    private val configStore: ServerConfigStore,
    private val switchService: ServerEndpointSwitchService,
    private val healthStore: ServerEndpointHealthStore,
    private val appSettings: AppSettingsStore,
    private val deviceAuth: DeviceAuthenticator,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    val instances: StateFlow<List<ServerInstance>> = configStore.instances
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether the list currently reveals protected servers (iOS showProtectedServers). */
    val showProtectedServers: StateFlow<Boolean> = appSettings.showProtectedServers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * Protected instances stay out of the normal list (iOS visibleInstances): they appear only
     * after the user authenticates through the visibility toggle.
     */
    val visibleInstances: StateFlow<List<ServerInstance>> = combine(instances, showProtectedServers) {
            list, show -> if (show) list else list.filterNot { it.protected }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether any saved instance is protected (drives the visibility toggle and the lock section). */
    val hasProtectedServers: StateFlow<Boolean> = instances
        .map { list -> list.any { it.protected } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // --- Protected-server lock settings (iOS ProtectedServerLockSection) ------------------------

    val lockProtectedServersInBackground: StateFlow<Boolean> = appSettings.lockProtectedServersInBackground
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val leaveProtectedServerAutomatically: StateFlow<Boolean> = appSettings.leaveProtectedServerAutomatically
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val protectedServerLeaveInstanceId: StateFlow<String> = appSettings.protectedServerLeaveInstanceId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun setLockProtectedServersInBackground(lock: Boolean) {
        viewModelScope.launch { appSettings.setLockProtectedServersInBackground(lock) }
    }

    fun setLeaveProtectedServerAutomatically(leave: Boolean) {
        viewModelScope.launch { appSettings.setLeaveProtectedServerAutomatically(leave) }
    }

    fun setProtectedServerLeaveInstanceId(id: String) {
        viewModelScope.launch { appSettings.setProtectedServerLeaveInstanceId(id) }
    }

    /**
     * Reveal/hide protected servers. Revealing requires device authentication (iOS
     * showProtectedServersBinding); hiding is always free. The gate resets the flag on backgrounding.
     */
    fun setShowProtectedServers(show: Boolean) {
        viewModelScope.launch {
            if (!show) {
                appSettings.setShowProtectedServers(false)
                return@launch
            }
            val authenticated = deviceAuth.authenticate(
                appContext.getString(R.string.protected_auth_show_reason),
            )
            appSettings.setShowProtectedServers(authenticated)
        }
    }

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
                // Switching to a protected server authenticates first (iOS canSwitch(to:)): a fresh
                // authentication then lets the gate unlock the new instance without a second prompt.
                if (instance.protected && !deviceAuth.hasProtectedAccess) {
                    val authenticated = deviceAuth.authenticate(
                        appContext.getString(R.string.protected_auth_unlock_reason),
                    )
                    if (!authenticated) return@launch
                }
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
