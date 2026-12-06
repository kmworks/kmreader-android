package com.kmworks.kmreader.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The "new version" dialog, shared by the launch check and the About page.
 *
 * "Download" prefers the release's APK asset and falls back to the release page; the browser does the
 * download, so the app needs no storage permission and no installer plumbing of its own.
 */
@Composable
fun UpdateAvailableDialog(
    state: AppUpdateState,
    onDismiss: () -> Unit,
) {
    val update = state.update ?: return
    val uriHandler = LocalUriHandler.current
    val notes = update.notes?.trim().orEmpty()
    val download = {
        val url = update.downloadUrl ?: update.releaseUrl
        if (url != null) runCatching { uriHandler.openUri(url) }
        onDismiss()
    }

    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        AppModalDialog(onDismissRequest = onDismiss) {
            Column(modifier = Modifier.padding(bottom = 20.dp)) {
                MiuixPanelHeader(
                    title = stringResource(R.string.settings_updates_dialog_title),
                    onDismiss = onDismiss,
                )
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MiuixText(
                        text = stringResource(
                            R.string.settings_updates_dialog_message,
                            update.version,
                            state.currentVersion,
                        ),
                        style = MiuixTheme.textStyles.body1,
                    )
                    if (notes.isNotEmpty()) {
                        MiuixText(
                            text = notes,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 40,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppSecondaryButton(
                        text = stringResource(R.string.settings_updates_later),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    AppPrimaryButton(
                        text = stringResource(R.string.settings_updates_download),
                        onClick = download,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_updates_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_updates_dialog_message,
                        update.version,
                        state.currentVersion,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (notes.isNotEmpty()) {
                    Text(
                        text = notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 40,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = download,
            ) {
                Text(stringResource(R.string.settings_updates_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_updates_later))
            }
        },
    )
}
