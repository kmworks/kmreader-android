package com.kmworks.kmreader.ui.login

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.UserDto
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.CustomHttpHeader
import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerInstance
import com.kmworks.kmreader.core.network.SessionTokenStore
import com.kmworks.kmreader.core.network.awaitRawResponse
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException
import javax.inject.Inject

/** Authentication method. */
enum class AuthMode(@param:StringRes val labelRes: Int) {
    Password(R.string.login_auth_password),
    ApiKey(R.string.login_auth_api_key),
}

/** Login page form and progress state. */
data class LoginUiState(
    val serverUrl: String = "",
    /** Optional custom display name for the saved instance (blank = fall back to the server host). */
    val instanceName: String = "",
    /** Headers for the address being logged in to; values remain masked in the form. */
    val customHeaders: List<CustomHttpHeader> = emptyList(),
    val customHeadersExpanded: Boolean = false,
    val authMode: AuthMode = AuthMode.Password,
    val username: String = "",
    val password: String = "",
    val apiKey: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    /** User filled in after a successful probe, used for the welcome text. */
    val connectedUser: UserDto? = null,
) {
    val canSubmit: Boolean
        get() = !loading && serverUrl.isNotBlank() && when (authMode) {
            AuthMode.Password -> username.isNotBlank() && password.isNotBlank()
            AuthMode.ApiKey -> apiKey.isNotBlank()
        }
}

/** Login: probe credentials with a temporary ApiClients and persist the config on success. */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val configStore: ServerConfigStore,
    private val sessionTokens: SessionTokenStore,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var savedInstances: List<ServerInstance> = emptyList()
    private var customHeadersTouched = false
    private var prefilledHeadersUrl = ""
    private var prefilledHeadersUsername = ""

    init {
        viewModelScope.launch {
            configStore.instances.collect { instances ->
                savedInstances = instances
                prefillSavedCustomHeaders()
            }
        }
    }

    fun updateServerUrl(value: String) {
        val resetHeaders = ServerEndpoint.normalizeServerUrl(value) !=
            ServerEndpoint.normalizeServerUrl(_uiState.value.serverUrl)
        if (resetHeaders) {
            customHeadersTouched = false
            prefilledHeadersUrl = ""
            prefilledHeadersUsername = ""
        }
        _uiState.update {
            it.copy(
                serverUrl = value,
                customHeaders = if (resetHeaders) emptyList() else it.customHeaders,
                customHeadersExpanded = if (resetHeaders) false else it.customHeadersExpanded,
                error = null,
            )
        }
        prefillSavedCustomHeaders()
    }

    fun updateInstanceName(value: String) = _uiState.update { it.copy(instanceName = value, error = null) }

    fun updateCustomHeaders(value: List<CustomHttpHeader>) {
        customHeadersTouched = true
        _uiState.update { it.copy(customHeaders = value, error = null) }
    }

    fun toggleCustomHeadersExpanded() =
        _uiState.update { it.copy(customHeadersExpanded = !it.customHeadersExpanded) }

    fun updateUsername(value: String) {
        _uiState.update { it.copy(username = value, error = null) }
        prefillSavedCustomHeaders()
    }

    fun updatePassword(value: String) = _uiState.update { it.copy(password = value, error = null) }
    fun updateApiKey(value: String) = _uiState.update { it.copy(apiKey = value, error = null) }

    fun updateAuthMode(mode: AuthMode) = _uiState.update { it.copy(authMode = mode, error = null) }

    /** Prefill per address/account; user edits and deliberately cleared headers always win. */
    private fun prefillSavedCustomHeaders() {
        val state = _uiState.value
        val normalizedUrl = ServerEndpoint.normalizeServerUrl(state.serverUrl)
        if (normalizedUrl.isEmpty() || customHeadersTouched ||
            (prefilledHeadersUrl == normalizedUrl && prefilledHeadersUsername == state.username)
        ) {
            return
        }
        val headers = savedCustomHeadersForLogin(savedInstances, normalizedUrl, state.username)
        if (headers.isEmpty()) return
        prefilledHeadersUrl = normalizedUrl
        prefilledHeadersUsername = state.username
        _uiState.update { current ->
            if (customHeadersTouched ||
                ServerEndpoint.normalizeServerUrl(current.serverUrl) != normalizedUrl
            ) {
                current
            } else {
                current.copy(
                    customHeaders = headers,
                    customHeadersExpanded = current.customHeadersExpanded || current.customHeaders.isEmpty(),
                )
            }
        }
    }

    /** Probe login; on success persist the config (AppRoot gating enters the main UI automatically). */
    fun login() {
        val state = _uiState.value
        if (!state.canSubmit) return
        // An unusable header would be dropped from the config and the request would fail as if the
        // credentials were wrong; warn and reveal the editor instead of sending a doomed probe.
        if (CustomHttpHeader.hasUnusableInput(state.customHeaders)) {
            _uiState.update {
                it.copy(error = context.getString(R.string.custom_headers_invalid_warning), customHeadersExpanded = true)
            }
            return
        }
        val config = ServerConfig(
            baseUrl = state.serverUrl.trim(),
            username = state.username.trim(),
            password = state.password,
            apiKey = state.apiKey.trim(),
            customHeaders = CustomHttpHeader.normalized(state.customHeaders),
        )
        if (!config.isConfigured) return
        _uiState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val response = ApiClients(config).currentUser.getCurrentUser().awaitRawResponse()
                if (!response.isSuccessful) throw HttpException(response)
                val user = response.body() ?: throw HttpException(response)
                val finalConfig = config.copy(isAdmin = user.roles.contains("ADMIN"))
                // Upsert first and activate that canonical row in the same transaction. In particular,
                // logging in through a new address must retain the existing instance's cache anchor.
                val activeConfig = configStore.activateLogin(finalConfig, state.instanceName)
                // Komga issues a session token with every authenticated response; keep it so later requests
                // carry only `X-Auth-Token` (iOS AuthService.establishSession stores it the same way).
                // Temporary clients never record it themselves — this is the explicit "credentials accepted" write.
                response.headers()[ApiClients.SESSION_TOKEN_HEADER]
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { sessionTokens.set(activeConfig.sessionIdentity, it) }
                _uiState.update { it.copy(loading = false, connectedUser = user) }
            } catch (e: HttpException) {
                val message = if (e.code() == 401 || e.code() == 403) {
                    context.getString(R.string.login_error_invalid_credentials)
                } else {
                    context.getString(R.string.login_error_unreachable)
                }
                _uiState.update { it.copy(loading = false, error = message) }
            } catch (e: IOException) {
                _uiState.update { it.copy(loading = false, error = context.getString(R.string.login_error_unreachable)) }
            } catch (e: Exception) {
                _uiState.update { it.copy(loading = false, error = context.getString(R.string.login_error_unreachable)) }
            }
        }
    }
}

/** Saved headers for a login address, preferring the matching account when addresses are shared. */
internal fun savedCustomHeadersForLogin(
    instances: List<ServerInstance>,
    serverUrl: String,
    username: String,
): List<CustomHttpHeader> {
    val normalizedUrl = ServerEndpoint.normalizeServerUrl(serverUrl)
    if (normalizedUrl.isEmpty()) return emptyList()
    val candidates = instances.flatMap { instance ->
        instance.allEndpoints
            .filter { it.normalizedUrl == normalizedUrl && it.customHeaders.isNotEmpty() }
            .map { instance.username to it.customHeaders }
    }
    val matched = candidates.firstOrNull { it.first == username } ?: candidates.firstOrNull()
    return CustomHttpHeader.normalized(matched?.second.orEmpty())
}
