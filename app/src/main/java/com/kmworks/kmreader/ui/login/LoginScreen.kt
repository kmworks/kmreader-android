package com.kmworks.kmreader.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppDropdownField
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppTextAction
import com.kmworks.kmreader.ui.components.CustomHeadersEditor
import com.kmworks.kmreader.ui.components.MiuixPanelCard
import com.kmworks.kmreader.ui.components.MiuixPanelProgress
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Login / connect server (mirrors LoginView): a centered narrow column with the server URL, an optional
 * instance display name, plus either username-password or API Key authentication; a successful probe
 * enters the main UI automatically.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: LoginViewModel = hiltViewModel(),
    /** When used as "Add Server" from a signed-in state, notify the caller to close this page after login. */
    onLoggedIn: (() -> Unit)? = null,
    /** Enter On My Device without a server. Null hides the entry (e.g. the "Add Server" page). */
    onUseLocalMode: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var customHeadersExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(state.connectedUser) {
        if (state.connectedUser != null) onLoggedIn?.invoke()
    }

    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = if (miuix) MiuixTheme.colorScheme.surface else MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Column(
                modifier = Modifier
                    .widthIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (miuix) {
                    MiuixText(
                        "KMReader",
                        style = MiuixTheme.textStyles.title2,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    MiuixText(
                        stringResource(R.string.login_subtitle),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    Text("KMReader", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        stringResource(R.string.login_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(32.dp))
                LoginFormHost {
                AppFormTextField(
                    value = state.serverUrl,
                    onValueChange = viewModel::updateServerUrl,
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.login_server_url),
                    placeholder = "https://komga.example.com",
                    leadingIcon = { LoginFieldIcon(Icons.Filled.Dns) },
                    singleLine = true,
                    enabled = !state.loading,
                )
                Spacer(Modifier.height(4.dp))
                AppTextAction(
                    text = stringResource(R.string.custom_headers_title) + if (customHeadersExpanded) " −" else " +",
                    onClick = { customHeadersExpanded = !customHeadersExpanded },
                    enabled = !state.loading,
                )
                if (customHeadersExpanded) {
                    Spacer(Modifier.height(8.dp))
                    CustomHeadersEditor(
                        headers = state.customHeaders,
                        onHeadersChange = viewModel::updateCustomHeaders,
                        enabled = !state.loading,
                        showHint = true,
                    )
                }
                Spacer(Modifier.height(12.dp))
                // Optional instance name (mirrors iOS LoginView "Instance Name (Optional)"),
                // persisted into the saved server row instead of falling back to the host.
                AppFormTextField(
                    value = state.instanceName,
                    onValueChange = viewModel::updateInstanceName,
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.login_instance_name),
                    placeholder = stringResource(R.string.login_instance_name_placeholder),
                    supportingText = stringResource(R.string.server_edit_display_name_hint),
                    singleLine = true,
                    enabled = !state.loading,
                )
                Spacer(Modifier.height(12.dp))
                if (miuix) {
                    AppDropdownField(
                        selectedLabel = stringResource(state.authMode.labelRes),
                        options = AuthMode.entries.map { it to stringResource(it.labelRes) },
                        onSelect = viewModel::updateAuthMode,
                        enabled = !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AuthMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.authMode == mode,
                                onClick = { viewModel.updateAuthMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = AuthMode.entries.size,
                                ),
                                enabled = !state.loading,
                            ) {
                                Text(stringResource(mode.labelRes))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (state.authMode) {
                    AuthMode.Password -> {
                        AppFormTextField(
                            value = state.username,
                            onValueChange = viewModel::updateUsername,
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.login_username),
                            leadingIcon = { LoginFieldIcon(Icons.Filled.Person) },
                            singleLine = true,
                            enabled = !state.loading,
                        )
                        Spacer(Modifier.height(12.dp))
                        AppFormTextField(
                            value = state.password,
                            onValueChange = viewModel::updatePassword,
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.login_password),
                            leadingIcon = { LoginFieldIcon(Icons.Filled.Lock) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            enabled = !state.loading,
                        )
                    }

                    AuthMode.ApiKey -> {
                        AppFormTextField(
                            value = state.apiKey,
                            onValueChange = viewModel::updateApiKey,
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.login_auth_api_key),
                            leadingIcon = { LoginFieldIcon(Icons.Filled.Key) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            enabled = !state.loading,
                        )
                    }
                }
                state.error?.let { error ->
                    Spacer(Modifier.height(12.dp))
                    if (miuix) {
                        MiuixText(
                            error,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                        )
                    } else {
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                state.connectedUser?.let { user ->
                    Spacer(Modifier.height(12.dp))
                    if (miuix) {
                        MiuixText(
                            stringResource(R.string.login_connected_as, user.email),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        Text(
                            stringResource(R.string.login_connected_as, user.email),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                }
                Spacer(Modifier.height(24.dp))
                if (miuix) {
                    if (state.loading) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            MiuixPanelProgress(size = 18.dp)
                        }
                    }
                    AppPrimaryButton(
                        text = stringResource(R.string.login_connect),
                        onClick = viewModel::login,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.canSubmit,
                    )
                } else {
                Button(
                    onClick = viewModel::login,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.canSubmit,
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(stringResource(R.string.login_connect))
                    }
                }
                }
                // Local Mode needs no account at all: it is offered beside the login form rather than
                // hidden behind a failed sign-in, and it leaves any saved server untouched.
                if (onUseLocalMode != null) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = onUseLocalMode,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.local_login_entry))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun LoginFormHost(content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixPanelCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                content = content,
            )
        }
        return
    }
    Column(content = content)
}

@Composable
private fun LoginFieldIcon(imageVector: ImageVector) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixIcon(
            imageVector,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        return
    }
    Icon(imageVector, contentDescription = null)
}
