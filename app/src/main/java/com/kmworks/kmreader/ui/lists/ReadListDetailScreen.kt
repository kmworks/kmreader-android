package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Delete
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import com.kmworks.kmreader.ui.components.BookGridCard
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
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.hasActiveConditions
import com.kmworks.kmreader.data.ReadListDetail
import com.kmworks.kmreader.data.ReadStatus
import com.kmworks.kmreader.data.TriState
import com.kmworks.kmreader.ui.components.BrowseFilterChipFlow
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.DetailTitle
import com.kmworks.kmreader.ui.components.formatDetailDate
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.PersistentBrowseOptions
import com.kmworks.kmreader.ui.components.SelectionToolbar
import com.kmworks.kmreader.ui.components.BookCardMenuActions
import com.kmworks.kmreader.ui.components.CardMenuCapabilities
import com.kmworks.kmreader.ui.components.bookCardMenuItems
import com.kmworks.kmreader.ui.detail.BookBatchEditSheet
import com.kmworks.kmreader.ui.detail.BookBatchMetadataRow
import com.kmworks.kmreader.ui.detail.BookEditSheet
import com.kmworks.kmreader.ui.util.shareText
import kotlinx.coroutines.launch

private val WideLayoutBreakpoint = 960.dp

/** Full batch actions and ADMIN member management intentionally never share a destructive action. */
private enum class ReadListSelectionMode {
    Batch,
    Members,
}

/** Read list detail page (mirrors ReadListDetailView.swift + ReadListDetailWideLayoutView.swift). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadListDetailScreen(
    readList: ReadListDetail,
    onBack: () -> Unit,
    onRead: (Book) -> Unit,
    onOpenSeries: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onReadIncognito: (Book) -> Unit = {},
    onOpenBook: (Book) -> Unit = {},
    onTogglePin: () -> Unit = {},
    onRemoveBooks: (List<Int>) -> Unit = {},
    viewModel: ReadListDetailViewModel = hiltViewModel(),
) {
    // Real data: resolves the DTO and fetches each book in bookIds order (with real
    // progress); shows an empty state without a session
    val state by viewModel.uiState.collectAsState()
    // canManageMembers without the admin role means On My Device; the shared builders own the gating.
    val cardCapabilities = CardMenuCapabilities(
        isLocal = state.canManageMembers && !state.isAdmin,
        isAdmin = state.isAdmin,
    )
    val batchState by viewModel.batchState.collectAsState()
    val offline by viewModel.offline.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    // Labels handed to deferred callbacks: stringResource is composable, so they are resolved here
    // and the callbacks only consume the strings.
    val downloadSelectedLabel = stringResource(R.string.lists_download_selected_books)
    val openSeriesLabel = stringResource(R.string.lists_open_series)
    val downloadBookLabel = stringResource(R.string.lists_download_book)
    val analyzeBookLabel = stringResource(R.string.lists_analyze_book)
    val refreshMetadataLabel = stringResource(R.string.lists_refresh_metadata)
    val shareBookLabel = stringResource(R.string.lists_share_book)
    val saveBookMetadataLabel = stringResource(R.string.lists_save_book_metadata)
    val editMetadataLabel = stringResource(R.string.menu_edit_metadata)
    val deleteFilesLabel = stringResource(R.string.selection_delete_files)
    val addToReadListLabel = stringResource(R.string.lists_add_to_readlist)
    val markReadLabel = stringResource(R.string.book_mark_read)
    val markUnreadLabel = stringResource(R.string.book_mark_unread)
    val removeFromReadListLabel = stringResource(R.string.list_batch_remove_from_read_list)
    val readListSaveLabel = stringResource(R.string.readlist_save)
    val readListDeleteLabel = stringResource(R.string.readlist_delete)
    // The action name only arrives with the event, so the template is formatted at event time;
    // reading it via context is deliberate (stringResource cannot run in this deferred lambda).
    val notifyActionFailure: suspend (String) -> Unit = { action ->
        @Suppress("LocalContextGetResourceValueCall")
        snackbarHostState.showSnackbar(context.getString(R.string.common_action_failed_retry, action))
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }
    LaunchedEffect(readList.id) { viewModel.load(readList.id) }
    val displayReadList = readList.copy(
        name = state.name ?: readList.name,
        summary = state.summary ?: readList.summary,
        ordered = state.ordered ?: readList.ordered,
    )
    val sourceBooks = state.books ?: emptyList()
    val (layout, setLayout) = rememberPersistentBrowseLayout("readListDetail", BrowseLayout.List)
    // Drag ordering belongs to member management, and to the list layout: a grid cell has no single
    // vertical axis to drag along, so the handle is only offered where the order is a column.
    var activeScrollState by remember { mutableStateOf<ScrollState?>(null) }
    val reorderScope = rememberCoroutineScope()
    val memberReorder = remember {
        MemberReorderState(
            onCommit = { original, reordered -> viewModel.reorderBooks(reordered, original) },
            scope = reorderScope,
            onAutoScroll = { delta -> activeScrollState?.dispatchRawDelta(delta) ?: 0f },
        )
    }
    val options by viewModel.options.collectAsState()
    PersistentBrowseOptions(BrowseOptionsScope.ReadListDetail, options, viewModel::setOptions)
    // The sort this page can actually show: an unordered read list has no sequence, so a list-order
    // choice (the scope default, or one an older build stored) reads as release-date order here and in
    // the panel. The ViewModel narrows its own copy the same way before it queries; this keeps the
    // first frame -- chip, panel, drag handles -- in step with it.
    val pageOptions = listOptionsFor(BrowseContentType.Books, options, displayReadList.ordered)
    var optionsOpen by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf<ReadListSelectionMode?>(null) }
    // Dragging is only meaningful when the list declares a manual order: an unordered list is sorted
    // by release date (Komga's own contract), so a moved row would not stay where the user put it.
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
    val listOrderSort = pageOptions.sortField == listOrderTokenFor(BrowseContentType.Books) &&
        pageOptions.sortAscending
    val reordering = selectionMode == ReadListSelectionMode.Members && layout == BrowseLayout.List &&
        displayReadList.ordered && listOrderSort
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchEditLoading by remember { mutableStateOf(false) }
    var batchBookRows by remember { mutableStateOf<List<BookBatchMetadataRow>>(emptyList()) }
    var batchBookLoadFailed by remember { mutableStateOf(false) }
    var batchDeleteOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var editListOpen by remember { mutableStateOf(false) }
    var editListSaving by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    val wideListScrollState = rememberScrollState()
    val narrowListScrollState = rememberScrollState()
    // per-book "..." menu and "Add to Read List" sheet
    var menuBook by remember { mutableStateOf<Book?>(null) }
    // Book metadata edit sheet (entered from the context menu "Edit")
    var editBook by remember { mutableStateOf<Book?>(null) }
    var addTarget by remember { mutableStateOf<Book?>(null) }
    var addToReadListOpen by remember { mutableStateOf(false) }
    var addSelectedToReadListOpen by remember { mutableStateOf(false) }
    // Local immediate feedback under demo data (no session): read/unread overrides
    var demoMarks by remember { mutableStateOf(mapOf<Int, Boolean>()) }
    val readLists by viewModel.readLists.collectAsState()

    val visible = sourceBooks.map { b ->
        demoMarks[b.id]?.let { r -> b.copy(progress = if (r) 1f else null) } ?: b
    }
    // books/list applies every condition and explicit sort server-side. Only demo rows need a local
    // read-status fallback; keeping real rows out of it also preserves the server's readListId order.
    val books = if (state.hasSession) visible else visible.filter { matchesReadStatus(it, options) }
    val continuation = visible.indexOfFirst { it.progress == null || it.progress < 1f }
        .let { if (it < 0) null else it }
    val heroFirst = visible.firstOrNull()

    // Filtered Select All is limited to the matches already on screen. Without a filter, stored
    // membership covers unloaded rows and the loaded rows cover newly added members.
    val isFiltered = pageOptions.hasActiveConditions(BrowseContentType.Books)
    val fullMemberIds = state.bookDtoIds.map(StableIds::book)
    val candidateIds = batchCandidateIds(fullMemberIds, books.map { it.id }, isFiltered)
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
    LaunchedEffect(readList.id) { exitSelection() }
    LaunchedEffect(pageOptions) {
        if (!batchState.isRunning) exitSelection()
    }
    LaunchedEffect(state.hasSession, offline, batchState.isRunning) {
        if ((!state.hasSession || offline) && !batchState.isRunning &&
            selectionMode == ReadListSelectionMode.Batch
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
        val ids = selectedInDisplayOrder
        val started = viewModel.markSelectedBooks(ids, read, finishBatch)
        if (!started) {
            coroutineScope.launch {
                notifyActionFailure(if (read) markReadLabel else markUnreadLabel)
            }
        }
    }
    val onSelectedDownload: () -> Unit = {
        val started = viewModel.downloadSelectedBooks(selectedInDisplayOrder, finishBatch)
        if (!started) coroutineScope.launch { notifyActionFailure(downloadSelectedLabel) }
    }
    val onSelectedAddToReadList: () -> Unit = {
        if (selectedInDisplayOrder.isNotEmpty()) {
            viewModel.ensureReadListsLoaded()
            addSelectedToReadListOpen = true
        }
    }
    val loadBatchBookMetadata: (Set<Int>) -> Unit = { ids ->
        if (ids.isNotEmpty() && !batchEditLoading) {
            batchEditLoading = true
            coroutineScope.launch {
                val result = viewModel.loadSelectedBookMetadata(ids)
                batchEditLoading = false
                // Partial and even completely failed baselines still open: shared edits target every id.
                if (selectedInDisplayOrder == ids) {
                    batchBookRows = result.rows
                    batchBookLoadFailed = result.failedIds.isNotEmpty()
                    batchEditOpen = true
                }
            }
        }
    }
    val onSelectedRemove: () -> Unit = {
        val ids = selectedInDisplayOrder
        val started = viewModel.removeSelectedBooks(ids) { ok ->
            // Do not exit, clear, or hide anything before the server's membership result.
            if (ok) {
                onRemoveBooks(ids.toList())
                exitSelection()
            }
        }
        if (!started) {
            coroutineScope.launch {
                notifyActionFailure(removeFromReadListLabel)
            }
        }
    }

    // The frosted bar floats inside the page box instead of occupying a Scaffold slot, so the page
    // scrolls underneath it and whatever passes under the row is frosted (same as the tab roots).
    val barHazeState = rememberHazeState()
    val railScrollState = rememberScrollState()

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // Pinned to the page bottom: the book list is long, and the inline row scrolled away with it,
        // forcing the user back to the top to act on the selection they had just made.
        bottomBar = {
            when (selectionMode) {
                ReadListSelectionMode.Batch -> BatchSelectionToolbar(
                    selectedCount = selectedInDisplayOrder.size,
                    totalCount = candidateIds.size,
                    operationState = batchState,
                    addToListLabel = stringResource(R.string.menu_add_to_read_list),
                    onSelectAll = toggleSelectAll,
                    onMarkRead = { onSelectedMarkRead(true) },
                    onMarkUnread = { onSelectedMarkRead(false) },
                    onAddToList = onSelectedAddToReadList,
                    onEditMetadata = { loadBatchBookMetadata(selectedInDisplayOrder) },
                    onDeleteFiles = if (state.isAdmin) {
                        { if (selectedInDisplayOrder.isNotEmpty()) batchDeleteOpen = true }
                    } else {
                        null
                    },
                    onDownload = onSelectedDownload,
                    onCancel = exitSelection,
                )

                ReadListSelectionMode.Members -> Column {
                    // Two different reasons hide the handles, and they need different instructions:
                    // turning Ordered on, or getting back to the page's own sequence.
                    val blockedHint = when {
                        !displayReadList.ordered -> R.string.lists_reorder_requires_ordered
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
                        deleteLabel = stringResource(R.string.list_batch_remove_from_read_list),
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
                                    editListOpen = true
                                },
                            )
                            if (state.canManageMembers) {
                                // An explicit entry into drag ordering: the member editor's handle is
                                // otherwise invisible until the user happens to open it.
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.lists_reorder_action)) },
                                    leadingIcon = { Icon(Icons.Filled.DragHandle, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        // Reordering is a column gesture: show the column, or the
                                        // entry would open member mode with no handle in it.
                                        setLayout(BrowseLayout.List)
                                        selectionMode = ReadListSelectionMode.Members
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_refresh_cover)) },
                                leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null) },
                                onClick = { menuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.readlist_delete), color = MaterialTheme.colorScheme.error) },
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
                // book list, scrolling independently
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
                        ReadListHero(
                            displayReadList,
                            bookCount = visible.size,
                            centered = false,
                            stableId = displayReadList.id,
                            coverHue = heroFirst?.hue ?: 210f,
                            createdDate = state.createdDate,
                            lastModifiedDate = state.lastModifiedDate,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(wideListScrollState)
                            .padding(top = glassTopBarTopPadding() + 8.dp, bottom = 8.dp),
                    ) {
                        if (continuation != null) {
                            ContinuationHintCard(
                                index = continuation,
                                book = visible[continuation],
                                onClick = { onRead(visible[continuation]) },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        ReadListToolbar(
                            selectionMode = selectionMode,
                            canBatch = state.isAdmin && state.hasSession && !offline,
                            canManageMembers = state.canManageMembers,
                            listOrder = pageOptions.sortField == listOrderTokenFor(BrowseContentType.Books),
                            options = pageOptions,
                            loading = state.loading,
                            layout = layout,
                            onLayoutChange = { setLayout(it) },
                            onOpenOptions = { optionsOpen = true },
                            onApplyPreset = { viewModel.setOptions(it.options) },
                            onStartBatch = { selectionMode = ReadListSelectionMode.Batch },
                            onStartManagingMembers = { selectionMode = ReadListSelectionMode.Members },
                        )
                        ReadListBookList(
                            books = books,
                            loading = state.loading,
                            selecting = selectionMode != null,
                            selected = selected,
                            layout = layout,
                            reorder = memberReorder.takeIf { reordering },
                            onRead = onRead,
                            onToggleSelect = toggleSelected,
                            onMenu = { menuBook = it },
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
                        ReadListHero(
                            displayReadList,
                            bookCount = visible.size,
                            centered = true,
                            stableId = displayReadList.id,
                            coverHue = heroFirst?.hue ?: 210f,
                            createdDate = state.createdDate,
                            lastModifiedDate = state.lastModifiedDate,
                        )
                    }
                    if (continuation != null) {
                        ContinuationHintCard(
                            index = continuation,
                            book = visible[continuation],
                            onClick = { onRead(visible[continuation]) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    ReadListToolbar(
                        selectionMode = selectionMode,
                        canBatch = state.isAdmin && state.hasSession && !offline,
                        canManageMembers = state.canManageMembers,
                        listOrder = pageOptions.sortField == listOrderTokenFor(BrowseContentType.Books),
                        options = pageOptions,
                        loading = state.loading,
                        layout = layout,
                        onLayoutChange = { setLayout(it) },
                        onOpenOptions = { optionsOpen = true },
                        onApplyPreset = { viewModel.setOptions(it.options) },
                        onStartBatch = { selectionMode = ReadListSelectionMode.Batch },
                        onStartManagingMembers = { selectionMode = ReadListSelectionMode.Members },
                    )
                    ReadListBookList(
                        books = books,
                        loading = state.loading,
                        selecting = selectionMode != null,
                        selected = selected,
                        layout = layout,
                        reorder = memberReorder.takeIf { reordering },
                        onRead = onRead,
                        onToggleSelect = toggleSelected,
                        onMenu = { menuBook = it },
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

    if (optionsOpen) {
        BrowseOptionsSheet(
            initialOptions = pageOptions,
            // Its own sequence only when the read list declares one: an unordered read list is sorted
            // by release date (Komga's own contract), and offering 列表顺序 there would sort by the
            // position books happen to sit in.
            sortFields = listSortFields(BrowseContentType.Books, displayReadList.ordered),
            defaultSortField = if (displayReadList.ordered) {
                listOrderTokenFor(BrowseContentType.Books)
            } else {
                defaultUnorderedListSortField(BrowseContentType.Books)
            },
            onConfirm = { viewModel.setOptions(it) },
            onDismiss = { optionsOpen = false },
            contentType = BrowseContentType.Books,
            suggestionReadListStableId = readList.id,
            downloadFilterEnabled = !state.isLocal,
        )
    }
    // Per-book "..." menu: reading, metadata and add-to-list actions. Member removal has its own mode.
    // (mirrors BookContextMenu)
    menuBook?.let { target ->
        ContextMenuSheet(
            items = bookCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = target.progress != null,
                completed = target.progress == 1f,
                oneshot = target.oneshot,
                actions = BookCardMenuActions(
                    onOpenSeries = {
                        viewModel.seriesStableIdForBook(target.id) { seriesStableId ->
                            if (seriesStableId != null) onOpenSeries(seriesStableId)
                            else coroutineScope.launch { notifyActionFailure(openSeriesLabel) }
                        }
                    },
                    onRead = { onRead(target) },
                    onReadIncognito = { onReadIncognito(target) },
                    onOpenDetails = { onOpenBook(target) },
                    onDownload = {
                        viewModel.downloadBooks(setOf(target.id)) { ok ->
                            if (!ok) coroutineScope.launch { notifyActionFailure(downloadBookLabel) }
                        }
                    },
                    onMarkRead = {
                        if (!viewModel.markBooksRead(setOf(target.id), true)) {
                            demoMarks = demoMarks + (target.id to true)
                        }
                    },
                    onMarkUnread = {
                        if (!viewModel.markBooksRead(setOf(target.id), false)) {
                            demoMarks = demoMarks + (target.id to false)
                        }
                    },
                    onAddToReadList = {
                        addTarget = target
                        viewModel.ensureReadListsLoaded()
                        addToReadListOpen = true
                    },
                    onEdit = { editBook = target },
                    onAnalyze = {
                        viewModel.analyzeBook(target.id) { ok ->
                            if (!ok) coroutineScope.launch { notifyActionFailure(analyzeBookLabel) }
                        }
                    },
                    onRefresh = {
                        viewModel.refreshBookMetadata(target.id) { ok ->
                            if (!ok) coroutineScope.launch { notifyActionFailure(refreshMetadataLabel) }
                        }
                    },
                    onShare = {
                        val url = viewModel.bookWebUrl(target.id)
                        if (url != null) {
                            shareText(context, url)
                        } else {
                            coroutineScope.launch { notifyActionFailure(shareBookLabel) }
                        }
                    },
                    // Membership removal lives in Edit Members; a row menu "Delete" would imply file deletion.
                    onDelete = null,
                ),
            ),
            onDismiss = { menuBook = null },
        )
    }
    // Book metadata edit sheet (the baseline is loaded: the row only carries the card fields)
    editBook?.let { book ->
        var editSaving by remember { mutableStateOf(false) }
        BookEditSheet(
            book = book,
            meta = null,
            saving = editSaving,
            loadMeta = { viewModel.bookMetadata(book.id) },
            onSave = { draft ->
                editSaving = true
                viewModel.saveBookMetadata(book.id, book.title, draft) { ok ->
                    editSaving = false
                    if (ok) {
                        editBook = null
                    } else {
                        coroutineScope.launch { notifyActionFailure(saveBookMetadataLabel) }
                    }
                }
            },
            onDismiss = { editBook = null },
        )
    }
    if (addSelectedToReadListOpen) {
        val ids = selectedInDisplayOrder
        AddToListSheet(
            collections = emptyList(),
            readLists = readLists ?: emptyList(),
            alreadyInIds = viewModel.listsAlreadyContaining(ids),
            selection = ListSelection(bookIds = viewModel.selectedBooksInListOrder(ids)),
            onCreateReadList = viewModel::createReadListEntry,
            onSelect = { entry ->
                val started = viewModel.addSelectedBooksToReadList(entry, ids) { ok ->
                    if (ok) finishBatch(emptySet())
                }
                if (!started) coroutineScope.launch { notifyActionFailure(addToReadListLabel) }
                addSelectedToReadListOpen = false
            },
            onDismiss = { addSelectedToReadListOpen = false },
        )
    }
    if (batchEditOpen) {
        val ids = selectedInDisplayOrder
        val selectedBookIds = viewModel.selectedBookDtoIds(ids)
        BookBatchEditSheet(
            books = batchBookRows,
            selectedBookIds = selectedBookIds,
            saving = batchState.isRunning,
            completedCount = batchState.completedCount,
            totalCount = if (batchState.isRunning) batchState.totalCount else selectedBookIds.size,
            loadError = if (batchBookLoadFailed) {
                stringResource(R.string.batch_books_load_failed)
            } else {
                null
            },
            onRetryLoad = { loadBatchBookMetadata(ids) },
            onSave = { bodies ->
                val started = viewModel.updateSelectedBookMetadata(ids, bodies) { failed ->
                    finishBatch(failed)
                    batchEditOpen = false
                }
                if (!started) {
                    coroutineScope.launch { notifyActionFailure(editMetadataLabel) }
                    batchEditOpen = false
                }
            },
            onDismiss = { batchEditOpen = false },
        )
    }
    if (batchDeleteOpen) {
        val ids = selectedInDisplayOrder
        ConfirmDeleteDialog(
            title = stringResource(R.string.selection_delete_books_title),
            message = stringResource(R.string.selection_delete_files_message, ids.size),
            onConfirm = {
                val started = viewModel.deleteSelectedBooks(ids, finishBatch)
                if (!started) coroutineScope.launch { notifyActionFailure(deleteFilesLabel) }
            },
            onDismiss = { batchDeleteOpen = false },
        )
    }
    if (addToReadListOpen) {
        addTarget?.let { target ->
            AddToListSheet(
                collections = emptyList(),
                readLists = readLists ?: emptyList(),
                selection = ListSelection(bookIds = listOf(target.id)),
                onCreateReadList = viewModel::createReadListEntry,
                onSelect = { entry ->
                    viewModel.addBookToReadList(entry, target.id)
                    addToReadListOpen = false
                    addTarget = null
                },
                onDismiss = {
                    addToReadListOpen = false
                    addTarget = null
                },
            )
        }
    }
    if (editListOpen) {
        // Edit from the detail page writes through this page's ViewModel (the sheet only changes
        // the name/summary/ordered triple it renders).
        ReadListEditSheet(
            onSave = { name, summary, ordered ->
                editListSaving = true
                viewModel.save(name, summary, ordered) { ok ->
                    editListSaving = false
                    if (ok) {
                        editListOpen = false
                    } else {
                        // Keep the sheet open so the typed name/summary is not lost
                        coroutineScope.launch { notifyActionFailure(readListSaveLabel) }
                    }
                }
            },
            onDismiss = { editListOpen = false },
            initialName = displayReadList.name,
            initialSummary = displayReadList.summary.orEmpty(),
            initialOrdered = displayReadList.ordered,
            isEdit = true,
            onDelete = {
                editListOpen = false
                deleteConfirm = true
            },
            busy = editListSaving,
        )
    }
    if (deleteConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.lists_delete_item_title, stringResource(R.string.common_readlist)),
            message = stringResource(R.string.readlist_delete_message, displayReadList.name),
            onConfirm = {
                viewModel.delete { ok ->
                    if (ok) {
                        onBack()
                    } else {
                        coroutineScope.launch { notifyActionFailure(readListDeleteLabel) }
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

/** Hero: cover + name + full summary + book count/ordered + timestamps (mirrors ReadListDetailContentView). */
@Composable
private fun ReadListHero(
    readList: ReadListDetail,
    bookCount: Int,
    centered: Boolean,
    stableId: Int,
    coverHue: Float,
    createdDate: String?,
    lastModifiedDate: String?,
) {
    val displayLocale = LocalConfiguration.current.locales[0]
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        // The read list's own collage thumbnail, same as the strip card — not the first book's cover,
        // which misrepresents a multi-series list.
        CoverArt(
            title = readList.name,
            hue = coverHue,
            stableId = stableId,
            modifier = Modifier
                .width(112.dp)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
        )
        Spacer(Modifier.height(16.dp))
        DetailTitle(title = readList.name, centered = centered)
        // ReadListHeroInfoView places the full summary before the count/action area, unlike Book's
        // independently collapsible summary section.
        readList.summary?.takeIf { it.isNotEmpty() }?.let {
            SelectionContainer {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = pluralStringResource(R.plurals.book_count, bookCount, bookCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (readList.ordered) {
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
        val timestamps = listOfNotNull(
            createdDate?.takeIf { it.isNotBlank() }?.let {
                stringResource(R.string.lists_created_at, formatDetailDate(it, displayLocale))
            },
            lastModifiedDate?.takeIf { it.isNotBlank() }?.let {
                stringResource(R.string.lists_modified_at, formatDetailDate(it, displayLocale))
            },
        ).joinToString(" · ")
        if (timestamps.isNotEmpty()) {
            Text(
                text = timestamps,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/** Continuation hint card: "Continue Reading: Book N" (mirrors ReadListContinuationHintView). */
@Composable
private fun ContinuationHintCard(
    index: Int,
    book: Book,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.FormatListNumbered,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.readlist_continue_reading, index + 1),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Toolbar row: filter chip flow + enter multi-select. The selection actions live in the pinned
 *  bottom bar instead, so they stay reachable while the list is scrolled (mirrors
 *  BooksListViewForReadList). */
@Composable
private fun ReadListToolbar(
    selectionMode: ReadListSelectionMode?,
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
            contentType = BrowseContentType.Books,
            layout = layout,
            onLayoutChange = onLayoutChange,
            onOpenOptions = onOpenOptions,
            onApplyPreset = onApplyPreset,
            modifier = Modifier.weight(1f),
            loading = loading,
            listOrder = listOrder,
        )
        // iOS exposes two entries: online full batch selection and a separate ADMIN member editor.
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

/** Ordered book list: the index conveys the order and each row shows reading
 *  progress (mirrors the ReadList book rows). */
@Composable
private fun ReadListBookList(
    books: List<Book>,
    loading: Boolean,
    selecting: Boolean,
    selected: Set<Int>,
    layout: BrowseLayout,
    reorder: MemberReorderState?,
    onRead: (Book) -> Unit,
    onToggleSelect: (Int) -> Unit,
    onMenu: (Book) -> Unit,
) {
    if (loading && books.isEmpty()) {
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
    if (layout == BrowseLayout.List) {
        val byId = books.associateBy { it.id }
        // While a drag runs, its own order wins: a reload landing mid-gesture must not fight it.
        val ordered = reorder?.order?.mapNotNull { byId[it] } ?: books
        Column {
            ordered.forEachIndexed { index, book ->
                // Keyed by the member: the displacement animation belongs to the row that moves,
                // not to the slot it moves into.
                key(book.id) {
                    ReadListBookRow(
                        index = index,
                        book = book,
                        selected = if (selecting) book.id in selected else null,
                        onClick = {
                            if (selecting) onToggleSelect(book.id) else onRead(book)
                        },
                        onMenu = if (selecting) null else ({ onMenu(book) }),
                        reorder = reorder,
                        ids = books.map { it.id },
                    )
                }
            }
        }
        return
    }
    // Grid and large grid: the same member cards the series page uses, in list order.
    val minCell = if (layout == BrowseLayout.LargeGrid) 160 else 108
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val columns = maxOf(2, ((maxWidth + 12.dp) / (minCell.dp + 12.dp)).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            books.chunked(columns).forEach { rowBooks ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowBooks.forEach { book ->
                        BookGridCard(
                            book = book,
                            onClick = {
                                if (selecting) onToggleSelect(book.id) else onRead(book)
                            },
                            onLongClick = if (selecting) null else ({ onMenu(book) }),
                            modifier = Modifier.weight(1f),
                            selected = selecting && book.id in selected,
                        )
                    }
                    repeat(columns - rowBooks.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Read list book row: index + cover + title/pages/progress + read badge + "..." menu. */
@Composable
private fun ReadListBookRow(
    index: Int,
    book: Book,
    selected: Boolean?,
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
    reorder: MemberReorderState? = null,
    ids: List<Int> = emptyList(),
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
            .memberDragged(reorder?.draggingId == book.id, reorder?.displayOffsetY ?: 0f, displacement.value)
            .onGloballyPositioned {
                rowHeightPx = it.size.height.toFloat()
                rowTopInWindow = it.positionInWindow().y
            }
            .clickable(onClick = onClick)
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
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(24.dp),
        )
        Spacer(Modifier.width(8.dp))
        CoverArt(
            title = book.seriesTitle,
            hue = book.hue,
            stableId = book.id,
            modifier = Modifier
                .width(44.dp)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pluralStringResource(R.plurals.book_pages, book.pageCount, book.pageCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            book.progress?.let { p ->
                if (p < 1f) {
                    LinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .height(3.dp),
                    )
                }
            }
        }
        if (book.progress == 1f) {
            Text(
                text = stringResource(R.string.lists_read_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (onMenu != null) {
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.MoreHoriz, contentDescription = stringResource(R.string.common_more))
            }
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

private fun matchesReadStatus(book: Book, options: BrowseOptions): Boolean {
    val status = when {
        book.progress == 1f -> ReadStatus.Read
        book.progress != null -> ReadStatus.InProgress
        else -> ReadStatus.Unread
    }
    val states = options.readStatuses
    if (states.values.any { it == TriState.Include }) {
        return states[status] == TriState.Include
    }
    return states[status] != TriState.Exclude
}
