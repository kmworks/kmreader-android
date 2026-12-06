package com.kmworks.kmreader.ui.server

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar as MaterialTopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.MiuixPanelProgress
import com.kmworks.kmreader.ui.settings.settingsBackIcon
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminTopAppBar(
    title: String,
    onBack: () -> Unit,
    paneRoot: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixTopAppBar(
            title = title,
            navigationIcon = settingsBackIcon(paneRoot = paneRoot) {
                MiuixIconButton(onClick = onBack) {
                    MiuixIcon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                    )
                }
            },
            actions = actions,
        )
        return
    }
    MaterialTopAppBar(
        title = { Text(title) },
        navigationIcon = settingsBackIcon(paneRoot = paneRoot) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                )
            }
        },
        actions = actions,
    )
}

@Composable
internal fun AdminListCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixCard(
            modifier = modifier,
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(0.dp),
            content = content,
        )
        return
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        content = { Column(content = content) },
    )
}

@Composable
internal fun AdminLoading(modifier: Modifier = Modifier) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixPanelProgress(modifier = modifier, size = 24.dp)
        return
    }
    CircularProgressIndicator(modifier = modifier)
}
