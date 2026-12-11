package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Context-menu entry (mirrors the Label/Button entries of the original ContextMenus; destructive uses the error color). */
data class ContextMenuItem(
    val title: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Generic long-press context menu (mirrors the KMReader ContextMenus, presented as a centered dialog). */
@Composable
fun ContextMenuSheet(
    items: List<ContextMenuItem>,
    onDismiss: () -> Unit,
) {
    AppModalDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            items.forEach { item ->
                val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
                val tint = when {
                    item.destructive && miuix -> MiuixTheme.colorScheme.error
                    item.destructive -> MaterialTheme.colorScheme.error
                    miuix -> MiuixTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = item.enabled) {
                            item.onClick()
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (miuix) {
                        MiuixIcon(item.icon, contentDescription = null, tint = tint)
                        Spacer(Modifier.width(16.dp))
                        MiuixText(item.title, color = tint, style = MiuixTheme.textStyles.main)
                    } else {
                        Icon(item.icon, contentDescription = null, tint = tint)
                        Spacer(Modifier.width(16.dp))
                        Text(item.title, color = tint)
                    }
                }
            }
        }
    }
}

// Every action callback is nullable: null = this page does not support the action, so the
// menu entry is not rendered (no dead "nothing happens" items).

/** Series context menu (mirrors SeriesContextMenu). */
@Composable
fun seriesContextMenuItems(
    pinned: Boolean,
    hasStarted: Boolean,
    completed: Boolean,
    downloaded: Boolean,
    onTogglePin: (() -> Unit)? = null,
    onMarkRead: (() -> Unit)? = null,
    onMarkUnread: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onAddToCollection: (() -> Unit)? = null,
    onAddToReadList: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onAnalyze: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onKomfIdentify: (() -> Unit)? = null,
    onKomfMatch: (() -> Unit)? = null,
    onKomfReset: (() -> Unit)? = null,
    onRefreshCover: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
): List<ContextMenuItem> = buildList {
    onTogglePin?.let {
        add(
            ContextMenuItem(
                stringResource(if (pinned) R.string.menu_unpin else R.string.menu_pin),
                Icons.Outlined.PushPin,
                onClick = it,
            )
        )
    }
    if (!completed) {
        onMarkRead?.let { add(ContextMenuItem(stringResource(R.string.menu_mark_read), Icons.Outlined.CheckCircle, onClick = it)) }
    }
    if (hasStarted) {
        onMarkUnread?.let { add(ContextMenuItem(stringResource(R.string.menu_mark_unread), Icons.Outlined.RadioButtonUnchecked, onClick = it)) }
    }
    onDownload?.let {
        add(
            ContextMenuItem(
                stringResource(if (downloaded) R.string.menu_remove_download else R.string.common_download),
                Icons.Outlined.Download,
                onClick = it,
            )
        )
    }
    onAddToCollection?.let { add(ContextMenuItem(stringResource(R.string.menu_add_to_collection), Icons.Outlined.CollectionsBookmark, onClick = it)) }
    onAddToReadList?.let { add(ContextMenuItem(stringResource(R.string.menu_add_to_read_list), Icons.Outlined.PlaylistAdd, onClick = it)) }
    onEdit?.let { add(ContextMenuItem(stringResource(R.string.menu_edit_metadata), Icons.Outlined.Edit, onClick = it)) }
    onAnalyze?.let { add(ContextMenuItem(stringResource(R.string.menu_analyze), Icons.Outlined.Analytics, onClick = it)) }
    onRefresh?.let { add(ContextMenuItem(stringResource(R.string.menu_refresh_metadata), Icons.Outlined.Refresh, onClick = it)) }
    onKomfIdentify?.let { add(ContextMenuItem(stringResource(R.string.komf_identify_menu), Icons.Outlined.AutoAwesome, onClick = it)) }
    onKomfMatch?.let { add(ContextMenuItem(stringResource(R.string.komf_match), Icons.Outlined.Sync, onClick = it)) }
    onKomfReset?.let { add(ContextMenuItem(stringResource(R.string.komf_reset), Icons.Outlined.RestartAlt, destructive = true, onClick = it)) }
    onRefreshCover?.let { add(ContextMenuItem(stringResource(R.string.common_refresh_cover), Icons.Outlined.Image, onClick = it)) }
    onShare?.let { add(ContextMenuItem(stringResource(R.string.common_share), Icons.Outlined.Share, onClick = it)) }
    onDelete?.let { add(ContextMenuItem(stringResource(R.string.common_delete), Icons.Outlined.Delete, destructive = true, onClick = it)) }
}

/** Book context menu (mirrors BookContextMenu; "Go to Series" is the original series-navigation entry). */
@Composable
fun bookContextMenuItems(
    hasStarted: Boolean,
    completed: Boolean,
    downloaded: Boolean,
    /** One-shot: hides "Go to Series" (mirrors iOS BookContextMenu: showSeriesNavigation && !oneshot). */
    oneshot: Boolean = false,
    onOpenSeries: (() -> Unit)? = null,
    onRead: (() -> Unit)? = null,
    onReadIncognito: (() -> Unit)? = null,
    onOpenDetails: (() -> Unit)? = null,
    onMarkRead: (() -> Unit)? = null,
    onMarkUnread: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onAddToReadList: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onAnalyze: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onRefreshCover: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
): List<ContextMenuItem> = buildList {
    // read actions first (mirrors BookContextMenu ControlGroup: read / peek / series)
    onRead?.let { add(ContextMenuItem(stringResource(R.string.menu_read), Icons.AutoMirrored.Outlined.MenuBook, onClick = it)) }
    onReadIncognito?.let { add(ContextMenuItem(stringResource(R.string.menu_read_incognito), Icons.Outlined.Visibility, onClick = it)) }
    onOpenDetails?.let { add(ContextMenuItem(stringResource(R.string.menu_view_details), Icons.Outlined.Info, onClick = it)) }
    if (!oneshot) {
        onOpenSeries?.let { add(ContextMenuItem(stringResource(R.string.menu_open_series), Icons.Outlined.AutoStories, onClick = it)) }
    }
    if (!completed) {
        onMarkRead?.let { add(ContextMenuItem(stringResource(R.string.menu_mark_read), Icons.Outlined.CheckCircle, onClick = it)) }
    }
    if (hasStarted) {
        onMarkUnread?.let { add(ContextMenuItem(stringResource(R.string.menu_mark_unread), Icons.Outlined.RadioButtonUnchecked, onClick = it)) }
    }
    onDownload?.let {
        add(
            ContextMenuItem(
                stringResource(if (downloaded) R.string.menu_remove_download else R.string.common_download),
                Icons.Outlined.Download,
                onClick = it,
            )
        )
    }
    onAddToReadList?.let { add(ContextMenuItem(stringResource(R.string.menu_add_to_read_list), Icons.Outlined.PlaylistAdd, onClick = it)) }
    onEdit?.let { add(ContextMenuItem(stringResource(R.string.menu_edit_metadata), Icons.Outlined.Edit, onClick = it)) }
    onAnalyze?.let { add(ContextMenuItem(stringResource(R.string.menu_analyze), Icons.Outlined.Analytics, onClick = it)) }
    onRefresh?.let { add(ContextMenuItem(stringResource(R.string.menu_refresh_metadata), Icons.Outlined.Refresh, onClick = it)) }
    onRefreshCover?.let { add(ContextMenuItem(stringResource(R.string.common_refresh_cover), Icons.Outlined.Image, onClick = it)) }
    onShare?.let { add(ContextMenuItem(stringResource(R.string.common_share), Icons.Outlined.Share, onClick = it)) }
    onDelete?.let { add(ContextMenuItem(stringResource(R.string.common_delete), Icons.Outlined.Delete, destructive = true, onClick = it)) }
}

/** Collection context menu (mirrors CollectionContextMenu). */
@Composable
fun collectionContextMenuItems(
    pinned: Boolean,
    onTogglePin: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onRefreshCover: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
): List<ContextMenuItem> = buildList {
    onTogglePin?.let {
        add(
            ContextMenuItem(
                stringResource(if (pinned) R.string.menu_unpin else R.string.menu_pin),
                Icons.Outlined.PushPin,
                onClick = it,
            )
        )
    }
    onEdit?.let { add(ContextMenuItem(stringResource(R.string.common_edit), Icons.Outlined.Edit, onClick = it)) }
    onRefreshCover?.let { add(ContextMenuItem(stringResource(R.string.common_refresh_cover), Icons.Outlined.Image, onClick = it)) }
    onDelete?.let { add(ContextMenuItem(stringResource(R.string.menu_delete_collection), Icons.Outlined.Delete, destructive = true, onClick = it)) }
}

/** Read-list context menu (mirrors ReadListContextMenu). */
@Composable
fun readListContextMenuItems(
    pinned: Boolean,
    onTogglePin: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onRefreshCover: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
): List<ContextMenuItem> = buildList {
    onTogglePin?.let {
        add(
            ContextMenuItem(
                stringResource(if (pinned) R.string.menu_unpin else R.string.menu_pin),
                Icons.Outlined.PushPin,
                onClick = it,
            )
        )
    }
    onEdit?.let { add(ContextMenuItem(stringResource(R.string.common_edit), Icons.Outlined.Edit, onClick = it)) }
    onRefreshCover?.let { add(ContextMenuItem(stringResource(R.string.common_refresh_cover), Icons.Outlined.Image, onClick = it)) }
    onShare?.let { add(ContextMenuItem(stringResource(R.string.common_share), Icons.Outlined.Share, onClick = it)) }
    onDelete?.let { add(ContextMenuItem(stringResource(R.string.menu_delete_readlist), Icons.Outlined.Delete, destructive = true, onClick = it)) }
}

/**
 * The single capability set behind every card context menu.
 *
 * Screens only report their session (local / admin / Komf); deciding which entries a menu may offer
 * belongs here, not in each tab. This is what keeps the dashboard, library, search, series detail
 * and read list detail menus identical instead of drifting one flag at a time.
 */
data class CardMenuCapabilities(
    val isLocal: Boolean = false,
    val isAdmin: Boolean = false,
    val komfAvailable: Boolean = false,
    /** UserDto id of the signed-in account, for owner-based kmrs smart-list writes. */
    val userId: String? = null,
) {
    /** A local catalog belongs to the device's user: list membership needs no server role. */
    val canManageLists: Boolean get() = isAdmin || isLocal
    /**
     * Who may rename/delete a list entry, matching the server's write rules:
     * - collections and read lists: admin only (Komga's "manager" role);
     * - smart lists: owner or admin. Visibility/sharing only grants read access
     *   (kmrs `require_owner_or_admin`), so a sharee must not get an edit action.
     * On My Device has no roles: the catalog belongs to whoever holds the device.
     */
    fun canManageListEntry(kind: ListEntryMenuKind, ownerId: String? = null): Boolean {
        if (isLocal) return true
        return if (kind == ListEntryMenuKind.SmartList) {
            isAdmin || (userId != null && ownerId != null && ownerId == userId)
        } else {
            isAdmin
        }
    }
    /** Metadata editing works on the device's own files as well as with an admin server role. */
    val canEditMetadata: Boolean get() = isAdmin || isLocal
    /** Re-reading metadata is a local rescan on the device, a server refresh otherwise. */
    val canRefreshMetadata: Boolean get() = isAdmin || isLocal
    /** Analysis is a server-side job: On My Device has no analyzer to call. */
    val canAnalyze: Boolean get() = isAdmin && !isLocal
    /** On My Device already holds every file, so a download entry would be a dead action. */
    val canDownload: Boolean get() = !isLocal
    val canDelete: Boolean get() = isAdmin && !isLocal
    val canKomf: Boolean get() = komfAvailable && !isLocal
}

/** Screen-specific action wiring for a series card menu; capability gating happens in [seriesCardMenuItems]. */
data class SeriesCardMenuActions(
    val onMarkRead: (() -> Unit)? = null,
    val onMarkUnread: (() -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onAddToCollection: (() -> Unit)? = null,
    val onAddToReadList: (() -> Unit)? = null,
    val onEdit: (() -> Unit)? = null,
    val onAnalyze: (() -> Unit)? = null,
    val onRefresh: (() -> Unit)? = null,
    val onKomfIdentify: (() -> Unit)? = null,
    val onKomfMatch: (() -> Unit)? = null,
    val onKomfReset: (() -> Unit)? = null,
    val onRefreshCover: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
    val onTogglePin: (() -> Unit)? = null,
)

/** Screen-specific action wiring for a book card menu; capability gating happens in [bookCardMenuItems]. */
data class BookCardMenuActions(
    val onOpenSeries: (() -> Unit)? = null,
    val onRead: (() -> Unit)? = null,
    val onReadIncognito: (() -> Unit)? = null,
    val onOpenDetails: (() -> Unit)? = null,
    val onMarkRead: (() -> Unit)? = null,
    val onMarkUnread: (() -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onAddToReadList: (() -> Unit)? = null,
    val onEdit: (() -> Unit)? = null,
    val onAnalyze: (() -> Unit)? = null,
    val onRefresh: (() -> Unit)? = null,
    val onRefreshCover: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
)

/** Series card menu for any tab: one capability check, no per-screen flag juggling. */
@Composable
fun seriesCardMenuItems(
    capabilities: CardMenuCapabilities,
    hasStarted: Boolean,
    completed: Boolean,
    actions: SeriesCardMenuActions,
    pinned: Boolean = false,
    downloaded: Boolean = false,
): List<ContextMenuItem> = seriesContextMenuItems(
    pinned = pinned,
    hasStarted = hasStarted,
    completed = completed,
    downloaded = downloaded,
    onTogglePin = actions.onTogglePin,
    onMarkRead = actions.onMarkRead,
    onMarkUnread = actions.onMarkUnread,
    onDownload = actions.onDownload.takeIf { capabilities.canDownload },
    onAddToCollection = actions.onAddToCollection.takeIf { capabilities.canManageLists },
    onAddToReadList = actions.onAddToReadList.takeIf { capabilities.canManageLists },
    onEdit = actions.onEdit.takeIf { capabilities.canEditMetadata },
    onAnalyze = actions.onAnalyze.takeIf { capabilities.canAnalyze },
    onRefresh = actions.onRefresh.takeIf { capabilities.canRefreshMetadata },
    onKomfIdentify = actions.onKomfIdentify.takeIf { capabilities.canKomf },
    onKomfMatch = actions.onKomfMatch.takeIf { capabilities.canKomf },
    onKomfReset = actions.onKomfReset.takeIf { capabilities.canKomf },
    onRefreshCover = actions.onRefreshCover,
    onShare = actions.onShare.takeIf { !capabilities.isLocal },
    onDelete = actions.onDelete.takeIf { capabilities.canDelete },
)

/** Book card menu for any tab, with the same capability rules as [seriesCardMenuItems]. */
@Composable
fun bookCardMenuItems(
    capabilities: CardMenuCapabilities,
    hasStarted: Boolean,
    completed: Boolean,
    actions: BookCardMenuActions,
    oneshot: Boolean = false,
    downloaded: Boolean = false,
): List<ContextMenuItem> = bookContextMenuItems(
    hasStarted = hasStarted,
    completed = completed,
    downloaded = downloaded,
    oneshot = oneshot,
    onOpenSeries = actions.onOpenSeries,
    onRead = actions.onRead,
    onReadIncognito = actions.onReadIncognito,
    onOpenDetails = actions.onOpenDetails,
    onMarkRead = actions.onMarkRead,
    onMarkUnread = actions.onMarkUnread,
    onDownload = actions.onDownload.takeIf { capabilities.canDownload },
    onAddToReadList = actions.onAddToReadList.takeIf { capabilities.canManageLists },
    onEdit = actions.onEdit.takeIf { capabilities.canEditMetadata },
    onAnalyze = actions.onAnalyze.takeIf { capabilities.canAnalyze },
    onRefresh = actions.onRefresh.takeIf { capabilities.canRefreshMetadata },
    onRefreshCover = actions.onRefreshCover,
    onShare = actions.onShare.takeIf { !capabilities.isLocal },
    onDelete = actions.onDelete.takeIf { capabilities.canDelete },
)

/** The three kinds of list-entry cards drawn by the lists and search tabs. */
enum class ListEntryMenuKind { Collection, ReadList, SmartList }

/** Screen-specific action wiring for a list-entry card menu. */
data class ListEntryMenuActions(
    val onTogglePin: (() -> Unit)? = null,
    val onEdit: (() -> Unit)? = null,
    val onRefreshCover: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
)

/** List-entry card menu, shared by the lists tab and the search tab. */
@Composable
fun listEntryCardMenuItems(
    kind: ListEntryMenuKind,
    capabilities: CardMenuCapabilities,
    pinned: Boolean,
    actions: ListEntryMenuActions,
    /** Smart-list owner id; the shared builder decides whether this account may manage it. */
    ownerId: String? = null,
): List<ContextMenuItem> {
    val manageable = capabilities.canManageListEntry(kind, ownerId)
    val edit = actions.onEdit.takeIf { manageable }
    val cover = actions.onRefreshCover
    val share = actions.onShare.takeIf { !capabilities.isLocal }
    val delete = actions.onDelete.takeIf { manageable }
    return when (kind) {
        ListEntryMenuKind.Collection -> collectionContextMenuItems(
            pinned = pinned,
            onTogglePin = actions.onTogglePin,
            onEdit = edit,
            onRefreshCover = cover,
            onDelete = delete,
        )
        ListEntryMenuKind.ReadList -> readListContextMenuItems(
            pinned = pinned,
            onTogglePin = actions.onTogglePin,
            onEdit = edit,
            onRefreshCover = cover,
            onShare = share,
            onDelete = delete,
        )
        ListEntryMenuKind.SmartList -> smartListContextMenuItems(
            pinned = pinned,
            onTogglePin = actions.onTogglePin,
            onEdit = edit,
            onRefreshCover = cover,
            onDelete = delete,
        )
    }
}

/** Smart-list context menu (mirrors SmartListContextMenu). */
@Composable
fun smartListContextMenuItems(
    pinned: Boolean,
    onTogglePin: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onRefreshCover: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
): List<ContextMenuItem> = buildList {
    onTogglePin?.let {
        add(
            ContextMenuItem(
                stringResource(if (pinned) R.string.menu_unpin else R.string.menu_pin),
                Icons.Outlined.PushPin,
                onClick = it,
            )
        )
    }
    onEdit?.let { add(ContextMenuItem(stringResource(R.string.common_edit), Icons.Outlined.Edit, onClick = it)) }
    onRefreshCover?.let { add(ContextMenuItem(stringResource(R.string.common_refresh_cover), Icons.Outlined.Image, onClick = it)) }
    onDelete?.let { add(ContextMenuItem(stringResource(R.string.menu_delete_smartlist), Icons.Outlined.Delete, destructive = true, onClick = it)) }
}
