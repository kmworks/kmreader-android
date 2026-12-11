package com.kmworks.kmreader.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.DashboardCardKind
import com.kmworks.kmreader.data.DashboardSectionSetting
import com.kmworks.kmreader.data.ReadListsInProgressSectionId
import com.kmworks.kmreader.ui.components.isPhoneWindow
import com.kmworks.kmreader.ui.settings.settingsBackIcon
import com.kmworks.kmreader.ui.settings.SettingsDangerRow
import com.kmworks.kmreader.ui.settings.SettingsRowDivider
import com.kmworks.kmreader.ui.settings.SettingsSection
import com.kmworks.kmreader.ui.settings.SettingsSwitchRow
import com.kmworks.kmreader.ui.settings.SettingsScaffold
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppSwitch
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * Dashboard customization (aligned with iOS SettingsDashboardView):
 * option switches + section drag reordering (iOS List .onMove) + section visibility switches,
 * all persisted to AppSettingsStore.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDashboardScreen(
    onBack: () -> Unit,
    viewModel: SettingsDashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val readListContinuation by viewModel.readListContinuation.collectAsStateWithLifecycle()
    val visibleSections = state.visibleSections
    val hiddenSections = state.hiddenSections

    // Local order for drag reordering: follows the persisted state when idle, is gesture-driven
    // while dragging, and is committed once on release
    val sectionsById = remember(visibleSections) { visibleSections.associateBy { it.id } }
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragStartIndex by remember { mutableIntStateOf(0) }
    var dragAccumPx by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(visibleSections) {
        if (draggingId == null) dragOrder = null
    }
    val orderedIds = dragOrder ?: visibleSections.map { it.id }
    val orderedSettings = orderedIds.mapNotNull { sectionsById[it] }
    var showResetConfirm by remember { mutableStateOf(false) }
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix

    SettingsScaffold(
        title = stringResource(R.string.dashboard_title),
        onBack = onBack,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                SettingsSection(
                    title = stringResource(R.string.dashboard_settings_options),
                    footer = stringResource(R.string.dashboard_settings_scope_note),
                ) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.dashboard_card_kind_menu),
                        subtitle = stringResource(R.string.dashboard_card_kind_menu_caption),
                        checked = state.cardKindMenu,
                        onCheckedChange = viewModel::setCardKindMenu,
                    )
                    SettingsRowDivider()
                    // Read-list continuation: records the read list being read, continues it in list order
                    // from any entry point, and shows it in the read lists section (mirrors the original
                    // readListContinuationEnabled toggle, which also inserts/removes that section)
                    SettingsSwitchRow(
                        title = stringResource(R.string.dashboard_readlist_continuation),
                        subtitle = stringResource(R.string.dashboard_readlist_continuation_caption),
                        checked = readListContinuation,
                        onCheckedChange = viewModel::setContinuation,
                    )
                }
            }

            item {
                SettingsSection(
                    title = stringResource(R.string.dashboard_settings_sections),
                    footer = stringResource(R.string.dashboard_settings_reorder_hint),
                ) {
                    orderedSettings.forEachIndexed { index, setting ->
                        if (index > 0) SettingsRowDivider()
                        val isDragging = draggingId == setting.id
                        val currentIndex = orderedIds.indexOf(setting.id)
                        val dragTranslation = if (isDragging && rowHeightPx > 0f) {
                            dragAccumPx - (currentIndex - dragStartIndex) * rowHeightPx
                        } else {
                            0f
                        }
                        SectionSettingRow(
                            setting = setting,
                            effectiveKind = state.overrides[setting.id] ?: setting.defaultKind,
                            isCustom = state.overrides.containsKey(setting.id),
                            dragging = isDragging,
                            modifier = Modifier
                                .zIndex(if (isDragging) 1f else 0f)
                                .onGloballyPositioned { coordinates ->
                                    if (rowHeightPx == 0f) rowHeightPx = coordinates.size.height.toFloat()
                                }
                                .graphicsLayer {
                                    translationY = dragTranslation
                                    val scale = if (isDragging) 1.02f else 1f
                                    scaleX = scale
                                    scaleY = scale
                                    shadowElevation = if (isDragging) 12.dp.toPx() else 0f
                                }
                                .background(
                                    if (miuix) {
                                        if (isDragging) MiuixTheme.colorScheme.secondaryContainer else MiuixTheme.colorScheme.background
                                    } else if (isDragging) {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                ),
                            onDragStart = {
                                draggingId = setting.id
                                dragStartIndex = currentIndex
                                dragAccumPx = 0f
                            },
                            onDrag = { dy ->
                                if (rowHeightPx > 0f) {
                                    dragAccumPx += dy
                                    val list = (dragOrder ?: visibleSections.map { it.id }).toMutableList()
                                    val from = list.indexOf(setting.id)
                                    val target = (dragStartIndex + (dragAccumPx / rowHeightPx).roundToInt())
                                        .coerceIn(0, list.lastIndex)
                                    if (from >= 0 && target != from) {
                                        list.add(target, list.removeAt(from))
                                        dragOrder = list
                                    }
                                }
                            },
                            onDragEnd = {
                                dragOrder?.let(viewModel::setOrder)
                                draggingId = null
                                dragAccumPx = 0f
                            },
                            onToggle = { viewModel.setVisible(setting.id, false) },
                        )
                    }
                }
            }

            if (hiddenSections.isNotEmpty()) {
                item {
                    SettingsSection(title = stringResource(R.string.dashboard_settings_hidden_sections)) {
                        hiddenSections.forEachIndexed { index, setting ->
                            if (index > 0) SettingsRowDivider()
                            HiddenSectionRow(
                                setting = setting,
                                onShow = { viewModel.setVisible(setting.id, true) },
                            )
                        }
                    }
                }
            }

            item {
                SettingsSection {
                    SettingsDangerRow(
                        text = stringResource(R.string.dashboard_reset_default),
                        icon = Icons.Filled.Restore,
                        onClick = { showResetConfirm = true },
                    )
                }
            }
        }
    }

    if (showResetConfirm) {
        if (miuix) {
            AppModalDialog(onDismissRequest = { showResetConfirm = false }) {
                Column(modifier = Modifier.padding(bottom = 20.dp)) {
                    MiuixPanelHeader(
                        title = stringResource(R.string.dashboard_reset_default),
                        onDismiss = { showResetConfirm = false },
                    )
                    MiuixText(
                        stringResource(R.string.dashboard_reset_confirm),
                        style = MiuixTheme.textStyles.body1,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppSecondaryButton(
                            text = stringResource(R.string.common_cancel),
                            onClick = { showResetConfirm = false },
                            modifier = Modifier.weight(1f),
                        )
                        AppPrimaryButton(
                            text = stringResource(R.string.dashboard_reset_default),
                            onClick = {
                                showResetConfirm = false
                                viewModel.reset()
                            },
                            destructive = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            return
        }
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.dashboard_reset_default)) },
            text = { Text(stringResource(R.string.dashboard_reset_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        viewModel.reset()
                    },
                ) {
                    Text(
                        stringResource(R.string.dashboard_reset_default),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/** A visible-section row: icon + name + effective card kind + visibility switch + drag handle (long-press to drag). */
@Composable
private fun SectionSettingRow(
    setting: DashboardSectionSetting,
    effectiveKind: DashboardCardKind,
    isCustom: Boolean,
    dragging: Boolean,
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onToggle: () -> Unit,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Section icon (aligned with the row-leading section.icon in iOS SettingsDashboardView)
        if (miuix) {
            MiuixIcon(
                imageVector = setting.icon(),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.width(24.dp).size(20.dp),
            )
        } else {
            Icon(
                imageVector = setting.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(24.dp).size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            // Phone windows default every non-horizontal section to medium cards (see DashboardSectionRow)
            val defaultKind = if (isPhoneWindow() && setting.defaultKind != DashboardCardKind.Horizontal) {
                DashboardCardKind.Medium
            } else {
                setting.defaultKind
            }
            val defaultKindLabel = stringResource(dashboardCardKindLabelRes(defaultKind))
            val sectionTitle = dashboardSectionTitleRes(setting.id)?.let { stringResource(it) } ?: setting.title
            val kindSummary = if (!isCustom) {
                stringResource(R.string.dashboard_kind_default_line, defaultKindLabel)
            } else {
                stringResource(
                    R.string.dashboard_kind_custom_line,
                    stringResource(dashboardCardKindLabelRes(effectiveKind)),
                )
            }
            if (miuix) {
                MiuixText(sectionTitle, style = MiuixTheme.textStyles.body1)
                MiuixText(
                    kindSummary,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                Text(sectionTitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    kindSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AppSwitch(checked = true, onCheckedChange = { onToggle() })
        val dragDescription = if (dragging) {
            stringResource(R.string.dashboard_drag_dragging)
        } else {
            stringResource(R.string.dashboard_drag_hint)
        }
        val dragModifier = Modifier
            .padding(start = 8.dp)
            // A stable key, not the section id: after a swap this position shows another section, and
            // an id-keyed pointerInput would cancel the gesture in the middle of the drag.
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDragStart()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.y)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                )
            }
        if (miuix) {
            MiuixIcon(
                Icons.Filled.DragHandle,
                contentDescription = dragDescription,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = dragModifier,
            )
        } else {
            Icon(
                Icons.Filled.DragHandle,
                contentDescription = dragDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = dragModifier,
            )
        }
    }
}

/** A hidden-section row: icon + name + re-add button. */
@Composable
private fun HiddenSectionRow(
    setting: DashboardSectionSetting,
    onShow: () -> Unit,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (miuix) {
            MiuixIcon(
                imageVector = setting.icon(),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.width(24.dp).size(20.dp),
            )
        } else {
            Icon(
                imageVector = setting.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.width(24.dp).size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val title = dashboardSectionTitleRes(setting.id)?.let { stringResource(it) } ?: setting.title
            if (miuix) {
                MiuixText(
                    title,
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                MiuixText(
                    stringResource(R.string.dashboard_hidden_badge),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = stringResource(R.string.dashboard_hidden_badge),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (miuix) {
            MiuixIconButton(onClick = onShow) {
                MiuixIcon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.dashboard_show_section),
                    tint = MiuixTheme.colorScheme.primary,
                )
            }
        } else {
            IconButton(onClick = onShow) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.dashboard_show_section),
                    tint = Color(0xFF43A047),
                )
            }
        }
    }
}

/** Row-leading section icon (aligned with the semantic mapping of iOS DashboardSection.icon). */
private fun DashboardSectionSetting.icon(): ImageVector = when (id) {
    ReadListsInProgressSectionId -> Icons.AutoMirrored.Filled.PlaylistPlay
    "keepReading" -> Icons.AutoMirrored.Filled.MenuBook
    "onDeck" -> Icons.Outlined.Schedule
    "recentlyReleasedBooks" -> Icons.Outlined.NewReleases
    "recentlyAddedBooks" -> Icons.Outlined.LibraryAdd
    "recentlyAddedSeries" -> Icons.Outlined.Collections
    "recentlyUpdatedSeries" -> Icons.Outlined.Update
    "recentlyReadBooks" -> Icons.Outlined.History
    else -> Icons.Outlined.Dashboard
}
