package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.BatchOperationState
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One batch action shown in [SelectionToolbar]. */
private class SelectionAction(
    val icon: ImageVector,
    val label: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Selection action bar: select all / batch actions / done.
 *
 * It belongs in the `bottomBar` slot of the page [androidx.compose.material3.Scaffold] (or any slot
 * pinned to the bottom edge) rather than inside the scrolling content: a long book list scrolls the
 * inline row away, and the user then has to scroll all the way back to the top to act on the
 * selection they just made. Pinned here, the count and every batch action stay reachable no matter
 * how far the list has been scrolled.
 *
 * The bar paints under the navigation bar strip (edge-to-edge) and keeps its own controls above it,
 * so it reads as part of the page instead of a floating strip. On compact widths the controls split
 * into two rows — count / select all / done above the batch actions — because the whole set does not
 * fit on one phone-width row, and an overflow menu would hide actions that the inline row used to
 * show in one tap.
 */
@Composable
fun SelectionToolbar(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onDownload: () -> Unit,
    onAddToReadList: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    showMarkActions: Boolean = true,
    showDownload: Boolean = true,
    showAddToReadList: Boolean = true,
    showDelete: Boolean = true,
    /** Member-removal mode: block only removal at full selection, leaving the list itself non-empty. */
    disableDeleteWhenAllSelected: Boolean = false,
    /** Lets removal surfaces say "Remove from …" without changing the other batch actions. */
    deleteLabel: String? = null,
) {
    SelectionNavOverlayEffect()
    val actionsEnabled = selectedCount > 0
    val allSelected = totalCount > 0 && selectedCount == totalCount
    val selectAllLabel = stringResource(
        if (allSelected) R.string.selection_deselect_all else R.string.selection_select_all,
    )
    val doneLabel = stringResource(R.string.common_done)
    val countText = stringResource(R.string.selection_selected_count, selectedCount, totalCount)
    val actions = buildList {
        if (showMarkActions) {
            add(SelectionAction(Icons.Outlined.CheckCircle, stringResource(R.string.menu_mark_read), onClick = onMarkRead))
            add(
                SelectionAction(
                    Icons.Outlined.RadioButtonUnchecked,
                    stringResource(R.string.menu_mark_unread),
                    onClick = onMarkUnread,
                ),
            )
        }
        if (showDownload) {
            add(SelectionAction(Icons.Outlined.Download, stringResource(R.string.common_download), onClick = onDownload))
        }
        if (showAddToReadList) {
            add(
                SelectionAction(
                    Icons.AutoMirrored.Outlined.PlaylistAdd,
                    stringResource(R.string.menu_add_to_read_list),
                    onClick = onAddToReadList,
                ),
            )
        }
        if (showDelete) {
            add(
                SelectionAction(
                    Icons.Outlined.Delete,
                    deleteLabel ?: stringResource(R.string.common_delete),
                    destructive = true,
                    enabled = !disableDeleteWhenAllSelected || !allSelected,
                    onClick = onDelete,
                ),
            )
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
            MiuixTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shadowElevation = 12.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                if (maxWidth < SelectionBarCompactWidth) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SelectionBarRowHeight)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SelectionBarButton(onDone, Icons.Filled.Close, doneLabel)
                            SelectionCountText(
                                countText,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                            )
                            SelectionBarButton(onSelectAll, Icons.Outlined.SelectAll, selectAllLabel)
                        }
                        // The batch actions sit on the bottom row so the thumb reaches them first.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            actions.forEach { action ->
                                SelectionActionIcon(
                                    action = action,
                                    enabled = actionsEnabled && action.enabled,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(SelectionBarRegularHeight)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectionBarButton(onDone, Icons.Filled.Close, doneLabel)
                        SelectionCountText(countText)
                        Spacer(Modifier.weight(1f))
                        if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                            AppTextAction(text = selectAllLabel, onClick = onSelectAll)
                        } else {
                            TextButton(onClick = onSelectAll) {
                                Icon(Icons.Outlined.SelectAll, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(selectAllLabel)
                            }
                        }
                        actions.forEach { action ->
                            SelectionActionIcon(action = action, enabled = actionsEnabled && action.enabled)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full batch-mode companion to [SelectionToolbar], mirroring iOS `SelectionActionsToolbar`.
 *
 * The list-membership label belongs to the caller because books are added to read lists while
 * series are added to collections. Komf Match and Delete Files appear only when their callbacks
 * are non-null; callers use that to hide unavailable komf integration and non-admin deletion.
 *
 * A running [operationState] replaces every action, including cancel, with determinate progress.
 * Besides matching iOS, removing the controls closes the duplicate-submission path while the
 * sequential `BatchOperationController` owns the selection. The caller can exit or retry when the
 * controller publishes its final state.
 */
@Composable
fun BatchSelectionToolbar(
    selectedCount: Int,
    totalCount: Int,
    operationState: BatchOperationState,
    addToListLabel: String,
    onSelectAll: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onAddToList: (() -> Unit)?,
    onEditMetadata: (() -> Unit)?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    /** Server-wide matches when known; the primary total remains the loaded select-all domain. */
    overallTotalCount: Long? = null,
    editMetadataLabel: String = stringResource(R.string.menu_edit_metadata),
    onKomfMatch: (() -> Unit)? = null,
    onDeleteFiles: (() -> Unit)? = null,
    /** Android already offered selected-book downloads; keep that capability alongside the iOS actions. */
    onDownload: (() -> Unit)? = null,
) {
    SelectionNavOverlayEffect()
    val allSelected = totalCount > 0 && selectedCount == totalCount
    val hasLargerOverall = overallTotalCount?.let { it > totalCount } == true
    val selectAllLabel = stringResource(
        when {
            allSelected && hasLargerOverall -> R.string.selection_deselect_loaded
            allSelected -> R.string.selection_deselect_all
            hasLargerOverall -> R.string.selection_select_loaded
            else -> R.string.selection_select_all
        },
    )
    val selectAllEnabled = totalCount > 0 && !operationState.isRunning
    val actionsEnabled = selectedCount > 0 && !operationState.isRunning
    val cancelLabel = stringResource(R.string.common_cancel)
    val countText = stringResource(
        R.string.selection_selected_count,
        selectedCount,
        if (hasLargerOverall) overallTotalCount else totalCount,
    )
    val actions = buildList {
        add(
            SelectionAction(
                Icons.Outlined.CheckCircle,
                stringResource(R.string.menu_mark_read),
                onClick = onMarkRead,
            ),
        )
        add(
            SelectionAction(
                Icons.Outlined.RadioButtonUnchecked,
                stringResource(R.string.menu_mark_unread),
                onClick = onMarkUnread,
            ),
        )
        onDownload?.let { download ->
            add(
                SelectionAction(
                    Icons.Outlined.Download,
                    stringResource(R.string.common_download),
                    onClick = download,
                ),
            )
        }
    }
    val showMoreActions = onAddToList != null || onEditMetadata != null ||
        onKomfMatch != null || onDeleteFiles != null

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
            MiuixTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shadowElevation = 12.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (operationState.isRunning) {
                BatchOperationProgress(operationState)
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    if (maxWidth < SelectionBarCompactWidth) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SelectionBarRowHeight)
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SelectionBarButton(onCancel, Icons.Filled.Close, cancelLabel)
                                SelectionCountText(
                                    countText,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center,
                                )
                                SelectionBarButton(
                                    onClick = onSelectAll,
                                    icon = Icons.Outlined.SelectAll,
                                    label = selectAllLabel,
                                    enabled = selectAllEnabled,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                actions.forEach { action ->
                                    SelectionActionIcon(
                                        action = action,
                                        enabled = actionsEnabled,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (showMoreActions) {
                                    BatchMoreActions(
                                        addToListLabel = addToListLabel,
                                        editMetadataLabel = editMetadataLabel,
                                        enabled = actionsEnabled,
                                        onAddToList = onAddToList,
                                        onEditMetadata = onEditMetadata,
                                        onKomfMatch = onKomfMatch,
                                        onDeleteFiles = onDeleteFiles,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SelectionBarRegularHeight)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SelectionBarButton(onCancel, Icons.Filled.Close, cancelLabel)
                            SelectionCountText(countText)
                            Spacer(Modifier.weight(1f))
                            if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                                AppTextAction(
                                    text = selectAllLabel,
                                    onClick = onSelectAll,
                                    enabled = selectAllEnabled,
                                )
                            } else {
                                TextButton(onClick = onSelectAll, enabled = selectAllEnabled) {
                                    Icon(Icons.Outlined.SelectAll, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(selectAllLabel)
                                }
                            }
                            actions.forEach { action ->
                                SelectionActionIcon(action = action, enabled = actionsEnabled)
                            }
                            if (showMoreActions) {
                                BatchMoreActions(
                                    addToListLabel = addToListLabel,
                                    editMetadataLabel = editMetadataLabel,
                                    enabled = actionsEnabled,
                                    onAddToList = onAddToList,
                                    onEditMetadata = onEditMetadata,
                                    onKomfMatch = onKomfMatch,
                                    onDeleteFiles = onDeleteFiles,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchMoreActions(
    addToListLabel: String,
    editMetadataLabel: String,
    enabled: Boolean,
    onAddToList: (() -> Unit)?,
    onEditMetadata: (() -> Unit)?,
    onKomfMatch: (() -> Unit)?,
    onDeleteFiles: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (!enabled) expanded = false
    }
    val moreLabel = stringResource(R.string.selection_more_actions)
    val destructiveColor = if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.error
    }

    fun runAction(action: () -> Unit) {
        expanded = false
        if (enabled) action()
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        SelectionActionIcon(
            action = SelectionAction(
                Icons.Filled.MoreHoriz,
                moreLabel,
                onClick = { expanded = true },
            ),
            enabled = enabled,
        )
        BatchAnchorMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
        ) {
            onAddToList?.let { onAdd ->
                DropdownMenuItem(
                    text = { Text(addToListLabel) },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null)
                    },
                    onClick = { runAction(onAdd) },
                    enabled = enabled,
                )
            }
            onEditMetadata?.let { onEdit ->
                DropdownMenuItem(
                    text = { Text(editMetadataLabel) },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = { runAction(onEdit) },
                    enabled = enabled,
                )
            }
            onKomfMatch?.let { onMatch ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.komf_match)) },
                    leadingIcon = { Icon(Icons.Outlined.Sync, contentDescription = null) },
                    onClick = { runAction(onMatch) },
                    enabled = enabled,
                )
            }
            onDeleteFiles?.let { onDelete ->
                HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        Text(stringResource(R.string.selection_delete_files), color = destructiveColor)
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = null,
                            tint = destructiveColor,
                        )
                    },
                    onClick = { runAction(onDelete) },
                    enabled = enabled,
                )
            }
        }
    }
}

/**
 * Material DropdownMenu owns a platform popup whose fallback above-anchor position ignores the gap
 * adjustment on some devices. This popup positions itself directly above the anchor and reserves an
 * 16dp gap from the button and screen edge, so the destructive action never sits against system UI.
 * Width/height caps keep the whole sheet inside the current window instead of clipping its rounded corners.
 */
@Composable
private fun BatchAnchorMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    val density = LocalDensity.current
    val containerSize = LocalWindowInfo.current.containerSize
    val anchorHeight = with(density) { SelectionBarRowHeight.roundToPx() }
    val edgeMarginPx = with(density) { 16.dp.roundToPx() }
    val maxMenuWidth = minOf(
        280.dp,
        with(density) { containerSize.width.toDp() - 16.dp }.coerceAtLeast(180.dp),
    )
    val maxMenuHeight = minOf(
        360.dp,
        with(density) { containerSize.height.toDp() - 32.dp }.coerceAtLeast(240.dp),
    )
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Popup(
        alignment = Alignment.BottomEnd,
        // Move left by the edge margin and up by anchor height + margin: the menu bottom now floats
        // above the button with breathing room instead of sharing the toolbar/system-navigation edge.
        offset = IntOffset(-edgeMarginPx, -(anchorHeight + edgeMarginPx)),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 180.dp, max = maxMenuWidth)
                .heightIn(max = maxMenuHeight),
            shape = if (miuix) RoundedCornerShape(16.dp) else MenuDefaults.shape,
            color = if (miuix) {
                MiuixTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            },
            tonalElevation = if (miuix) 0.dp else MenuDefaults.TonalElevation,
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun BatchOperationProgress(state: BatchOperationState) {
    val progress = if (state.totalCount > 0) {
        (state.completedCount.toFloat() / state.totalCount).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        SelectionCountText(
            stringResource(
                R.string.selection_batch_progress,
                state.completedCount,
                state.totalCount,
            ),
        )
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .height(3.dp),
        )
    }
}

@Composable
private fun SelectionNavOverlayEffect() {
    val controller = LocalNavOverlayController.current
    DisposableEffect(controller) {
        controller.selectionEntered()
        onDispose { controller.selectionExited() }
    }
}

@Composable
private fun SelectionBarButton(
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixIconButton(onClick = onClick, enabled = enabled) {
            MiuixIcon(icon, contentDescription = label)
        }
        return
    }
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = label)
    }
}

@Composable
private fun SelectionCountText(
    text: String,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text,
            modifier = modifier,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = textAlign,
        )
        return
    }
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign,
    )
}

@Composable
private fun SelectionActionIcon(
    action: SelectionAction,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixIconButton(onClick = action.onClick, enabled = enabled, modifier = modifier) {
            MiuixIcon(
                imageVector = action.icon,
                contentDescription = action.label,
                tint = if (action.destructive) {
                    MiuixTheme.colorScheme.error.copy(alpha = if (enabled) 1f else 0.38f)
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 1f else 0.38f)
                },
            )
        }
        return
    }
    IconButton(onClick = action.onClick, enabled = enabled, modifier = modifier) {
        Icon(
            imageVector = action.icon,
            contentDescription = action.label,
            // LocalContentColor already carries the disabled alpha; the error tint does not.
            tint = if (action.destructive) {
                MaterialTheme.colorScheme.error.copy(alpha = if (enabled) 1f else 0.38f)
            } else {
                LocalContentColor.current
            },
        )
    }
}

/** Row height shared by both layouts, matching the stock compact action bar. */
private val SelectionBarRowHeight = 48.dp

/** Height of the single-row layout on wide panes. */
private val SelectionBarRegularHeight = 56.dp

/**
 * Below this width the bar switches to the two-row layout. The single row needs roughly 550.dp for
 * close / count / select all plus five 48.dp actions, so phone widths cannot keep every action on one
 * row without dropping some into an overflow menu or shrinking the touch targets.
 */
private val SelectionBarCompactWidth = 600.dp
