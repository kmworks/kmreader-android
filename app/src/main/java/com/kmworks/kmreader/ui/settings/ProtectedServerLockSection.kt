package com.kmworks.kmreader.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.network.ServerInstance
import com.kmworks.kmreader.ui.components.AppDropdownField

/**
 * Protected-server lock settings (mirrors the iOS ProtectedServerLockSection on the server list):
 * lock when the app leaves for the background, optionally switch away automatically, and pick the
 * safe instance to land in. The footer spells out the chosen behaviour, exactly like iOS.
 */
@Composable
internal fun ProtectedServerLockSection(
    viewModel: ServerListViewModel,
    /** Non-protected servers that automatic leaving may switch to. */
    servers: List<ServerInstance>,
) {
    val lockInBackground by viewModel.lockProtectedServersInBackground.collectAsStateWithLifecycle()
    val leavesAutomatically by viewModel.leaveProtectedServerAutomatically.collectAsStateWithLifecycle()
    val leaveInstanceId by viewModel.protectedServerLeaveInstanceId.collectAsStateWithLifecycle()

    // The chosen server may have been deleted or made protected: fall back to On My Device.
    LaunchedEffect(servers, leaveInstanceId) {
        if (leaveInstanceId.isNotEmpty() && servers.none { it.id == leaveInstanceId }) {
            viewModel.setProtectedServerLeaveInstanceId("")
        }
    }

    SettingsSection(
        title = stringResource(R.string.protected_lock_section_title),
        footer = if (lockInBackground && leavesAutomatically) {
            stringResource(R.string.protected_lock_footer_auto)
        } else {
            stringResource(R.string.protected_lock_footer_manual)
        },
    ) {
        SettingsSwitchRow(
            title = stringResource(R.string.protected_lock_in_background),
            checked = lockInBackground,
            onCheckedChange = viewModel::setLockProtectedServersInBackground,
            icon = Icons.Outlined.Lock,
        )
        if (lockInBackground) {
            SettingsRowDivider()
            SettingsSwitchRow(
                title = stringResource(R.string.protected_leave_automatically),
                checked = leavesAutomatically,
                onCheckedChange = viewModel::setLeaveProtectedServerAutomatically,
            )
        }
        if (lockInBackground && leavesAutomatically) {
            val localLabel = stringResource(R.string.local_title)
            val options = listOf("" to localLabel) + servers.map { it.id to it.displayName }
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = stringResource(R.string.protected_leave_target),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                AppDropdownField(
                    selectedLabel = options.firstOrNull { it.first == leaveInstanceId }?.second ?: localLabel,
                    options = options,
                    onSelect = viewModel::setProtectedServerLeaveInstanceId,
                )
            }
        }
    }
}
