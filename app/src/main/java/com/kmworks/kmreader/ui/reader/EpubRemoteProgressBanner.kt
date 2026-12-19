package com.kmworks.kmreader.ui.reader

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import java.text.NumberFormat

/** Material counterpart of iOS EpubRemoteProgressBanner (Jump / Ignore, close means Ignore). */
@Composable
fun EpubRemoteProgressBanner(
    offer: EpubRemoteProgressOffer,
    actionPending: Boolean,
    onJump: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val percent = offer.totalProgression?.let { total ->
        NumberFormat.getPercentInstance(locale).apply {
            maximumFractionDigits = 0
        }.format(total.coerceIn(0f, 1f))
    }
    val deviceName = offer.deviceName
    val title = when {
        percent != null && deviceName != null ->
            stringResource(R.string.epub_remote_progress_read_to_device, percent, deviceName)
        percent != null -> stringResource(R.string.epub_remote_progress_read_to_another, percent)
        deviceName != null -> stringResource(R.string.epub_remote_progress_newer_device, deviceName)
        else -> stringResource(R.string.epub_remote_progress_newer_another)
    }
    val relativeTime = DateUtils.getRelativeTimeSpanString(
        offer.modifiedAtMs,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()

    Surface(
        modifier = modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 4.dp,
        shadowElevation = 12.dp,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.epub_remote_progress_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onIgnore, enabled = !actionPending) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.epub_remote_progress_dismiss),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(
                        R.string.epub_remote_progress_detail,
                        offer.chapterTitle,
                        relativeTime,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onIgnore,
                    enabled = !actionPending,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.epub_remote_progress_ignore))
                }
                Button(
                    onClick = onJump,
                    enabled = !actionPending,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.epub_remote_progress_jump))
                }
            }
        }
    }
}
