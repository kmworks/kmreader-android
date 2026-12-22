package com.kmworks.kmreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.auth.ProtectedAccessController
import com.kmworks.kmreader.core.auth.ProtectedAccessGate

/**
 * Full-screen cover of the protected-server gate (Android counterpart of the iOS ProtectedCoverView).
 *
 * Drawn INSTEAD of the instance while the gate is checking or switching (nothing of the instance is
 * composed then), and ON TOP of the still-mounted instance while it is locked or unlocking, so the
 * open reader keeps its state and progress underneath — exactly the iOS "stays mounted under the
 * cover" behaviour.
 */
@Composable
fun ProtectedGateCover(
    gate: ProtectedAccessGate,
    protectedAccess: ProtectedAccessController,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        when (gate) {
            is ProtectedAccessGate.Locked -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.protected_locked_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.protected_locked_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = protectedAccess::unlockLockedServer) {
                    Text(stringResource(R.string.protected_unlock))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = protectedAccess::leaveLockedServer) {
                    Text(stringResource(R.string.protected_leave))
                }
            }
            is ProtectedAccessGate.Unlocking, ProtectedAccessGate.Switching -> CircularProgressIndicator()
            // A first authentication is on its way (or the session just ended): a blank page, never
            // a flash of the protected instance's content.
            else -> Unit
        }
    }
}
