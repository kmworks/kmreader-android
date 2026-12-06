package com.kmworks.kmreader.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.TopAppBar as MaterialTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val LocalMiuixSettingsHost = staticCompositionLocalOf { false }

/** Shared settings shell; callers keep one navigation contract regardless of the visual style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixSettingsScaffold(title, onBack, modifier, actions, content)
        return
    }
    androidx.compose.material3.Scaffold(
        modifier = modifier,
        topBar = {
            MaterialTopAppBar(
                title = { androidx.compose.material3.Text(title) },
                actions = actions,
                navigationIcon = settingsBackIcon {
                    MaterialIconButton(onClick = onBack) {
                        MaterialIcon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
            )
        },
        content = content,
    )
}

/** Miuix host for settings pages, including the popup host used by present and future overlay controls. */
@Composable
internal fun MiuixSettingsScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = title,
                navigationIcon = settingsBackIcon {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
                actions = actions,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        // Nested-scroll events bubble from each page's LazyColumn to this container, so every settings
        // page gets the reference implementation's collapsing large title without changing its content.
        CompositionLocalProvider(LocalMiuixSettingsHost provides true) {
            Box(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
                content(padding)
            }
        }
    }
}

@Composable
internal fun MiuixSettingsGroupCard(group: SettingsGroup, modifier: Modifier = Modifier) {
    // The reference Miuix hub lets card grouping speak for itself: no external group labels or dividers.
    MiuixSettingsSection(title = null, modifier = modifier) {
        group.rows.forEach { row -> MiuixSettingsRow(row) }
    }
}

@Composable
internal fun MiuixSettingsSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrEmpty()) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = RowInset, bottom = 6.dp),
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = CardCorner,
            insideMargin = PaddingValues(0.dp),
            content = content,
        )
        if (!footer.isNullOrEmpty()) {
            Text(
                text = footer,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = RowInset, end = RowInset, top = 6.dp),
            )
        }
    }
}

@Composable
private fun MiuixSettingsRow(row: SettingsRow) {
    val toggle = row.onCheckedChange
    val onClick = row.onClick ?: toggle?.let { change -> { change(!row.checked) } }
    val modifier = Modifier.fillMaxWidth().background(
        if (row.selected) MiuixTheme.colorScheme.surfaceVariant else Color.Transparent,
    )
    val startAction: @Composable () -> Unit = {
        Box(modifier = Modifier.padding(end = BadgeGap)) {
            SettingsIconBadge(row.icon, row.accent)
        }
    }
    when {
        toggle != null -> SwitchPreference(
            modifier = modifier,
            title = row.title,
            summary = row.subtitle,
            checked = row.checked,
            onCheckedChange = toggle,
            startAction = startAction,
        )
        onClick != null -> ArrowPreference(
            modifier = modifier,
            title = row.title,
            summary = row.subtitle,
            onClick = onClick,
            startAction = startAction,
            endActions = {
                if (row.value != null) MiuixSettingsValue(row.value, row.valueDot)
            },
        )
        else -> BasicComponent(
            modifier = modifier,
            title = row.title,
            summary = row.subtitle,
            startAction = startAction,
            endActions = {
                if (row.value != null) MiuixSettingsValue(row.value, row.valueDot)
            },
        )
    }
}

@Composable
internal fun MiuixSettingsDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier = modifier)
}

@Composable
internal fun MiuixSettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String?,
    icon: ImageVector?,
    enabled: Boolean,
) {
    SwitchPreference(
        title = title,
        summary = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        startAction = miuixSettingsIconAction(icon, enabled),
    )
}

@Composable
internal fun MiuixSettingsMenuRow(
    title: String,
    value: String?,
    onClick: () -> Unit,
    subtitle: String?,
    icon: ImageVector?,
    badge: String?,
) {
    ArrowPreference(
        title = title,
        summary = subtitle,
        onClick = onClick,
        startAction = miuixSettingsIconAction(icon),
        endActions = {
            if (!badge.isNullOrEmpty()) {
                Text(
                    text = badge,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .background(MiuixTheme.colorScheme.surfaceVariant, RoundedCornerShape(percent = 50))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (!value.isNullOrEmpty()) {
                Spacer(Modifier.width(6.dp))
                MiuixSettingsValue(value, dot = false)
            }
        },
    )
}

@Composable
internal fun <T> MiuixSettingsPickerRow(
    title: String,
    selectedLabel: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    subtitle: String?,
    icon: ImageVector?,
) {
    val items = options.map { it.second }
    val selectedIndex = options.indexOfFirst { it.second == selectedLabel }.coerceAtLeast(0)
    if (LocalMiuixSettingsHost.current) {
        OverlayDropdownPreference(
            title = title,
            summary = subtitle,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index -> onSelect(options[index].first) },
            startAction = miuixSettingsIconAction(icon),
        )
    } else {
        // Same anchored Miuix dropdown for Material containers and nested dialogs; no Scaffold or
        // centered WindowDialog is needed for a straightforward single-choice setting.
        WindowDropdownPreference(
            title = title,
            summary = subtitle,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index -> onSelect(options[index].first) },
            startAction = miuixSettingsIconAction(icon),
        )
    }
}

@Composable
internal fun MiuixSettingsValueRow(title: String, value: String, icon: ImageVector?) {
    BasicComponent(
        title = title,
        startAction = miuixSettingsIconAction(icon),
        endActions = {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.End,
            )
        },
    )
}

@Composable
internal fun MiuixSettingsSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = RowInset, vertical = RowVerticalInset),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.main,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = MiuixTheme.textStyles.body2,
                fontFamily = FontFamily.Monospace,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
        )
    }
}

@Composable
internal fun MiuixSettingsDangerRow(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector?,
    enabled: Boolean,
) {
    val color = if (enabled) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.error.copy(alpha = 0.38f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = RowInset, vertical = RowVerticalInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MiuixTheme.textStyles.main, color = color)
    }
}

@Composable
private fun MiuixSettingsValue(value: String, dot: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (dot) {
            Box(Modifier.size(8.dp).background(MiuixTheme.colorScheme.onSurfaceVariantActions, CircleShape))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp),
        )
    }
}

private fun miuixSettingsIconAction(
    icon: ImageVector?,
    enabled: Boolean = true,
): (@Composable () -> Unit)? = icon?.let { imageVector ->
    {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            modifier = Modifier.padding(end = BadgeGap).size(20.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}
