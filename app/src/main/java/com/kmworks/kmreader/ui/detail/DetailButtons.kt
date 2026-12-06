package com.kmworks.kmreader.ui.detail

import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.kmworks.kmreader.ui.components.secondaryButtonColors
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared neutral container for the series and book reading actions. */
@Composable
internal fun detailActionCardContainerColor(inModal: Boolean = false): Color = when {
    LocalAppUiStyle.current == AppUiStyle.Miuix && inModal -> MiuixTheme.colorScheme.secondaryContainer
    LocalAppUiStyle.current == AppUiStyle.Miuix -> MiuixTheme.colorScheme.background
    inModal -> MaterialTheme.colorScheme.surfaceContainerHighest
    else -> MaterialTheme.colorScheme.surface
}

/**
 * Secondary action inside the detail action card: peek, download, download-series.
 *
 * Filled with the same neutral the browse chips use, so these read as the quieter siblings of the
 * primary continue-reading button instead of as outlined boxes. Kept at
 * [androidx.compose.material3.FilledTonalButton] so ripple, disabled alpha and touch target stay
 * stock.
 */
@Composable
internal fun detailSecondaryButtonColors() = if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
    ButtonDefaults.filledTonalButtonColors(
        containerColor = MiuixTheme.colorScheme.secondaryContainer,
        contentColor = MiuixTheme.colorScheme.onSurface,
        disabledContainerColor = MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.38f),
        disabledContentColor = MiuixTheme.colorScheme.disabledOnSecondaryVariant,
    )
} else {
    secondaryButtonColors()
}
