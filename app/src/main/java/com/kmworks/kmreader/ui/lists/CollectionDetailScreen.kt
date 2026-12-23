package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RemoveCircle
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kmworks.kmreader.ui.components.CoverShadowStyle
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.glassPageContentWindowInsets
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.hasScrolled
import com.kmworks.kmreader.ui.components.glassBackdropSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.SideEffect
import com.kmworks.kmreader.data.listOrderTokenFor
import com.kmworks.kmreader.data.sortFieldsFor
import com.kmworks.kmreader.data.defaultListOrderOptions
import com.kmworks.kmreader.data.listSortFields
import com.kmworks.kmreader.data.listOptionsFor
import com.kmworks.kmreader.data.defaultUnorderedListSortField
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.batchCandidateIds
import com.kmworks.kmreader.core.data.canRemoveSelectedMembers
import com.kmworks.kmreader.core.data.selectedIdsInDisplayOrder
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.hasActiveConditions
import com.kmworks.kmreader.data.CollectionDetail
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.BrowseFilterChipFlow
import com.kmworks.kmreader.ui.components.CardMenuCapabilities
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.SeriesCardMenuActions
import com.kmworks.kmreader.ui.components.seriesCardMenuItems
import com.kmworks.kmreader.ui.util.shareText
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.deviceBrowseLayoutDefault
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.DetailTitle
import com.kmworks.kmreader.ui.components.formatDetailDate
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.PersistentBrowseOptions
import com.kmworks.kmreader.ui.components.SelectionToolbar
import com.kmworks.kmreader.ui.components.SeriesGridCard
import com.kmworks.kmreader.ui.components.subtitleText
import com.kmworks.kmreader.ui.detail.SeriesBatchEditSheet
import kotlinx.coroutines.launch

private val WideLayoutBreakpoint = 960.dp
private val HeroCoverWidth = 168.dp

private enum class CollectionSelectionMode {
    Batch,
    Members,
}

/** Collection detail page (mirrors CollectionDetailView.swift + CollectionDetailWideLayoutView.swift). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionDetailScreen(
    collection: CollectionDetail,
    onBack: () -> Unit,
    onOpenSeries: (Series) -> Unit,
    modifier: Modifier = Modifier,
    onTogglePin: () -> Unit = {},
    viewModel: CollectionDetailViewModel = hiltViewModel(),
) {
    // Real data: resolves the collection DTO and fetches its series; falls back to
    // sample data without a session/registration
    val state by viewModel.uiState.collectAsState()
    // One capability set for every card menu on this page; the shared builders own the gating.
    val cardCapabilities = CardMenuCapabilities(
        isLocal = state.isLocal,
        isAdmin = state.isAdmin,
        komfAvailable = state.komfAvailable,
    )
    val collections by viewModel.collections.collectAsState()
    val batchState by viewModel.batchState.collectAsState()
    val offline by viewModel.offline.collectAsState()
    val downloadUnreadRunning by viewModel.downloadUnreadRunning.collectAsState()
    LaunchedEffect(collection.id) { viewModel.load(collection.id) }
    val displayCollection = collection.copy(
        name = state.name ?: collection.name,
        ordered = state.ordered ?: collection.ordered,
    )
    val sourceSeries = state.series ?: emptyList()
    val (layout, setLayout) = rememberPersistentBrowseLayout(
        "collectionDetail",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    val options by viewModel.options.collectAsState()
    // A standing catalogue choice: restoring it goes through the same setter as the filter panel.
    PersistentBrowseOptions(BrowseOptionsScope.CollectionDetail, options, viewModel::setOptions)
    // The sort this page can actually show: an unordered collection has no sequence, so a list-order
    // choice (the scope default, or one an older build stored) reads as title order here and in the
    // panel. The ViewModel narrows its own copy the same way before it queries; this keeps the first
    // frame -- chip, panel, drag handles -- in step with it.
    val pageOptions = listOptionsFor(BrowseContentType.Series, options, displayCollection.ordered)
    var optionsOpen by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf<CollectionSelectionMode?>(null) }
    // Drag ordering belongs to member management, and to the list layout: a grid cell has no single
    // vertical axis to drag along, so the handle is only offered where the order is a column.
    var activeScrollState by remember { mutableStateOf<ScrollState?>(null) }
    val reorderScope = rememberCoroutineScope()
    val memberReorder = remember {
        MemberReorderState(
            onCommit = { original, reordered -> viewModel.reorderSeries(reordered, original) },
            scope = reorderScope,
            onAutoScroll = { delta -> activeScrollState?.dispatchRawDelta(delta) ?: 0f },
        )
    }
    // Same declaration as Komga: an unordered collection is sorted by title, so dragging it would
    // not stick. Enable Ordered in Edit to arrange it manually.
    val density = LocalDensity.current
    val windowInfo = LocalWindowInfo.current
    // The edge is the *screen's* edge, not a container's: that is where the user drags to, and it
    // does not depend on any container reporting its window coordinates correctly.
    LaunchedEffect(memberReorder, windowInfo) {
        memberReorder.edgeThresholdPx = with(density) { 88.dp.toPx() }
        memberReorder.updateViewport(top = 0f, bottom = windowInfo.containerSize.height.toFloat())
    }
    // Settle back into the slot on release: the row keeps its elevation while it animates down, so
    // letting go does not look like the row jumped.
    LaunchedEffect(memberReorder.settling) {
        if (!memberReorder.settling) return@LaunchedEffect
        animate(
            initialValue = memberReorder.displayOffsetY,
            targetValue = 0f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        ) { value, _ -> memberReorder.settle(value) }
        memberReorder.finishSettle()
    }
    // A drag commits the *visible* order as the manual one, so it is only sound while the view is the
    // membership order itself: the list's own sequence, ascending. Sorted by a field (or reversed) a
    // release would write an order the user never arranged -- projectMemberOrder resolves slots against
    // the untouched membership, which only describes the gesture when the display order is that order.
    val listOrderSort = pageOptions.sortField == listOrderTokenFor(BrowseContentType.Series) &&
        pageOptions.sortAscending
    val reordering = selectionMode == CollectionSelectionMode.Members && layout == BrowseLayout.List &&
        displayCollection.ordered && listOrderSort
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchDeleteOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // Long-press on a member series uses the same card menu spec as every other tab.
    var menuSeries by remember { mutableStateOf<Series?>(null) }
    var editOpen by remember { mutableStateOf(false) }
    var editSaving by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var addToCollectionOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Labels handed to deferred callbacks: stringResource is composable, so they are resolved here
    // and the callbacks only consume the strings.
    val markReadLabel = stringResource(R.string.lists_mark_read)
    val markUnreadLabel = stringResource(R.string.lists_mark_unread)
    val addToDownloadQueueLabel = stringResource(R.string.lists_add_to_download_queue)
    val addToCollectionLabel = stringResource(R.string.menu_add_to_collection)
    val editMetadataLabel = stringResource(R.string.menu_edit_metadata)
    val deleteFilesLabel = stringResource(R.string.selection_delete_files)
    val komfMatchLabel = stringResource(R.string.komf_match)
    val removeFromCollectionLabel = stringResource(R.string.list_batch_remove_from_collection)
    val collectionSaveLabel = stringResource(R.string.collection_save)
    val analyzeLabel = stringResource(R.string.menu_analyze)
    val refreshMetadataLabel = stringResource(R.string.menu_refresh_metadata)
    val collectionDeleteLabel = stringResource(R.string.collection_delete)
    // The action name only arrives with the event, so the template is formatted at event time;
    // reading it via context is deliberate (stringResource cannot run in this deferred lambda).
    val notifyFailure: suspend (String) -> Unit = { action ->
        @Suppress("LocalContextGetResourceValueCall")
        snackbarHostState.showSnackbar(context.getString(R.string.common_action_failed_retry, action))
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }
    val wideListScrollState = rememberScrollState()
    val narrowListScrollState = rememberScrollState()

    // Failed removal must stay visible: there is deliberately no optimistic removedIds projection.
    val visible = sourceSeries
    // Real rows already arrive filtered and globally sorted by series/list; only the no-session demo
    // fallback still needs the approximate local ordering (it has no titleSort/name/timestamps to query).
    val series = if (state.hasSession) visible else sortCollectionSeries(visible, options)
    // Hero cover: the server has no collection thumbnail endpoint, so reuse the first series' thumbnail.
    val heroHue = visible.firstOrNull()?.hue ?: 210f

    val isFiltered = pageOptions.hasActiveConditions(BrowseContentType.Series)
    val fullMemberIds = state.seriesDtoIds.map(StableIds::series)
    val candidateIds = batchCandidateIds(fullMemberIds, series.map { it.id }, isFiltered)
    val selectedInDisplayOrder = selectedIdsInDisplayOrder(candidateIds, selected).toSet()
    LaunchedEffect(candidateIds) { selected = selected.intersect(candidateIds.toSet()) }
    val finishBatch: (Set<Int>) -> Unit = { failed ->
        selected = failed.intersect(candidateIds.toSet())
        if (failed.isEmpty()) selectionMode = null
    }
    val exitSelection: () -> Unit = {
        selectionMode = null
        selected = emptySet()
    }
    LaunchedEffect(collection.id) { exitSelection() }
    LaunchedEffect(pageOptions) {
        if (!batchState.isRunning) exitSelection()
    }
    LaunchedEffect(state.hasSession, offline, batchState.isRunning) {
        if ((!state.hasSession || offline) && !batchState.isRunning &&
            selectionMode == CollectionSelectionMode.Batch
        ) {
            exitSelection()
        }
    }
    LaunchedEffect(state.canManageMembers, batchState.isRunning) {
        if (!state.canManageMembers && !batchState.isRunning && selectionMode != null) exitSelection()
    }
    val toggleSelectAll: () -> Unit = {
        if (!state.memberRemovalRunning && !batchState.isRunning) {
            selected = if (candidateIds.isNotEmpty() && selectedInDisplayOrder == candidateIds.toSet()) {
                emptySet()
            } else {
                candidateIds.toSet()
            }
        }
    }
    val toggleSelected: (Int) -> Unit = { id ->
        if (!state.memberRemovalRunning && !batchState.isRunning) {
            selected = if (id in selected) selected - id else selected + id
        }
    }
    val onSelectedMarkRead: (Boolean) -> Unit = { read ->
        val started = viewModel.markSelectedSeries(selectedInDisplayOrder, read, finishBatch)
        if (!started) scope.launch { notifyFailure(if (read) markReadLabel else markUnreadLabel) }
    }
    val onSelectedDownload: () -> Unit = {
        val started = viewModel.downloadSelectedSeries(selectedInDisplayOrder, finishBatch)
        if (!started) scope.launch { notifyFailure(addToDownloadQueueLabel) }
    }
    val onSelectedAddToCollection: () -> Unit = {
        if (selectedInDisplayOrder.isNotEmpty()) {
            viewModel.ensureCollectionsLoaded()
            addToCollectionOpen = true
        }
    }
    val onSelectedRemove: () -> Unit = {
        val ids = selectedInDisplayOrder
        val started = viewModel.removeSelectedSeries(ids) { ok ->
            if (ok) exitSelection()
        }
        if (!started) {
            scope.launch { notifyFailure(removeFromCollectionLabel) }
        }
    }

    // The frosted bar floats inside the page box instead of occupying a Scaffold slot, so the page
    // scrolls underneath it and whatever passes under the row is frosted (same as the tab roots).
    val barHazeState = rememberHazeState()
    val railScrollState = rememberScrollState()

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // Pinned to the page bottom: the series grid is long, and the inline row scrolled away with
        // it, forcing the user back to the top to act on the selection they had just made.
        bottomBar = {
            when (selectionMode) {
                CollectionSelectionMode.Batch -> BatchSelectionToolbar(
                    selectedCount = selectedInDisplayOrder.size,
                    totalCount = candidateIds.size,
                    operationState = batchState,
                    addToListLabel = stringResource(R.string.menu_add_to_collection),
                    onSelectAll = toggleSelectAll,
                    onMarkRead = { onSelectedMarkRead(true) },
                    onMarkUnread = { onSelectedMarkRead(false) },
                    onAddToList = onSelectedAddToCollection,
                    onEditMetadata = { if (selectedInDisplayOrder.isNotEmpty()) batchEditOpen = true },
                    onKomfMatch = if (state.komfAvailable) {
                        {
                            val started = viewModel.matchSelectedWithKomf(selectedInDisplayOrder, finishBatch)
                            if (!started) scope.launch { notifyFailure(komfMatchLabel) }
                        }
                    } else {
                        null
                    },
                    onDeleteFiles = if (state.isAdmin) {
                        { if (selectedInDisplayOrder.isNotEmpty()) batchDeleteOpen = true }
                    } else {
                        null
                    },
                    onDownload = onSelectedDownload,
                    onCancel = exitSelection,
                )

                CollectionSelectionMode.Members -> Column {
                    // Two different reasons hide the handles, and they need different instructions:
                    // turning Ordered on, or getting back to the page's own sequence.
                    val blockedHint = when {
                        !displayCollection.ordered -> R.string.lists_reorder_requires_ordered
                        !listOrderSort -> R.string.lists_reorder_requires_list_order
                        else -> null
                    }
                    if (blockedHint != null) {
                        Text(
                            text = stringResource(blockedHint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    if (state.memberRemovalRunning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    SelectionToolbar(
                        selectedCount = selectedInDisplayOrder.size,
                        totalCount = candidateIds.size,
                        onSelectAll = toggleSelectAll,
                        onMarkRead = {},
                        onMarkUnread = {},
                        onDownload = {},
                        onAddToReadList = {},
                        onDelete = onSelectedRemove,
                        onDone = { if (!state.memberRemovalRunning) exitSelection() },
                        showMarkActions = false,
                        showDownload = false,
                        showAddToReadList = false,
                        disableDeleteWhenAllSelected = !canRemoveSelectedMembers(fullMemberIds, selectedInDisplayOrder),
                        deleteLabel = stringResource(R.string.list_batch_remove_from_collection),
                    )
                }

                null -> Unit
            }
        },
        // Keep the page under the status bar: the Scaffold inset would clip every scroller at the
        // status bar and leave the bar's top strip without a backdrop (a hard seam).
        contentWindowInsets = glassPageContentWindowInsets(),
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            SideEffect {
                activeScrollState = if (maxWidth >= WideLayoutBreakpoint) wideListScrollState else narrowListScrollState
            }
            GlassTopBar(
                title = "",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f),
                sheetVisible = false,
                hazeState = barHazeState,
                showTitle = false,
                navigationIcon = {
                    GlassActionButton(onClick = onBack, hazeState = barHazeState) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    Box {
                        GlassActionButton(onClick = { menuOpen = true }, hazeState = barHazeState) {
                            Icon(Icons.Filled.MoreHoriz, contentDescription = stringResource(R.string.common_more))
                        }
                        KmDropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.lists_pin)) },
                                leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onTogglePin()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_edit)) },
                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    editOpen = true
                                },
                            )
                            if (state.canManageMembers) {
                                // An explicit entry into drag ordering, so it does not depend on
                                // finding the member editor first.
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.lists_reorder_action)) },
                                    leadingIcon = { Icon(Icons.Filled.DragHandle, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        setLayout(BrowseLayout.List)
                                        selectionMode = CollectionSelectionMode.Members
                                    },
                                )
                            }
                            if (!state.isLocal) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.download_unread)) },
                                    leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                                    enabled = state.hasSession && !offline && !downloadUnreadRunning,
                                    onClick = {
                                        menuOpen = false
                                        viewModel.downloadUnread()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_refresh_cover)) },
                                leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null) },
                                onClick = { menuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.collection_delete), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    deleteConfirm = true
                                },
                            )
                        }
                    }
                },
            )
            if (maxWidth >= WideLayoutBreakpoint) {
                // Wide layout: left info column (maxOf(maxWidth*0.382f, 340.dp)) + right
                // series list, scrolling independently
                // One haze source over the whole split instead of one per pane: the bar's backdrop has to
                // be the full width of the page, and a scroller that is only as tall as its own pane
                // leaves the strip behind the bar empty whenever the other pane is the one scrolling.
                Row(modifier = Modifier.fillMaxSize().glassBackdropSource(barHazeState)) {
                    Column(
                        modifier = Modifier
                            .width(maxOf(this@BoxWithConstraints.maxWidth * 0.382f, 340.dp))
                            .fillMaxHeight()
                            .verticalScroll(railScrollState)
                            .padding(
                                start = 24.dp,
                                end = 24.dp,
                                top = glassTopBarTopPadding() + 16.dp,
                                bottom = 16.dp,
                            ),
                    ) {
                        CollectionHero(
                            displayCollection,
                            visible.size,
                            centered = false,
                            coverHue = heroHue,
                            stableId = collection.id,
                            createdDate = state.createdDate,
                            lastModifiedDate = state.lastModifiedDate,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(wideListScrollState)
                            .padding(
                                top = glassTopBarTopPadding() + 8.dp,
                                bottom = 8.dp,
                            ),
                    ) {
                        SeriesToolbar(
                            selectionMode = selectionMode,
                            canBatch = state.isAdmin && state.hasSession && !offline,
                            canManageMembers = state.canManageMembers,
                            listOrder = pageOptions.sortField == listOrderTokenFor(BrowseContentType.Series),
                            options = pageOptions,
                            loading = state.loading,
                            layout = layout,
                            onLayoutChange = { setLayout(it) },
                            onOpenOptions = { optionsOpen = true },
                            onApplyPreset = { viewModel.setOptions(it.options) },
                            onStartBatch = { selectionMode = CollectionSelectionMode.Batch },
                            onStartManagingMembers = { selectionMode = CollectionSelectionMode.Members },
                        )
                        SeriesContent(
                            series = series,
                            loading = state.loading,
                            layout = layout,
                            selecting = selectionMode != null,
                            selected = selected,
                            reorder = memberReorder.takeIf { reordering },
                            onOpenSeries = onOpenSeries,
                            onToggleSelect = toggleSelected,
                            onSeriesLongClick = if (selectionMode == null) {
                                { menuSeries = it }
                            } else {
                                null
                            },
                        )
                        if (state.loadingMore) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .glassBackdropSource(barHazeState)
                        .verticalScroll(narrowListScrollState)
                        .padding(top = glassTopBarTopPadding() + 16.dp, bottom = 16.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        CollectionHero(
                            displayCollection,
                            visible.size,
                            centered = true,
                            coverHue = heroHue,
                            stableId = collection.id,
                            createdDate = state.createdDate,
                            lastModifiedDate = state.lastModifiedDate,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SeriesToolbar(
                        selectionMode = selectionMode,
                        canBatch = state.isAdmin && state.hasSession && !offline,
                        canManageMembers = state.canManageMembers,
                        listOrder = pageOptions.sortField == listOrderTokenFor(BrowseContentType.Series),
                        options = pageOptions,
                        loading = state.loading,
                        layout = layout,
                        onLayoutChange = { setLayout(it) },
                        onOpenOptions = { optionsOpen = true },
                        onApplyPreset = { viewModel.setOptions(it.options) },
                        onStartBatch = { selectionMode = CollectionSelectionMode.Batch },
                        onStartManagingMembers = { selectionMode = CollectionSelectionMode.Members },
                    )
                    SeriesContent(
                        series = series,
                        loading = state.loading,
                        layout = layout,
                        selecting = selectionMode != null,
                        selected = selected,
                        reorder = memberReorder.takeIf { reordering },
                        onOpenSeries = onOpenSeries,
                        onToggleSelect = toggleSelected,
                        onSeriesLongClick = if (selectionMode == null) {
                            { menuSeries = it }
                        } else {
                            null
                        },
                    )
                    if (state.loadingMore) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
            AutoLoadMore(
                scrollState = if (maxWidth >= WideLayoutBreakpoint) wideListScrollState else narrowListScrollState,
                hasMore = state.hasMore,
                loadingMore = state.loadingMore,
                onLoadMore = viewModel::loadMore,
            )
        }
    }

    menuSeries?.let { target ->
        val ids = setOf(target.id)
        ContextMenuSheet(
            items = seriesCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = target.progress != null,
                completed = target.unreadCount == 0,
                actions = SeriesCardMenuActions(
                    onMarkRead = {
                        if (!viewModel.markSelectedSeries(ids, true) {}) {
                            scope.launch { notifyFailure(markReadLabel) }
                        }
                    },
                    onMarkUnread = {
                        if (!viewModel.markSelectedSeries(ids, false) {}) {
                            scope.launch { notifyFailure(markUnreadLabel) }
                        }
                    },
                    onDownload = {
                        if (!viewModel.downloadSelectedSeries(ids) {}) {
                            scope.launch { notifyFailure(addToDownloadQueueLabel) }
                        }
                    },
                    onAddToCollection = {
                        selected = ids
                        viewModel.ensureCollectionsLoaded()
                        addToCollectionOpen = true
                    },
                    onEdit = {
                        selected = ids
                        batchEditOpen = true
                    },
                    onAnalyze = {
                        viewModel.analyzeSeries(target.id) { ok ->
                            if (!ok) scope.launch { notifyFailure(analyzeLabel) }
                        }
                    },
                    onRefresh = {
                        viewModel.refreshSeriesMetadata(target.id) { ok ->
                            if (!ok) scope.launch { notifyFailure(refreshMetadataLabel) }
                        }
                    },
                    onKomfMatch = {
                        if (!viewModel.matchSelectedWithKomf(ids) {}) {
                            scope.launch { notifyFailure(komfMatchLabel) }
                        }
                    },
                    onShare = { viewModel.seriesWebUrl(target.id)?.let { shareText(context, it) } },
                    onDelete = {
                        selected = ids
                        batchDeleteOpen = true
                    },
                ),
            ),
            onDismiss = { menuSeries = null },
        )
    }
    if (optionsOpen) {
        BrowseOptionsSheet(
            initialOptions = pageOptions,
            // Its own sequence only when the collection declares one: an unordered collection is
            // sorted by title (Komga's own contract), and offering 列表顺序 there would sort by the
            // position members happen to sit in.
            sortFields = listSortFields(BrowseContentType.Series, displayCollection.ordered),
            defaultSortField = if (displayCollection.ordered) {
                listOrderTokenFor(BrowseContentType.Series)
            } else {
                defaultUnorderedListSortField(BrowseContentType.Series)
            },
            onConfirm = { viewModel.setOptions(it) },
            onDismiss = { optionsOpen = false },
            contentType = BrowseContentType.Series,
            suggestionCollectionStableId = collection.id,
            downloadFilterEnabled = !state.isLocal,
        )
    }
    if (addToCollectionOpen) {
        val ids = selectedInDisplayOrder
        AddToListSheet(
            collections = collections ?: emptyList(),
            readLists = emptyList(),
            alreadyInIds = viewModel.listsAlreadyContaining(ids),
            selection = ListSelection(seriesIds = viewModel.selectedSeriesInCollectionOrder(ids)),
            onCreateCollection = viewModel::createCollectionEntry,
            onSelect = { entry ->
                val started = viewModel.addSelectedSeriesToCollection(entry, ids) { ok ->
                    if (ok) finishBatch(emptySet())
                }
                if (!started) scope.launch { notifyFailure(addToCollectionLabel) }
                addToCollectionOpen = false
            },
            onDismiss = { addToCollectionOpen = false },
        )
    }
    if (batchEditOpen) {
        val ids = selectedInDisplayOrder
        SeriesBatchEditSheet(
            seriesIds = viewModel.selectedSeriesDtoIds(ids),
            saving = batchState.isRunning,
            completedCount = batchState.completedCount,
            totalCount = if (batchState.isRunning) batchState.totalCount else ids.size,
            onSave = { body ->
                val started = viewModel.updateSelectedSeriesMetadata(ids, body) { failed ->
                    finishBatch(failed)
                    batchEditOpen = false
                }
                if (!started) {
                    scope.launch { notifyFailure(editMetadataLabel) }
                    batchEditOpen = false
                }
            },
            onDismiss = { batchEditOpen = false },
        )
    }
    if (batchDeleteOpen) {
        val ids = selectedInDisplayOrder
        ConfirmDeleteDialog(
            title = stringResource(R.string.selection_delete_series_title),
            message = stringResource(R.string.selection_delete_files_message, ids.size),
            onConfirm = {
                val started = viewModel.deleteSelectedSeries(ids, finishBatch)
                if (!started) scope.launch { notifyFailure(deleteFilesLabel) }
            },
            onDismiss = { batchDeleteOpen = false },
        )
    }
    if (editOpen) {
        // Edit from the detail page writes through this page's ViewModel: the name/ordered pair it
        // renders is the only thing the sheet changes, so no state has to travel through AppRoot.
        CollectionEditSheet(
            onSave = { name, ordered ->
                editSaving = true
                viewModel.save(name, ordered) { ok ->
                    editSaving = false
                    if (ok) {
                        editOpen = false
                    } else {
                        // Keep the sheet open so the typed name is not lost
                        scope.launch { notifyFailure(collectionSaveLabel) }
                    }
                }
            },
            onDismiss = { editOpen = false },
            initialName = displayCollection.name,
            initialOrdered = displayCollection.ordered,
            isEdit = true,
            onDelete = {
                editOpen = false
                deleteConfirm = true
            },
            busy = editSaving,
        )
    }
    if (deleteConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.lists_delete_item_title, stringResource(R.string.common_collection)),
            message = stringResource(R.string.collection_delete_message, displayCollection.name),
            onConfirm = {
                viewModel.delete { ok ->
                    if (ok) {
                        onBack()
                    } else {
                        scope.launch { notifyFailure(collectionDeleteLabel) }
                    }
                }
            },
            onDismiss = { deleteConfirm = false },
        )
    }
}

@Composable
private fun AutoLoadMore(
    scrollState: ScrollState,
    hasMore: Boolean,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
) {
    LaunchedEffect(scrollState, hasMore, loadingMore) {
        snapshotFlow {
            Triple(scrollState.value, scrollState.maxValue, scrollState.viewportSize)
        }.collect { (value, maxValue, viewportSize) ->
            if (hasMore && !loadingMore && maxValue > 0 && maxValue - value <= viewportSize) {
                onLoadMore()
            }
        }
    }
}

/** Hero: cover collage placeholder + name + series count + summary (mirrors CollectionDetailContentView). */
@Composable
private fun CollectionHero(
    collection: CollectionDetail,
    seriesCount: Int,
    centered: Boolean,
    coverHue: Float,
    stableId: Int? = null,
    createdDate: String? = null,
    lastModifiedDate: String? = null,
) {
    val displayLocale = LocalConfiguration.current.locales[0]
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        // The collection thumbnail is a portrait collage: it keeps its own shape inside the √2 slot
        // instead of being cropped to it.
        CoverArt(
            title = collection.name,
            hue = coverHue,
            stableId = stableId,
            modifier = Modifier
                .width(HeroCoverWidth)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
            shadowStyle = CoverShadowStyle.Basic,
        )
        Spacer(Modifier.height(16.dp))
        DetailTitle(title = collection.name, centered = centered)
        Row(
            modifier = Modifier.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = pluralStringResource(R.plurals.lists_series_count, seriesCount, seriesCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (collection.ordered) {
                Spacer(Modifier.width(12.dp))
                Icon(
                    Icons.Filled.FormatListNumbered,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.lists_ordered_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        collection.summary?.let {
            SelectionContainer {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        if (createdDate != null || lastModifiedDate != null) {
            Text(
                text = listOfNotNull(
                    createdDate?.takeIf { it.isNotBlank() }?.let {
                        stringResource(R.string.lists_created_at, formatDetailDate(it, displayLocale))
                    },
                    lastModifiedDate?.takeIf { it.isNotBlank() }?.let {
                        stringResource(R.string.lists_modified_at, formatDetailDate(it, displayLocale))
                    },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/** Toolbar row: filter chip flow + enter multi-select. The selection actions live in the pinned
 *  bottom bar instead, so they stay reachable while the series list is scrolled (mirrors
 *  CollectionSeriesListView). */
@Composable
private fun SeriesToolbar(
    selectionMode: CollectionSelectionMode?,
    canBatch: Boolean,
    canManageMembers: Boolean,
    listOrder: Boolean,
    options: BrowseOptions,
    loading: Boolean,
    layout: BrowseLayout,
    onLayoutChange: (BrowseLayout) -> Unit,
    onOpenOptions: () -> Unit,
    onApplyPreset: (com.kmworks.kmreader.data.SavedFilter) -> Unit,
    onStartBatch: () -> Unit,
    onStartManagingMembers: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BrowseFilterChipFlow(
            options = options,
            contentType = BrowseContentType.Series,
            layout = layout,
            onLayoutChange = onLayoutChange,
            onOpenOptions = onOpenOptions,
            onApplyPreset = onApplyPreset,
            modifier = Modifier.weight(1f),
            loading = loading,
            listOrder = listOrder,
        )
        if (selectionMode == null) {
            if (canBatch) {
                IconButton(onClick = onStartBatch) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.lists_select))
                }
            }
            if (canManageMembers) {
                IconButton(onClick = onStartManagingMembers) {
                    Icon(
                        Icons.Outlined.RemoveCircle,
                        contentDescription = stringResource(R.string.list_batch_edit_members),
                    )
                }
            }
        }
    }
}

/** Series content area: list/grid layouts (mirrors CollectionSeriesListView's layoutMode switch). */
@Composable
private fun SeriesContent(
    series: List<Series>,
    loading: Boolean,
    layout: BrowseLayout,
    selecting: Boolean,
    selected: Set<Int>,
    reorder: MemberReorderState?,
    onOpenSeries: (Series) -> Unit,
    onToggleSelect: (Int) -> Unit,
    onSeriesLongClick: ((Series) -> Unit)? = null,
) {
    if (loading && series.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        }
        return
    }
    when (layout) {
        BrowseLayout.List -> {
            val byId = series.associateBy { it.id }
            // While a drag runs, its own order wins: a reload mid-gesture must not fight it.
            val ordered = reorder?.order?.mapNotNull { byId[it] } ?: series
            Column {
                ordered.forEachIndexed { index, item ->
                    // Keyed by the member, not by the slot: a swap must keep each row's own
                    // displacement animation so its neighbours visibly slide into the free space.
                    key(item.id) {
                        SeriesListRow(
                            series = item,
                            selected = if (selecting) item.id in selected else null,
                            onClick = {
                                if (selecting) onToggleSelect(item.id) else onOpenSeries(item)
                            },
                            reorder = reorder,
                            index = index,
                            ids = series.map { it.id },
                            onLongClick = onSeriesLongClick?.let { menu -> { menu(item) } },
                        )
                    }
                }
            }
        }

        else -> {
            val minCell = if (layout == BrowseLayout.LargeGrid) 160 else 108
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                val columns = maxOf(2, ((maxWidth + 12.dp) / (minCell.dp + 12.dp)).toInt())
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    series.chunked(columns).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowItems.forEach { item ->
                                SeriesGridCard(
                                    series = item,
                                    selected = selecting && item.id in selected,
                                    onClick = {
                                        if (selecting) onToggleSelect(item.id) else onOpenSeries(item)
                                    },
                                    onLongClick = onSeriesLongClick?.let { menu -> { menu(item) } },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Series list row: small cover + title + subtitle; a selection circle leads the row
 *  while selecting. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeriesListRow(
    series: Series,
    selected: Boolean?,
    onClick: () -> Unit,
    reorder: MemberReorderState? = null,
    index: Int = 0,
    ids: List<Int> = emptyList(),
    onLongClick: (() -> Unit)? = null,
) {
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    var rowTopInWindow by remember { mutableFloatStateOf(0f) }
    // When a swap moves this row to another slot, slide it there instead of teleporting it.
    val displacement = remember { Animatable(0f) }
    var previousIndex by remember { mutableIntStateOf(index) }
    LaunchedEffect(index) {
        if (previousIndex != index) {
            if (reorder?.dragging == true && rowHeightPx > 0f) {
                displacement.snapTo((previousIndex - index) * rowHeightPx)
                displacement.animateTo(0f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
            } else {
                displacement.snapTo(0f)
            }
            previousIndex = index
        }
    }
    val haptic = LocalHapticFeedback.current
    // The drag detector outlives recompositions (restarting it on every swap would kill the gesture),
    // so it must not capture this row's index or the visible id window: after a committed reorder the
    // keyed row moves to a new slot while its pointer-input coroutine survives with the old snapshot.
    // Stable holders refreshed on recomposition make the next drag start from the *current* position.
    val latestIndex = rememberUpdatedState(index)
    val latestIds = rememberUpdatedState(ids)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .memberDragged(reorder?.draggingId == series.id, reorder?.displayOffsetY ?: 0f, displacement.value)
            .onGloballyPositioned {
                rowHeightPx = it.size.height.toFloat()
                rowTopInWindow = it.positionInWindow().y
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
        }
        CoverArt(
            title = series.title,
            hue = series.hue,
            stableId = series.id,
            modifier = Modifier
                .width(44.dp)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = series.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
            )
            Text(
                text = series.subtitleText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (reorder != null) {
            Icon(
                Icons.Filled.DragHandle,
                contentDescription = stringResource(R.string.lists_reorder_hint),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(32.dp)
                    // Keyed by the drag state, not by the row's content: after a swap this position
                    // shows a different member, and a content-keyed pointerInput would cancel the
                    // gesture right there — which is what made the handle impossible to drag.
                    .pointerInput(reorder) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                reorder.begin(latestIndex.value, latestIds.value, rowHeightPx)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                reorder.drag(amount.y, rowHeightPx)
                                // Near an edge the list keeps scrolling, so a drag can cross the screen.
                                reorder.updateEdge(rowTopInWindow + change.position.y)
                            },
                            onDragEnd = { reorder.end() },
                            onDragCancel = { reorder.end() },
                        )
                    },
            )
        }
    }
}

private fun sortCollectionSeries(series: List<Series>, options: BrowseOptions): List<Series> {
    // Tokens come from SeriesSortFields in data/BrowseFilter.kt. A collection is sorted locally (the
    // list comes straight from the collection endpoint), so only the fields the Series model carries
    // can take effect here: title, release year and book count. The pre-Komga and removed series
    // plain-title tokens stay matched so presets saved by older builds still sort.
    val sorted = when (options.sortField) {
        "metadata.titleSort", "metadata.title", "title" -> series.sortedBy { it.title }
        "booksMetadata.releaseDate", "releaseDate" -> series.sortedBy { it.releaseYear ?: 0 }
        "booksCount", "fileSize", "pageCount" -> series.sortedBy { it.bookCount }
        else -> series
    }
    return if (options.sortAscending) sorted else sorted.reversed()
}
