package com.kmworks.kmreader.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.network.ServerInstance
import com.kmworks.kmreader.ui.components.AppChoiceChip
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppDropdownField
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppTextAction
import com.kmworks.kmreader.ui.components.CustomHeadersEditor
import com.kmworks.kmreader.ui.components.MiuixPanelCard
import com.kmworks.kmreader.ui.components.MiuixPanelProgress
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.RadioButton as MiuixRadioButton
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Server edit screen (mirrors iOS ServerEditView): display name, an ordered address list (one
 * selected as the active route) and the credentials shared by every address.
 * A new active address or changed credentials must be re-validated before saving; adding, relabelling,
 * reordering or removing a backup address saves directly, because an unreachable backup is exactly
 * what the user may be preparing for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(
    instance: ServerInstance,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: ServerEditViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(instance.id) { viewModel.start(instance) }
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    var useApiKey by remember(instance.id) { mutableStateOf(instance.useApiKey) }

    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Scaffold(
        containerColor = if (miuix) MiuixTheme.colorScheme.surface else MaterialTheme.colorScheme.background,
        topBar = {
            if (miuix) {
                MiuixTopAppBar(
                    title = stringResource(R.string.server_edit_title),
                    navigationIcon = settingsBackIcon {
                        MiuixIconButton(onClick = onBack) {
                            MiuixIcon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.server_edit_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    },
                    actions = {
                        Button(
                            onClick = viewModel::save,
                            enabled = state.canSave,
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            if (state.saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(stringResource(R.string.common_save))
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (miuix) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MiuixTheme.colorScheme.background)
                        .padding(16.dp),
                ) {
                    if (state.saving) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            MiuixPanelProgress(size = 18.dp)
                        }
                    }
                    AppPrimaryButton(
                        text = stringResource(R.string.common_save),
                        onClick = viewModel::save,
                        enabled = state.canSave,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // Change hint (mirrors iOS: a new active address or credentials must be re-validated before saving;
            // adding or relabelling a backup address does not)
            if (state.requiresVerification && state.verifiedConfig != state.currentConfig) {
                ServerEditHint(stringResource(R.string.server_edit_credentials_changed), error = true)
                Spacer(Modifier.height(8.dp))
            }

            AppFormTextField(
                value = state.name,
                onValueChange = viewModel::updateName,
                label = stringResource(R.string.server_edit_display_name),
                placeholder = state.activeUrl,
                supportingText = stringResource(R.string.server_edit_display_name_hint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            ServerEditLabel(stringResource(R.string.server_endpoints_title))
            Spacer(Modifier.height(4.dp))
            ServerEditHint(stringResource(R.string.server_endpoints_hint))
            Spacer(Modifier.height(4.dp))
            ServerEditHint(stringResource(R.string.custom_headers_hint))
            Spacer(Modifier.height(8.dp))

            val statuses by viewModel.endpointStatuses.collectAsStateWithLifecycle()
            state.endpoints.forEachIndexed { index, endpoint ->
                val isActive = endpoint.id == state.activeEndpointId
                val duplicate = endpoint.normalizedUrl.isNotEmpty() && endpoint.normalizedUrl in state.duplicateUrls
                ServerEditGroupCard {
                    if (miuix) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            MiuixRadioButton(
                                selected = isActive,
                                onClick = { viewModel.selectActive(endpoint.id) },
                                modifier = Modifier.padding(top = 18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AppFormTextField(
                                    value = endpoint.name,
                                    onValueChange = { viewModel.updateEndpointName(endpoint.id, it) },
                                    label = stringResource(R.string.server_endpoint_label),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                AppFormTextField(
                                    value = endpoint.url,
                                    onValueChange = { viewModel.updateEndpointUrl(endpoint.id, it) },
                                    label = stringResource(R.string.server_endpoint_url),
                                    placeholder = "https://komga.example.com",
                                    isError = duplicate,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                CustomHeadersEditor(
                                    headers = endpoint.customHeaders,
                                    onHeadersChange = { viewModel.updateEndpointHeaders(endpoint.id, it) },
                                    enabled = !state.saving && !state.verifying,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AppTextAction(
                                        text = stringResource(R.string.server_endpoint_move_up),
                                        onClick = { viewModel.moveEndpoint(endpoint.id, -1) },
                                        enabled = index > 0,
                                    )
                                    AppTextAction(
                                        text = stringResource(R.string.server_endpoint_move_down),
                                        onClick = { viewModel.moveEndpoint(endpoint.id, 1) },
                                        enabled = index < state.endpoints.lastIndex,
                                    )
                                    AppTextAction(
                                        text = stringResource(R.string.server_endpoint_remove),
                                        onClick = { viewModel.removeEndpoint(endpoint.id) },
                                        enabled = state.endpoints.size > 1,
                                        destructive = true,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier.padding(top = 18.dp),
                            ) {
                                ServerEndpointStatusText(status = statuses[endpoint.id])
                                if (isActive) {
                                    MiuixText(
                                        stringResource(R.string.server_endpoint_active),
                                        style = MiuixTheme.textStyles.body2,
                                        color = Color(0xFF34C759),
                                    )
                                }
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = isActive,
                                onClick = { viewModel.selectActive(endpoint.id) },
                            )
                            AppFormTextField(
                                value = endpoint.name,
                                onValueChange = { viewModel.updateEndpointName(endpoint.id, it) },
                                label = stringResource(R.string.server_endpoint_label),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            ServerEndpointStatusText(status = statuses[endpoint.id])
                        }
                        AppFormTextField(
                            value = endpoint.url,
                            onValueChange = { viewModel.updateEndpointUrl(endpoint.id, it) },
                            label = stringResource(R.string.server_endpoint_url),
                            placeholder = "https://komga.example.com",
                            isError = duplicate,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth().padding(start = 48.dp),
                        )
                        CustomHeadersEditor(
                            headers = endpoint.customHeaders,
                            onHeadersChange = { viewModel.updateEndpointHeaders(endpoint.id, it) },
                            enabled = !state.saving && !state.verifying,
                            modifier = Modifier.fillMaxWidth().padding(start = 48.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppTextAction(
                                text = stringResource(R.string.server_endpoint_move_up),
                                onClick = { viewModel.moveEndpoint(endpoint.id, -1) },
                                enabled = index > 0,
                            )
                            AppTextAction(
                                text = stringResource(R.string.server_endpoint_move_down),
                                onClick = { viewModel.moveEndpoint(endpoint.id, 1) },
                                enabled = index < state.endpoints.lastIndex,
                            )
                            AppTextAction(
                                text = stringResource(R.string.server_endpoint_remove),
                                onClick = { viewModel.removeEndpoint(endpoint.id) },
                                enabled = state.endpoints.size > 1,
                                destructive = true,
                            )
                            Spacer(Modifier.weight(1f))
                            if (isActive) {
                                Text(
                                    stringResource(R.string.server_endpoint_active),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF34C759),
                                )
                            }
                        }
                    }
                }
            }
            if (miuix) {
                AppSecondaryButton(
                    text = stringResource(R.string.server_endpoint_add),
                    onClick = viewModel::addEndpoint,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            } else {
                TextButton(onClick = viewModel::addEndpoint) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.server_endpoint_add))
                }
            }
            if (state.hasDuplicateEndpoints) {
                ServerEditHint(stringResource(R.string.server_endpoints_duplicate), error = true)
            }

            Spacer(Modifier.height(16.dp))
            ServerEditLabel(stringResource(R.string.server_edit_auth_method))
            Spacer(Modifier.height(8.dp))
            if (miuix) {
                AppDropdownField(
                    selectedLabel = if (useApiKey) "API Key" else stringResource(R.string.server_auth_username_password),
                    options = listOf(
                        false to stringResource(R.string.server_auth_username_password),
                        true to "API Key",
                    ),
                    onSelect = { useApiKey = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppChoiceChip(
                        selected = !useApiKey,
                        onClick = { useApiKey = false },
                        label = stringResource(R.string.server_auth_username_password),
                    )
                    AppChoiceChip(
                        selected = useApiKey,
                        onClick = { useApiKey = true },
                        label = "API Key",
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (!useApiKey) {
                AppFormTextField(
                    value = state.username,
                    onValueChange = viewModel::updateUsername,
                    label = stringResource(R.string.server_username),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                AppFormTextField(
                    value = state.password,
                    onValueChange = viewModel::updatePassword,
                    label = stringResource(R.string.server_password),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                AppFormTextField(
                    value = state.apiKey,
                    onValueChange = viewModel::updateApiKey,
                    label = "API Key",
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(16.dp))
            if (miuix) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppSecondaryButton(
                        text = stringResource(R.string.server_validate_connection),
                        onClick = viewModel::verify,
                        enabled = state.canVerify,
                    )
                    if (state.verifying) {
                        Spacer(Modifier.width(12.dp))
                        MiuixPanelProgress(size = 18.dp)
                    }
                }
            } else {
                OutlinedButton(
                    onClick = viewModel::verify,
                    enabled = state.canVerify,
                ) {
                    if (state.verifying) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(stringResource(R.string.server_validate_connection))
                }
            }

            // Validation result
            val verified = state.verifiedUser != null && state.verifiedConfig == state.currentConfig
            if (verified) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (miuix) {
                        MiuixIcon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.size(8.dp))
                    ServerEditHint(
                        stringResource(R.string.server_verified_format, state.verifiedUser?.email.orEmpty()) +
                            if (state.verifiedUser?.roles?.contains("ADMIN") == true) {
                                " " + stringResource(R.string.server_admin_suffix)
                            } else {
                                ""
                            },
                    )
                }
            }
            state.error?.let { error ->
                Spacer(Modifier.height(12.dp))
                ServerEditHint(error, error = true)
            }

            // Privacy (mirrors the iOS ServerEditView Privacy section): a protected server hides
            // from the normal list and requires device authentication before switching to it.
            // Enabling needs a device that can authenticate; changing the flag authenticates on save.
            Spacer(Modifier.height(16.dp))
            SettingsSection(
                title = stringResource(R.string.protected_privacy_title),
                footer = if (!state.canAuthenticate && !state.protected) {
                    stringResource(R.string.protected_requires_auth)
                } else {
                    null
                },
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.protected_server_toggle),
                    subtitle = stringResource(R.string.protected_server_toggle_hint),
                    checked = state.protected,
                    onCheckedChange = viewModel::updateProtected,
                    icon = Icons.Outlined.Lock,
                    enabled = state.canAuthenticate || state.protected,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ServerEditGroupCard(content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixPanelCard(modifier = Modifier.padding(bottom = 12.dp)) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
        return
    }
    Column(modifier = Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun ServerEditLabel(text: String) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        return
    }
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ServerEditHint(text: String, error: Boolean = false) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text,
            style = MiuixTheme.textStyles.body2,
            color = if (error) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        return
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
