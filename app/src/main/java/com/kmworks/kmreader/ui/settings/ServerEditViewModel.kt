package com.kmworks.kmreader.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.UserDto
import com.kmworks.kmreader.core.auth.DeviceAuthenticator
import com.kmworks.kmreader.core.auth.ProtectedAccessController
import com.kmworks.kmreader.core.data.CoverUrlRegistry
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.CustomHttpHeader
import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerEndpointHealthStore
import com.kmworks.kmreader.core.network.ServerInstance
import com.kmworks.kmreader.core.network.SessionTokenStore
import com.kmworks.kmreader.core.network.awaitRawResponse
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

/**
 * Server edit view model (mirrors iOS ServerEditView): display name, an ordered list of addresses
 * (which one is active) and credentials (username/password or API Key).
 *
 * Adding, relabelling, reordering or removing a *backup* address saves directly — an unreachable
 * backup must still be storable, that is the whole point of adding it before travelling. Only a new
 * active address or changed credentials have to pass connection validation first, because those
 * alter the session that is currently in use. When saving the active instance, the active config is
 * written back as well, and the cache anchor is preserved so switching address does not look like
 * another server.
 */
@HiltViewModel
class ServerEditViewModel @Inject constructor(
    private val configStore: ServerConfigStore,
    private val sessionTokens: SessionTokenStore,
    private val healthStore: ServerEndpointHealthStore,
    private val deviceAuth: DeviceAuthenticator,
    private val protectedAccess: ProtectedAccessController,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    data class UiState(
        val loaded: Boolean = false,
        val original: ServerInstance? = null,
        val name: String = "",
        /** Addresses in priority order, including the active one and any blank row being typed. */
        val endpoints: List<ServerEndpoint> = emptyList(),
        val activeEndpointId: String = "",
        val username: String = "",
        val password: String = "",
        val apiKey: String = "",
        val verifying: Boolean = false,
        /** Protected server flag (iOS ServerEditView.protected); changing it authenticates on save. */
        val protected: Boolean = false,
        /** Whether device authentication exists on this device (gates enabling protection). */
        val canAuthenticate: Boolean = false,
        /** Snapshot of the last successfully validated config; any field change since requires re-validation. */
        val verifiedConfig: ServerConfig? = null,
        val verifiedUser: UserDto? = null,
        val saving: Boolean = false,
        val error: String? = null,
        val saved: Boolean = false,
    ) {
        val activeEndpoint: ServerEndpoint?
            get() = endpoints.firstOrNull { it.id == activeEndpointId } ?: endpoints.firstOrNull()

        val activeUrl: String get() = activeEndpoint?.url?.trim().orEmpty()

        val currentConfig: ServerConfig
            get() = ServerConfig(
                baseUrl = activeUrl,
                username = username.trim(),
                password = password,
                apiKey = apiKey.trim(),
                cacheKeyUrl = original?.normalizedCacheKeyUrl.orEmpty(),
                customHeaders = CustomHttpHeader.normalized(activeEndpoint?.customHeaders.orEmpty()),
            )

        /** Addresses entered twice (trailing slash ignored); iOS blocks saving until they are unique. */
        val duplicateUrls: Set<String>
            get() = endpoints
                .map { it.normalizedUrl }
                .filter { it.isNotEmpty() }
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys

        val hasDuplicateEndpoints: Boolean get() = duplicateUrls.isNotEmpty()

        /**
         * Whether the *active* address or the credentials differ from the saved instance. Backup-only
         * edits do not: they can be saved without a successful validation.
         */
        val requiresVerification: Boolean
            get() = original?.let {
                ServerEndpoint.normalizeServerUrl(activeUrl) != it.normalizedBaseUrl ||
                    CustomHttpHeader.normalized(activeEndpoint?.customHeaders.orEmpty()) !=
                    CustomHttpHeader.normalized(it.customHeadersFor(it.normalizedBaseUrl)) ||
                    username.trim() != it.username ||
                    password != it.password ||
                    apiKey.trim() != it.apiKey
            } ?: false

        val canVerify: Boolean
            get() = !verifying && !saving && currentConfig.isConfigured

        val canSave: Boolean
            get() = loaded && !verifying && !saving && currentConfig.isConfigured &&
                endpoints.any { it.normalizedUrl.isNotEmpty() } && !hasDuplicateEndpoints &&
                (!requiresVerification || verifiedConfig == currentConfig)
    }

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    /** Live probe results for the badges next to each address. */
    val endpointStatuses = healthStore.statuses

    /** Binds the instance being edited (only bound once per instance). */
    fun start(instance: ServerInstance) {
        if (_state.value.original?.id == instance.id) return
        val endpoints = instance.allEndpoints
        val active = endpoints.firstOrNull { it.normalizedUrl == instance.normalizedBaseUrl }
            ?: endpoints.firstOrNull()
            ?: ServerEndpoint(url = instance.normalizedBaseUrl)
        _state.value = UiState(
            loaded = true,
            original = instance,
            name = instance.name,
            endpoints = endpoints,
            activeEndpointId = active.id,
            username = instance.username,
            password = instance.password,
            apiKey = instance.apiKey,
            protected = instance.protected,
            canAuthenticate = deviceAuth.canAuthenticate(),
        )
        healthStore.probeEndpoints(instance.toConfig(), endpoints)
    }

    fun updateName(value: String) = _state.update { it.copy(name = value, error = null) }

    fun updateEndpointName(id: String, value: String) = _state.update { state ->
        state.copy(
            endpoints = state.endpoints.map { if (it.id == id) it.copy(name = value) else it },
            error = null,
        )
    }

    fun updateEndpointUrl(id: String, value: String) = _state.update { state ->
        val changed = state.endpoints.any { it.id == id && it.normalizedUrl != ServerEndpoint.normalizeServerUrl(value) }
        if (changed) {
            // The old verdict was about the old address; asking again is the only honest badge.
            healthStore.clear(id)
        }
        state.copy(
            endpoints = state.endpoints.map { if (it.id == id) it.copy(url = value) else it },
            // An edited active address invalidates the validation snapshot, like the old single-URL field did.
            verifiedConfig = if (changed && state.activeEndpointId == id) null else state.verifiedConfig,
            error = null,
        )
    }

    fun updateEndpointHeaders(id: String, value: List<CustomHttpHeader>) = _state.update { state ->
        val changed = state.endpoints.any { it.id == id && it.customHeaders != value }
        if (changed) {
            // A proxy token can be the reason an address is reachable; the old verdict is stale.
            healthStore.clear(id)
        }
        state.copy(
            endpoints = state.endpoints.map { if (it.id == id) it.copy(customHeaders = value) else it },
            verifiedConfig = if (changed && state.activeEndpointId == id) null else state.verifiedConfig,
            error = null,
        )
    }

    fun updateUsername(value: String) = _state.update { it.copy(username = value, error = null) }
    fun updatePassword(value: String) = _state.update { it.copy(password = value, error = null) }
    fun updateApiKey(value: String) = _state.update { it.copy(apiKey = value, error = null) }
    fun updateProtected(value: Boolean) = _state.update { it.copy(protected = value, error = null) }

    fun addEndpoint() = _state.update {
        it.copy(endpoints = it.endpoints + ServerEndpoint(url = ""), error = null)
    }

    fun removeEndpoint(id: String) = _state.update { state ->
        if (state.endpoints.size <= 1) return@update state
        healthStore.clear(id)
        val remaining = state.endpoints.filterNot { it.id == id }
        state.copy(
            endpoints = remaining,
            // Removing the active address promotes the one that takes its place in priority order.
            activeEndpointId = if (state.activeEndpointId == id) remaining.first().id else state.activeEndpointId,
            verifiedConfig = if (state.activeEndpointId == id) null else state.verifiedConfig,
            error = null,
        )
    }

    fun moveEndpoint(id: String, offset: Int) = _state.update { state ->
        val index = state.endpoints.indexOfFirst { it.id == id }
        val target = index + offset
        if (index < 0 || target !in state.endpoints.indices) return@update state
        val reordered = state.endpoints.toMutableList()
        val moved = reordered.removeAt(index)
        reordered.add(target, moved)
        state.copy(endpoints = reordered)
    }

    fun selectActive(id: String) = _state.update { state ->
        if (state.endpoints.none { it.id == id }) return@update state
        state.copy(activeEndpointId = id, error = null)
    }

    /** Validates the active address with the entered credentials (mirrors iOS testConnection). */
    fun verify() {
        val state = _state.value
        if (!state.canVerify) return
        if (CustomHttpHeader.hasUnusableInput(state.activeEndpoint?.customHeaders.orEmpty())) {
            _state.update { it.copy(error = appContext.getString(R.string.custom_headers_invalid_warning)) }
            return
        }
        val config = state.currentConfig
        val endpoint = state.activeEndpoint
        _state.update { it.copy(verifying = true, error = null) }
        viewModelScope.launch {
            try {
                val response = ApiClients(config).currentUser.getCurrentUser().awaitRawResponse()
                if (!response.isSuccessful) throw HttpException(response)
                val user = response.body() ?: throw HttpException(response)
                // The validation round-trip also hands back this host's session token: keep it for the
                // address being validated, even when it is only a backup that never became active.
                response.headers()[ApiClients.SESSION_TOKEN_HEADER]
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { sessionTokens.set(config.sessionIdentity, it) }
                if (endpoint != null) healthStore.probeEndpoint(config, endpoint, force = true)
                _state.update {
                    it.copy(
                        verifying = false,
                        verifiedConfig = config,
                        verifiedUser = user,
                        error = null,
                    )
                }
            } catch (e: HttpException) {
                val message = if (e.code() == 401 || e.code() == 403) {
                    appContext.getString(R.string.server_error_invalid_credentials)
                } else {
                    appContext.getString(R.string.server_error_unreachable)
                }
                _state.update { it.copy(verifying = false, verifiedConfig = null, error = message) }
            } catch (e: IOException) {
                _state.update { it.copy(verifying = false, verifiedConfig = null, error = appContext.getString(R.string.server_error_unreachable)) }
            } catch (e: Exception) {
                _state.update { it.copy(verifying = false, verifiedConfig = null, error = appContext.getString(R.string.server_error_unreachable)) }
            }
        }
    }

    /**
     * Saves: backup-address and display-name edits persist directly; a changed active address or
     * credentials must have been validated. The cache anchor is never rewritten here — it belongs to
     * the instance, not to one of its addresses.
     */
    fun save() {
        val state = _state.value
        val original = state.original ?: return
        if (!state.canSave) return
        // Saving normalizes every address, which would silently strip an unusable header; keep
        // the user's input and point them at the highlighted row instead.
        if (state.endpoints.any { CustomHttpHeader.hasUnusableInput(it.customHeaders) }) {
            _state.update { it.copy(error = appContext.getString(R.string.custom_headers_invalid_warning)) }
            return
        }
        // Enabling protection on a device that cannot authenticate would lock the user out without
        // any way back in (iOS disables the toggle and blocks the save the same way).
        val protectionChanged = state.protected != original.protected
        if (protectionChanged && state.protected && !state.canAuthenticate) {
            _state.update { it.copy(error = appContext.getString(R.string.protected_auth_unavailable)) }
            return
        }
        val activeUrl = ServerEndpoint.normalizeServerUrl(state.activeUrl)
        val endpoints = ServerEndpoint.normalized(state.endpoints + ServerEndpoint(url = activeUrl))
        // When credentials were validated, refresh the admin flag from the server roles; otherwise keep the original value
        val isAdmin = if (state.requiresVerification && state.verifiedUser != null) {
            state.verifiedUser.roles.contains("ADMIN")
        } else {
            original.isAdmin
        }
        val updated = original.copy(
            name = state.name.trim(),
            baseUrl = activeUrl,
            endpoints = endpoints,
            username = state.username.trim(),
            password = state.password,
            apiKey = state.apiKey.trim(),
            isAdmin = isAdmin,
            protected = state.protected,
        )
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            // Changing the protection flag itself requires device authentication (iOS saveChanges):
            // nobody gets to protect — or unprotect — a server without proving it is their device.
            if (protectionChanged) {
                val authenticated = deviceAuth.authenticate(
                    appContext.getString(R.string.protected_auth_change_reason),
                )
                if (!authenticated) {
                    _state.update { it.copy(saving = false) }
                    return@launch
                }
            }
            // The edited instance is active when the session is signed in to any of its addresses.
            val active = configStore.config.first()
            val wasActive = active != null &&
                original.containsUrl(active.normalizedBaseUrl) &&
                active.username == original.username
            // A replaced address or account invalidates the token the old identity earned; a password
            // change keeps the token the validation just obtained under this address.
            if (updated.sessionIdentity != original.sessionIdentity) {
                sessionTokens.clear(original.sessionIdentity)
            }
            configStore.updateInstance(updated)
            if (wasActive) {
                // Switching address changes every cover URL, so the stale cover-id registry must go.
                if (updated.normalizedBaseUrl != original.normalizedBaseUrl) CoverUrlRegistry.clear()
                // Only an address/account change is a new instance identity: that is the sole case
                // where saved tab state should be dropped. Renaming or rotating credentials keeps the
                // same shelf, so don't bump the epoch and reset the user's scroll position.
                val identityChanged = updated.sessionIdentity != original.sessionIdentity
                configStore.save(updated.toConfig(), bumpEpoch = identityChanged)
            }
            // The gate keeps a synchronous copy of the active instance's flag (iOS Current.protected).
            protectedAccess.refreshProtectionFlag()
            _state.update { it.copy(saving = false, saved = true) }
        }
    }
}
