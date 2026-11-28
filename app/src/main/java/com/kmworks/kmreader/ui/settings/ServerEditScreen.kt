package com.kmworks.kmreader.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

    Scaffold(
        topBar = {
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
                Text(
                    stringResource(R.string.server_edit_credentials_changed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
            }

            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::updateName,
                label = { Text(stringResource(R.string.server_edit_display_name)) },
                placeholder = { Text(state.activeUrl) },
                supportingText = { Text(stringResource(R.string.server_edit_display_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.server_endpoints_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.server_endpoints_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))

            val statuses by viewModel.endpointStatuses.collectAsStateWithLifecycle()
            state.endpoints.forEachIndexed { index, endpoint ->
                val isActive = endpoint.id == state.activeEndpointId
                val duplicate = endpoint.normalizedUrl.isNotEmpty() && endpoint.normalizedUrl in state.duplicateUrls
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = isActive,
                            onClick = { viewModel.selectActive(endpoint.id) },
                        )
                        OutlinedTextField(
                            value = endpoint.name,
                            onValueChange = { viewModel.updateEndpointName(endpoint.id, it) },
                            label = { Text(stringResource(R.string.server_endpoint_label)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        ServerEndpointStatusText(status = statuses[endpoint.id])
                    }
                    OutlinedTextField(
                        value = endpoint.url,
                        onValueChange = { viewModel.updateEndpointUrl(endpoint.id, it) },
                        label = { Text(stringResource(R.string.server_endpoint_url)) },
                        placeholder = { Text("https://komga.example.com") },
                        isError = duplicate,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 48.dp),
                    )
                    Row(modifier = Modifier.padding(start = 36.dp)) {
                        TextButton(
                            onClick = { viewModel.moveEndpoint(endpoint.id, -1) },
                            enabled = index > 0,
                        ) { Text(stringResource(R.string.server_endpoint_move_up)) }
                        TextButton(
                            onClick = { viewModel.moveEndpoint(endpoint.id, 1) },
                            enabled = index < state.endpoints.lastIndex,
                        ) { Text(stringResource(R.string.server_endpoint_move_down)) }
                        TextButton(
                            onClick = { viewModel.removeEndpoint(endpoint.id) },
                            enabled = state.endpoints.size > 1,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text(stringResource(R.string.server_endpoint_remove)) }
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
            TextButton(onClick = viewModel::addEndpoint) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.server_endpoint_add))
            }
            if (state.hasDuplicateEndpoints) {
                Text(
                    stringResource(R.string.server_endpoints_duplicate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.server_edit_auth_method),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !useApiKey,
                    onClick = { useApiKey = false },
                    label = { Text(stringResource(R.string.server_auth_username_password)) },
                )
                FilterChip(
                    selected = useApiKey,
                    onClick = { useApiKey = true },
                    label = { Text("API Key") },
                )
            }
            Spacer(Modifier.height(12.dp))

            if (!useApiKey) {
                OutlinedTextField(
                    value = state.username,
                    onValueChange = viewModel::updateUsername,
                    label = { Text(stringResource(R.string.server_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.password,
                    onValueChange = viewModel::updatePassword,
                    label = { Text(stringResource(R.string.server_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value = state.apiKey,
                    onValueChange = viewModel::updateApiKey,
                    label = { Text("API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(16.dp))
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

            // Validation result
            val verified = state.verifiedUser != null && state.verifiedConfig == state.currentConfig
            if (verified) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.server_verified_format, state.verifiedUser?.email.orEmpty()) +
                            if (state.verifiedUser?.roles?.contains("ADMIN") == true) {
                                " " + stringResource(R.string.server_admin_suffix)
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.error?.let { error ->
                Spacer(Modifier.height(12.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
