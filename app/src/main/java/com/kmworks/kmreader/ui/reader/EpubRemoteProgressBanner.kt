package com.kmworks.kmreader.ui.reader

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import java.text.NumberFormat
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Material and Miuix counterparts of iOS EpubRemoteProgressBanner (close means Ignore). */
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
    val detail = stringResource(R.string.epub_remote_progress_detail, offer.chapterTitle, relativeTime)

    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixRemoteProgressBanner(
            title = title,
            detail = detail,
            actionPending = actionPending,
            onJump = onJump,
            onIgnore = onIgnore,
            modifier = modifier,
        )
        return
    }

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
                    text = detail,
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

@Composable
private fun MiuixRemoteProgressBanner(
    title: String,
    detail: String,
    actionPending: Boolean,
    onJump: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Deliberately no reader glass or extra shadow: Miuix contributes only its own components,
    // color roles and typography while the Material branch keeps its original presentation.
    MiuixCard(
        modifier = modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth(),
        cornerRadius = 22.dp,
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MiuixText(
                        text = stringResource(R.string.epub_remote_progress_title),
                        style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                    )
                    MiuixIconButton(onClick = onIgnore, enabled = !actionPending) {
                        MiuixIcon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.epub_remote_progress_dismiss),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                MiuixText(
                    text = title,
                    style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold),
                    color = MiuixTheme.colorScheme.onSurface,
                )
                MiuixText(
                    text = detail,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                MiuixButton(
                    onClick = onIgnore,
                    enabled = !actionPending,
                    modifier = Modifier.weight(1f),
                    colors = MiuixButtonDefaults.buttonColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        contentColor = MiuixTheme.colorScheme.onSurface,
                    ),
                ) {
                    MiuixText(
                        text = stringResource(R.string.epub_remote_progress_ignore),
                        color = if (actionPending) {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.65f)
                        } else {
                            MiuixTheme.colorScheme.onSurface
                        },
                    )
                }
                MiuixButton(
                    onClick = onJump,
                    enabled = !actionPending,
                    modifier = Modifier.weight(1f),
                    colors = MiuixButtonDefaults.buttonColorsPrimary(),
                ) {
                    MiuixText(
                        text = stringResource(R.string.epub_remote_progress_jump),
                        color = if (actionPending) {
                            MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
                        } else {
                            MiuixTheme.colorScheme.onPrimary
                        },
                    )
                }
            }
        }
    }
}
