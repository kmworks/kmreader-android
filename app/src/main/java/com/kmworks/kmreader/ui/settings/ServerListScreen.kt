package com.kmworks.kmreader.ui.settings

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ServerEndpoint
import com.kmworks.kmreader.core.network.ServerEndpointProbeStatus
import com.kmworks.kmreader.core.network.ServerInstance
import com.kmworks.kmreader.ui.RootViewModel
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.login.LoginScreen
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.MiuixPanelProgress
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.launch

/**
 * Server account list screen (mirrors iOS ServerListView management mode + ServerRowView rich cards):
 * saved instances sorted by lastUsedAt descending; cards show avatar/name/URL/detail rows/Active badge.
 * Tapping a card switches to it (the current instance is not tappable); long-press shows a delete menu;
 * Add Server and Logout sit at the bottom.
 * Logout only clears the active session config; instance credentials are kept for one-tap switching back
 * (mirrors the default iOS logout).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerListScreen(
    onBack: () -> Unit,
    // Handed down by the settings host instead of resolved here: this is a pushed page with its own
    // view-model store, and a second RootViewModel would stop the app-wide SSE stream on creation.
    rootViewModel: RootViewModel,
    viewModel: ServerListViewModel = hiltViewModel(),
) {
    val instances by viewModel.instances.collectAsStateWithLifecycle()
    // Protected servers stay out of the normal list until the user authenticates through the
    // visibility toggle (iOS visibleInstances); the gate hides them again on backgrounding.
    val visibleInstances by viewModel.visibleInstances.collectAsStateWithLifecycle()
    val hasProtectedServers by viewModel.hasProtectedServers.collectAsStateWithLifecycle()
    val showProtectedServers by viewModel.showProtectedServers.collectAsStateWithLifecycle()
    val activeConfig by viewModel.activeConfig.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    // On My Device owns the session: no card is current and there is no server session to end.
    val localSession = activeSession is ActiveSession.Local
    val switchingId by viewModel.switchingInstanceId.collectAsStateWithLifecycle()
    val switchingEndpointId by viewModel.switchingEndpointId.collectAsStateWithLifecycle()
    val endpointStatuses by viewModel.endpointStatuses.collectAsStateWithLifecycle()
    var showAddServer by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<ServerInstance?>(null) }
    var deleteTarget by remember { mutableStateOf<ServerInstance?>(null) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    // Refresh the latency badges each time the list is shown (the store throttles repeat probes).
    // Hidden protected servers are not probed: their addresses must not leak into network traffic
    // or health badges while the user has not revealed them.
    LaunchedEffect(visibleInstances) { viewModel.probeEndpoints(visibleInstances) }

    val switchNotice by viewModel.switchNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Resolve the notice text here (configuration-aware) and hand it to Toast, which only takes a string.
    val switchNoticeText = switchNotice?.let { notice ->
        when (notice.kind) {
            ServerListViewModel.EndpointSwitchNotice.Switched ->
                stringResource(R.string.server_endpoint_switched, notice.endpointName)
            ServerListViewModel.EndpointSwitchNotice.Unreachable ->
                stringResource(R.string.server_error_unreachable)
            ServerListViewModel.EndpointSwitchNotice.Unauthorized ->
                stringResource(R.string.server_error_invalid_credentials)
        }
    }
    LaunchedEffect(switchNotice) {
        val text = switchNoticeText ?: return@LaunchedEffect
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        viewModel.consumeSwitchNotice()
    }

    if (showAddServer) {
        // Reuse the login form to add a server; on success it writes the active session and appears in the list (mirrors iOS presenting LoginView as a sheet)
        LoginScreen(onLoggedIn = { showAddServer = false })
        return
    }

    editTarget?.let { target ->
        // Editing always operates on the latest instance value (renames/validation may have updated the list)
        val current = instances.firstOrNull { it.id == target.id } ?: target
        ServerEditScreen(
            instance = current,
            onBack = { editTarget = null },
            onSaved = { editTarget = null },
        )
        return
    }

    SystemScaffold(title = stringResource(R.string.server_list_title), onBack = onBack) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
        ) {
            if (instances.isEmpty()) {
                item {
                    // Empty state (mirrors iOS "No servers added yet")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Outlined.Dns,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.server_list_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // On My Device sits with the servers because that is what it is: the other instance the app
            // can be in, one tap away in either direction. It is not in Settings, where the account
            // group lists accounts and a local library is not one.
            item(key = "on-my-device") {
                LocalDeviceCard(
                    active = localSession,
                    onClick = { if (!localSession) rootViewModel.enterLocalMode() },
                )
                Spacer(Modifier.height(10.dp))
            }
            items(visibleInstances, key = { it.id }) { instance ->
                // The active instance is the one whose session is signed in to *any* of its addresses,
                // not necessarily the address currently configured (it may fail over later). A saved
                // address alone does not make a card current: On My Device keeps the Komga credentials
                // on purpose so returning needs no login, and marking that row Active would also make
                // it untappable -- locking the user inside Local Mode.
                val active = activeSession is ActiveSession.Komga && activeConfig?.let {
                    instance.containsUrl(it.normalizedBaseUrl) && it.username == instance.username
                } == true
                val scope = rememberCoroutineScope()
                ServerCard(
                    instance = instance,
                    active = active,
                    switching = switchingId == instance.id,
                    switchingEndpointId = switchingEndpointId,
                    endpointStatuses = endpointStatuses,
                    onClick = {
                        if (!active && switchingId == null) viewModel.switchTo(instance)
                    },
                    onSwitchEndpoint = { endpoint ->
                        scope.launch { viewModel.switchEndpoint(instance, endpoint) }
                    },
                    onEdit = { editTarget = instance },
                    onDelete = { deleteTarget = instance },
                )
                Spacer(Modifier.height(10.dp))
            }
            item {
                Spacer(Modifier.height(4.dp))
                // Visibility toggle for protected servers (iOS showProtectedServersBinding):
                // revealing authenticates; hiding is always free.
                if (hasProtectedServers) {
                    SettingsSection(footer = stringResource(R.string.protected_visibility_footer)) {
                        SettingsSwitchRow(
                            title = stringResource(R.string.protected_show_servers),
                            checked = showProtectedServers,
                            onCheckedChange = viewModel::setShowProtectedServers,
                            icon = Icons.Outlined.VerifiedUser,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                    AppSecondaryButton(
                        text = stringResource(R.string.server_add),
                        onClick = { showAddServer = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // On My Device has no server session to end, and the preserved credentials are only
                    // signed out of from the instance that is actually in use, so the row is not offered.
                    if (!localSession) {
                        AppSecondaryButton(
                            text = stringResource(R.string.server_logout),
                            onClick = { showLogoutConfirm = true },
                            destructive = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                } else {
                    TextButton(
                        onClick = { showAddServer = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.server_add))
                    }
                    if (!localSession) {
                        TextButton(
                            onClick = { showLogoutConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.server_logout))
                        }
                    }
                }
            }
            if (hasProtectedServers) {
                item {
                    Spacer(Modifier.height(8.dp))
                    // Background lock / automatic leaving (iOS ProtectedServerLockSection).
                    ProtectedServerLockSection(
                        viewModel = viewModel,
                        servers = instances.filterNot { it.protected },
                    )
                }
            }
        }
    }

    deleteTarget?.let { target ->
        // Deleting is about the stored row and the credentials saved with it, so this asks whether the
        // target is the configured instance -- not whether a server session is active right now.
        val isConfigured = activeConfig?.let {
            target.containsUrl(it.normalizedBaseUrl) && it.username == target.username
        } == true
        ConfirmDeleteDialog(
            title = stringResource(R.string.server_delete_title),
            message = if (isConfigured) {
                stringResource(R.string.server_delete_active_message, target.displayName)
            } else {
                stringResource(R.string.server_delete_message, target.displayName)
            },
            onConfirm = {
                if (isConfigured) rootViewModel.logout()
                viewModel.delete(target)
            },
            onDismiss = { deleteTarget = null },
        )
    }

    if (showLogoutConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.server_logout),
            message = stringResource(R.string.server_logout_message),
            confirmText = stringResource(R.string.server_logout),
            onConfirm = rootViewModel::logout,
            onDismiss = { showLogoutConfirm = false },
        )
    }
}

/**
 * Server rich card (mirrors iOS ServerRowView): gradient card, circular avatar (admin crown / server glyph),
 * name/URL, Active capsule, detail rows (username/role/auth method/last used) and a switching spinner.
 * The current instance is highlighted with the green tint and border; long-press shows the edit/delete menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerCard(
    instance: ServerInstance,
    active: Boolean,
    switching: Boolean,
    switchingEndpointId: String?,
    endpointStatuses: Map<String, ServerEndpointProbeStatus>,
    onClick: () -> Unit,
    onSwitchEndpoint: (ServerEndpoint) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    val accent = Color(0xFF34C759)
    val cardBrush = if (active) {
        Brush.linearGradient(listOf(accent.copy(alpha = 0.10f), accent.copy(alpha = 0.04f)))
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.16f),
            ),
        )
    }
    Box {
        ServerCardContainer(
            active = active,
            shape = shape,
            cardBrush = cardBrush,
            onClick = onClick,
            onLongClick = { menuOpen = true },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Circular avatar (iOS serverAvatar): green gradient for the active server.
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) {
                                Brush.linearGradient(listOf(accent, Color(0xFF30D158)))
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    ),
                                )
                            },
                            CircleShape,
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (instance.isAdmin) {
                            Icons.Filled.AdminPanelSettings
                        } else {
                            Icons.Outlined.Dns
                        },
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                        MiuixText(
                            instance.displayName,
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MiuixText(
                            instance.normalizedBaseUrl,
                            style = MiuixTheme.textStyles.body2.copy(fontFamily = FontFamily.Monospace),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = instance.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = instance.normalizedBaseUrl,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                when {
                    switching -> if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                        MiuixPanelProgress(size = 20.dp)
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    active -> Row(
                        modifier = Modifier
                            .background(accent.copy(alpha = 0.16f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = accent,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.server_active_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                        )
                    }
                    else -> Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
            Spacer(Modifier.height(10.dp))
            InfoRow(icon = { InfoIcon(Icons.Outlined.Person) }, text = instance.username)
            Spacer(Modifier.height(6.dp))
            InfoRow(
                icon = { InfoIcon(Icons.Outlined.VerifiedUser) },
                text = if (instance.isAdmin) {
                    stringResource(R.string.server_role_admin)
                } else {
                    stringResource(R.string.server_role_user)
                },
                emphasized = instance.isAdmin,
            )
            Spacer(Modifier.height(6.dp))
            InfoRow(
                icon = { InfoIcon(Icons.Outlined.Key) },
                text = if (instance.useApiKey) "API Key" else stringResource(R.string.server_auth_username_password),
            )
            Spacer(Modifier.height(6.dp))
            InfoRow(
                icon = { InfoIcon(Icons.Outlined.Schedule) },
                text = stringResource(R.string.server_last_used_format, relativeTime(instance.lastUsedAt)),
            )
            val endpoints = instance.allEndpoints
            if (endpoints.size > 1) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                Spacer(Modifier.height(8.dp))
                InfoRow(
                    icon = { InfoIcon(Icons.Outlined.Dns) },
                    text = stringResource(R.string.server_endpoints_count, endpoints.size),
                )
                Spacer(Modifier.height(2.dp))
                endpoints.forEach { endpoint ->
                    val isCurrent = endpoint.normalizedUrl == instance.normalizedBaseUrl
                    val busy = switchingEndpointId == endpoint.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            // Only the active instance can move between its addresses; on other cards the
                            // tap falls through to the card and activates the instance instead.
                            .clickable(
                                enabled = active && !isCurrent && switchingEndpointId == null,
                                onClick = { onSwitchEndpoint(endpoint) },
                            )
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isCurrent -> accent
                                        endpointStatuses[endpoint.id] is ServerEndpointProbeStatus.Reachable ->
                                            accent.copy(alpha = 0.55f)
                                        endpointStatuses[endpoint.id] == ServerEndpointProbeStatus.Unreachable ->
                                            MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
                                ),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = endpoint.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (endpoint.name.isNotBlank()) {
                                Text(
                                    text = endpoint.displayUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        when {
                            busy -> CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            isCurrent -> Text(
                                text = stringResource(R.string.server_endpoint_current),
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                            )
                            else -> ServerEndpointStatusText(endpointStatuses[endpoint.id])
                        }
                    }
                }
            }
        }
        KmDropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_edit)) },
                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_delete)) },
                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onDelete()
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerCardContainer(
    active: Boolean,
    shape: RoundedCornerShape,
    cardBrush: Brush,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixCard(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(0.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBrush)
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) Color(0xFF34C759).copy(alpha = 0.30f) else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(16.dp),
        content = content,
    )
}

/** Small icon for detail rows (16dp slot, mirrors iOS infoDetailRow). */
@Composable
private fun InfoIcon(imageVector: androidx.compose.ui.graphics.vector.ImageVector) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixIcon(
            imageVector,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        return
    }
    Icon(
        imageVector,
        contentDescription = null,
        modifier = Modifier.size(14.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun InfoRow(
    icon: @Composable () -> Unit,
    text: String,
    emphasized: Boolean = false,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.width(20.dp), contentAlignment = Alignment.CenterStart) {
            icon()
        }
        if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
            MiuixText(
                text,
                style = MiuixTheme.textStyles.body2,
                color = if (emphasized) Color(0xFF34C759) else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (emphasized) Color(0xFF34C759) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Relative time (mirrors the .relative format of iOS lastUsedDescription). */
@Composable
private fun relativeTime(epochMs: Long): String {
    val diff = System.currentTimeMillis() - epochMs
    val minutes = diff / 60_000
    val hours = diff / 3_600_000
    val days = diff / 86_400_000
    return when {
        minutes < 1 -> stringResource(R.string.settings_time_just_now)
        minutes < 60 -> stringResource(R.string.settings_time_minutes_ago, minutes)
        hours < 24 -> stringResource(R.string.settings_time_hours_ago, hours)
        days < 7 -> stringResource(R.string.settings_time_days_ago, days)
        // LocalConfiguration.current recomposes on locale change; Locale.getDefault() is not observable.
        else -> SimpleDateFormat("yyyy-MM-dd", LocalConfiguration.current.locales[0]).format(Date(epochMs))
    }
}

/**
 * The built-in, server-less library, listed with the saved servers. Entering it keeps the Komga
 * credentials in place, which is why the row above it can come back with one tap.
 */
@Composable
private fun LocalDeviceCard(active: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = !active, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.PhoneAndroid,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.local_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.local_instance_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.server_active_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

