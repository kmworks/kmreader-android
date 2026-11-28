package com.kmworks.kmreader.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.network.ServerEndpointProbeStatus

/**
 * Compact probe badge used wherever an address is listed (mirrors iOS `ServerEndpointStatusLabel`):
 * latency when healthy, the failure kind otherwise. Nothing is drawn before the first probe.
 */
@Composable
internal fun ServerEndpointStatusText(
    status: ServerEndpointProbeStatus?,
    modifier: Modifier = Modifier,
) {
    val text = when (status) {
        is ServerEndpointProbeStatus.Reachable ->
            stringResource(R.string.server_endpoint_status_ms, status.milliseconds)
        ServerEndpointProbeStatus.Unauthorized -> stringResource(R.string.server_endpoint_status_unauthorized)
        ServerEndpointProbeStatus.Unreachable -> stringResource(R.string.server_endpoint_status_unreachable)
        ServerEndpointProbeStatus.Checking -> stringResource(R.string.server_endpoint_status_checking)
        null -> return
    }
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = when (status) {
            is ServerEndpointProbeStatus.Reachable -> Color(0xFF34C759)
            ServerEndpointProbeStatus.Unauthorized -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
