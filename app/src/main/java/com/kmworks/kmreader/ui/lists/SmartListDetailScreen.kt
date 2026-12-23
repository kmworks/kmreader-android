package com.kmworks.kmreader.ui.lists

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
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.glassPageContentWindowInsets
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.hasScrolled
import com.kmworks.kmreader.ui.components.glassBackdropSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.hilt.navigation.compose.hiltViewModel
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.data.SmartListDetail
import com.kmworks.kmreader.data.SmartListTarget
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.BookCardMenuActions
import com.kmworks.kmreader.ui.components.CardMenuCapabilities
import com.kmworks.kmreader.ui.components.SeriesCardMenuActions
import com.kmworks.kmreader.ui.components.bookCardMenuItems
import com.kmworks.kmreader.ui.components.seriesCardMenuItems
import com.kmworks.kmreader.ui.util.shareText
import com.kmworks.kmreader.ui.components.BookGridCard
import com.kmworks.kmreader.ui.components.BrowseFilterChipFlow
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.deviceBrowseLayoutDefault
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.DetailTitle
import com.kmworks.kmreader.ui.components.formatDetailDate
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.PersistentBrowseOptions
import com.kmworks.kmreader.ui.components.SeriesGridCard
import com.kmworks.kmreader.ui.detail.BookBatchEditSheet
import com.kmworks.kmreader.ui.detail.BookBatchMetadataRow
import com.kmworks.kmreader.ui.detail.SeriesBatchEditSheet
import kotlinx.coroutines.launch

private val WideLayoutBreakpoint = 960.dp

/** Smart list detail page (mirrors SmartListDetailView.swift + SmartListDetailWideLayoutView.swift).
 *  Data comes from the kmrs private endpoint /api/v1/smart-lists (stock Komga has no such
 *  endpoint; demo data not registered in DetailIdRegistry falls back to fake data automatically). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartListDetailScreen(
    smartList: SmartListDetail,
    onBack: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onOpenSeries: (Series) -> Unit,
    modifier: Modifier = Modifier,
    onRead: (Book) -> Unit = {},
    onReadIncognito: (Book) -> Unit = {},
    viewModel: SmartListDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    // One capability set for every card menu on this page; the shared builders own the gating.
    val cardCapabilities = CardMenuCapabilities(
        isAdmin = state.isAdmin,
        komfAvailable = state.komfAvailable,
    )
    val batchState by viewModel.batchState.collectAsState()
    val offline by viewModel.offline.collectAsState()
    LaunchedEffect(smartList.id) { viewModel.load(smartList.id) }

    val (layout, setLayout) = rememberPersistentBrowseLayout(
        "smartListDetail",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    var optionsOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var editOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    val wideListScrollState = rememberScrollState()
    val narrowListScrollState = rememberScrollState()
    // Cache-busting version for "Refresh Cover": re-requests the server cover after incrementing
    var coverVersion by remember { mutableIntStateOf(0) }
    // Long-press menus share the same capability-gated spec as the library and search tabs.
    var menuBook by remember { mutableStateOf<Book?>(null) }
    var menuSeries by remember { mutableStateOf<Series?>(null) }
    // Null means selection is off. Like iOS, Select All covers the loaded window, not server-side hits yet to page in.
    var selectedIds by remember { mutableStateOf<Set<Int>?>(null) }
    var batchAddOpen by remember { mutableStateOf(false) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchDeleteOpen by remember { mutableStateOf(false) }
    var batchEditLoading by remember { mutableStateOf(false) }
    var batchBookRows by remember { mutableStateOf<List<BookBatchMetadataRow>>(emptyList()) }
    var batchBookLoadError by remember { mutableStateOf<String?>(null) }
    var selectionResetPending by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val batchBooksLoadFailedMsg = stringResource(R.string.batch_books_load_failed)
    val actionMarkRead = stringResource(R.string.book_mark_read)
    val actionMarkUnread = stringResource(R.string.book_mark_unread)
    val actionKomfMatch = stringResource(R.string.komf_match)
    val actionEditMetadata = stringResource(R.string.menu_edit_metadata)
    val actionDeleteFiles = stringResource(R.string.selection_delete_files)
    val actionAddToCollection = stringResource(R.string.menu_add_to_collection)
    val actionAddToReadList = stringResource(R.string.menu_add_to_read_list)
    val actionAnalyze = stringResource(R.string.menu_analyze)
    val actionRefreshMetadata = stringResource(R.string.menu_refresh_metadata)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }
    val reportActionFailure: (String) -> Unit = { action ->
        scope.launch {
            @Suppress("LocalContextGetResourceValueCall")
            snackbarHostState.showSnackbar(context.getString(R.string.common_action_failed_retry, action))
        }
    }

    // Prefer real data; fall back to fake data when the endpoint/session is unavailable
    val display = smartList.copy(
        name = state.name ?: smartList.name,
        summary = state.summary ?: smartList.summary,
        target = state.target ?: smartList.target,
        modifiedLabel = state.modifiedLabel ?: smartList.modifiedLabel,
    )
    // A smart list is book-typed or series-typed server-side, so its panel is the matching one.
    val contentType = if (display.target == SmartListTarget.Book) BrowseContentType.Books else BrowseContentType.Series
    // Missing baselines disable only per-book fields. Shared edits still target every selected DTO id,
    // and a retry replaces the partial result in place without dismissing the editor or discarding edits.
    val loadBatchBookMetadata: (Set<Int>, Boolean) -> Unit = { selection, openEditor ->
        if (!batchEditLoading) {
            if (viewModel.selectedBookDtoIds(selection).isEmpty()) {
                if (openEditor) reportActionFailure(actionEditMetadata)
            } else {
                if (openEditor) {
                    batchBookRows = emptyList()
                    batchBookLoadError = null
                }
                batchEditLoading = true
                scope.launch {
                    val result = viewModel.loadSelectedBookMetadata(selection)
                    batchEditLoading = false
                    if (selectedIds == selection &&
                        display.target == SmartListTarget.Book &&
                        !offline &&
                        !batchState.isRunning
                    ) {
                        batchBookRows = result.rows
                        batchBookLoadError = batchBooksLoadFailedMsg.takeIf { result.failedIds.isNotEmpty() }
                        if (openEditor) batchEditOpen = true
                    } else if (openEditor && selectedIds == selection && !offline && !batchState.isRunning) {
                        reportActionFailure(actionEditMetadata)
                    }
                }
            }
        }
    }
    // The panel of the matching type owns its sort vocabulary (a series list defaults to 标题, not 卷号).
    val options by viewModel.browseOptions.collectAsState()
    // Book- and series-typed smart lists own separate panels, like the two library tabs.
    PersistentBrowseOptions(
        scope = if (contentType == BrowseContentType.Series) {
            BrowseOptionsScope.SmartListSeries
        } else {
            BrowseOptionsScope.SmartListBooks
        },
        options = options,
        onOptionsChange = viewModel::setBrowseOptions,
    )
    val books = state.books ?: emptyList()
    val series = state.series ?: emptyList()
    val loadedIds = if (display.target == SmartListTarget.Book) books.map { it.id } else series.map { it.id }
    LaunchedEffect(loadedIds) {
        val visibleIds = loadedIds.toSet()
        selectedIds = selectedIds?.let { it.intersect(visibleIds) }
    }
    val selectionBottomReserve = if (selectedIds != null) 112.dp else 0.dp
    val toggleSelected: (Int) -> Unit = { id ->
        selectedIds = selectedIds?.let { selected -> if (id in selected) selected - id else selected + id }
    }
    val resetSelection: () -> Unit = {
        selectedIds = null
        batchAddOpen = false
        batchEditOpen = false
        batchDeleteOpen = false
        batchBookRows = emptyList()
        batchBookLoadError = null
    }
    // A same-query write revalidation temporarily clears state.search. Keep the last settled document so that
    // this loading transit does not look like a new smart-list query and discard failed-only retry selection.
    var selectionSearch by remember(smartList.id) { mutableStateOf(state.search) }
    LaunchedEffect(state.search) {
        state.search?.let { selectionSearch = it }
    }
    LaunchedEffect(smartList.id, state.instanceKey, selectionSearch, state.target, options) {
        if (batchState.isRunning) {
            selectionResetPending = true
        } else {
            selectionResetPending = false
            resetSelection()
        }
    }
    LaunchedEffect(batchState.isRunning) {
        if (!batchState.isRunning && selectionResetPending) {
            selectionResetPending = false
            resetSelection()
        }
    }
    LaunchedEffect(offline, batchState.isRunning) {
        // Never yank the active controller's selection; once it settles, offline mode leaves nothing to retry here.
        if (offline && !batchState.isRunning) resetSelection()
    }
    LaunchedEffect(state.isAdmin, batchState.isRunning) {
        if (!state.isAdmin && !batchState.isRunning) resetSelection()
    }

    // The frosted bar floats inside the page box instead of occupying a Scaffold slot, so the page
    // scrolls underneath it and whatever passes under the row is frosted (same as the tab roots).
    val barHazeState = rememberHazeState()
    val railScrollState = rememberScrollState()

    Scaffold(
        modifier = modifier,
        // Keep the page under the status bar: the Scaffold inset would clip every scroller at the
        // status bar and leave the bar's top strip without a backdrop (a hard seam).
        contentWindowInsets = glassPageContentWindowInsets(),
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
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
                    if (selectedIds == null && state.isAdmin && state.hasSession && state.hasRealSmartList &&
                        !offline && loadedIds.isNotEmpty()
                    ) {
                        GlassActionButton(onClick = { selectedIds = emptySet() }, hazeState = barHazeState) {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = stringResource(R.string.detail_multi_select),
                            )
                        }
                    }
                    Box {
                        GlassActionButton(onClick = { menuOpen = true }, hazeState = barHazeState) {
                            Icon(Icons.Filled.MoreHoriz, contentDescription = stringResource(R.string.common_more))
                        }
                        KmDropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            if (state.canManage) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.common_edit)) },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        editOpen = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_refresh_cover)) },
                                leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    coverVersion++
                                },
                            )
                            // Sharing (kmrs extension, admin-only): visibility + sharee picker.
                            // Only server-side real smart lists have a body to update.
                            if (state.isAdmin && state.hasRealSmartList) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.smartlist_share_title)) },
                                    leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        shareOpen = true
                                    },
                                )
                            }
                            // Only server-side real smart lists can be deleted; the local fallback
                            // data has nothing to delete, so the item is hidden
                            if (state.canManage && state.hasRealSmartList) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.smartlist_delete), color = MaterialTheme.colorScheme.error) },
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
                    }
                },
            )
            val coverHue = if (display.target == SmartListTarget.Book) {
                books.firstOrNull()?.hue
            } else {
                series.firstOrNull()?.hue
            } ?: 210f
            if (maxWidth >= WideLayoutBreakpoint) {
                // Wide layout: left info column (maxOf(maxWidth*0.382f, 340.dp)) + right
                // hit grid, scrolling independently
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
                        SmartListHero(
                            display,
                            state.visibility,
                            coverHue,
                            stableId = smartList.id,
                            centered = false,
                            createdLabel = state.createdLabel,
                            coverVersion = coverVersion,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(wideListScrollState)
                            .padding(
                                top = glassTopBarTopPadding() + 8.dp,
                                bottom = 8.dp + selectionBottomReserve,
                            ),
                    ) {
                        SmartListToolbar(
                            options = options,
                            loading = state.loading,
                            contentType = contentType,
                            layout = layout,
                            onLayoutChange = { setLayout(it) },
                            onOpenOptions = { optionsOpen = true },
                            onApplyPreset = { viewModel.setBrowseOptions(it.options) },
                        )
                        SmartListContent(
                            smartList = display,
                            books = books,
                            series = series,
                            loading = state.loading,
                            layout = layout,
                            onReadBook = onRead,
                            onBookLongClick = { menuBook = it },
                            onSeriesLongClick = { menuSeries = it },
                            onOpenSeries = onOpenSeries,
                            selectedIds = selectedIds,
                            onToggleSelected = toggleSelected,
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
                        .padding(
                            top = glassTopBarTopPadding() + 16.dp,
                            bottom = 16.dp + selectionBottomReserve,
                        ),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        SmartListHero(
                            display,
                            state.visibility,
                            coverHue,
                            stableId = smartList.id,
                            centered = true,
                            createdLabel = state.createdLabel,
                            coverVersion = coverVersion,
                        )
                    }
                    SmartListToolbar(
                        options = options,
                        loading = state.loading,
                        contentType = contentType,
                        layout = layout,
                        onLayoutChange = { setLayout(it) },
                        onOpenOptions = { optionsOpen = true },
                        onApplyPreset = { viewModel.setBrowseOptions(it.options) },
                    )
                    SmartListContent(
                        smartList = display,
                        books = books,
                        series = series,
                        loading = state.loading,
                        layout = layout,
                        onReadBook = onRead,
                        onBookLongClick = { menuBook = it },
                        onSeriesLongClick = { menuSeries = it },
                        onOpenSeries = onOpenSeries,
                        selectedIds = selectedIds,
                        onToggleSelected = toggleSelected,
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
            selectedIds?.let { selection ->
                BatchSelectionToolbar(
                    selectedCount = selection.size,
                    totalCount = loadedIds.size,
                    overallTotalCount = state.total,
                    operationState = batchState,
                    addToListLabel = stringResource(
                        if (display.target == SmartListTarget.Series) {
                            R.string.menu_add_to_collection
                        } else {
                            R.string.menu_add_to_read_list
                        },
                    ),
                    onSelectAll = {
                        selectedIds = if (selection.size == loadedIds.size && loadedIds.isNotEmpty()) {
                            emptySet()
                        } else {
                            loadedIds.toSet()
                        }
                    },
                    onMarkRead = {
                        val started = viewModel.markSelected(selection, read = true) { failed ->
                            selectedIds = failed.takeIf { it.isNotEmpty() }
                        }
                        if (!started) reportActionFailure(actionMarkRead)
                    },
                    onMarkUnread = {
                        val started = viewModel.markSelected(selection, read = false) { failed ->
                            selectedIds = failed.takeIf { it.isNotEmpty() }
                        }
                        if (!started) reportActionFailure(actionMarkUnread)
                    },
                    onAddToList = {
                        if (selection.isNotEmpty()) {
                            viewModel.ensureBatchListsLoaded()
                            batchAddOpen = true
                        }
                    },
                    onEditMetadata = {
                        if (selection.isNotEmpty() && !batchEditLoading) {
                            if (display.target == SmartListTarget.Book) {
                                loadBatchBookMetadata(selection, true)
                            } else {
                                batchEditOpen = true
                            }
                        }
                    },
                    onKomfMatch = if (display.target == SmartListTarget.Series && state.komfAvailable) {
                        {
                            val started = viewModel.matchSelectedWithKomf(selection) { failed ->
                                selectedIds = failed.takeIf { it.isNotEmpty() }
                            }
                            if (!started) reportActionFailure(actionKomfMatch)
                        }
                    } else {
                        null
                    },
                    onDeleteFiles = if (state.isAdmin) {
                        { if (selection.isNotEmpty()) batchDeleteOpen = true }
                    } else {
                        null
                    },
                    onCancel = resetSelection,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(2f),
                )
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = selectionBottomReserve + 8.dp)
                    .zIndex(3f),
            )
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
            initialOptions = options,
            onConfirm = { viewModel.setBrowseOptions(it) },
            onDismiss = { optionsOpen = false },
            contentType = contentType,
            downloadFilterEnabled = state.hasSession,
        )
    }
    if (batchAddOpen) {
        val ids = selectedIds.orEmpty()
        val orderedIds = loadedIds.filter { it in ids }
        AddToListSheet(
            collections = if (display.target == SmartListTarget.Series) state.collections.orEmpty() else emptyList(),
            readLists = if (display.target == SmartListTarget.Book) state.readLists.orEmpty() else emptyList(),
            alreadyInIds = viewModel.listsAlreadyContaining(ids),
            selection = if (display.target == SmartListTarget.Series) {
                ListSelection(seriesIds = orderedIds)
            } else {
                ListSelection(bookIds = orderedIds)
            },
            onCreateCollection = if (display.target == SmartListTarget.Series) {
                viewModel::createCollectionEntry
            } else {
                null
            },
            onCreateReadList = if (display.target == SmartListTarget.Book) {
                viewModel::createReadListEntry
            } else {
                null
            },
            onSelect = { entry ->
                val started = if (display.target == SmartListTarget.Series) {
                    viewModel.addSelectedSeriesToCollection(entry, ids) { failed ->
                        selectedIds = failed.takeIf { it.isNotEmpty() }
                    }
                } else {
                    viewModel.addSelectedBooksToReadList(entry, ids) { failed ->
                        selectedIds = failed.takeIf { it.isNotEmpty() }
                    }
                }
                if (!started) {
                    reportActionFailure(
                        if (display.target == SmartListTarget.Series) actionAddToCollection else actionAddToReadList,
                    )
                }
                batchAddOpen = false
            },
            onDismiss = { batchAddOpen = false },
        )
    }
    if (batchEditOpen) {
        val ids = selectedIds.orEmpty()
        if (display.target == SmartListTarget.Book) {
            val selectedBookIds = viewModel.selectedBookDtoIds(ids)
            BookBatchEditSheet(
                books = batchBookRows,
                selectedBookIds = selectedBookIds,
                saving = batchState.isRunning,
                completedCount = batchState.completedCount,
                totalCount = if (batchState.isRunning) batchState.totalCount else selectedBookIds.size,
                loadError = batchBookLoadError,
                onRetryLoad = { loadBatchBookMetadata(ids, false) },
                onSave = { bodies ->
                    val started = viewModel.updateSelectedBookMetadata(ids, bodies) { failed ->
                        selectedIds = failed.takeIf { it.isNotEmpty() }
                        batchEditOpen = false
                    }
                    if (!started) {
                        reportActionFailure(actionEditMetadata)
                        batchEditOpen = false
                    }
                },
                onDismiss = { batchEditOpen = false },
            )
        } else {
            SeriesBatchEditSheet(
                seriesIds = viewModel.selectedSeriesDtoIds(ids),
                saving = batchState.isRunning,
                completedCount = batchState.completedCount,
                totalCount = if (batchState.isRunning) batchState.totalCount else ids.size,
                onSave = { body ->
                    val started = viewModel.updateSelectedSeriesMetadata(ids, body) { failed ->
                        selectedIds = failed.takeIf { it.isNotEmpty() }
                        batchEditOpen = false
                    }
                    if (!started) {
                        reportActionFailure(actionEditMetadata)
                        batchEditOpen = false
                    }
                },
                onDismiss = { batchEditOpen = false },
            )
        }
    }
    if (batchDeleteOpen) {
        val ids = selectedIds.orEmpty()
        ConfirmDeleteDialog(
            title = stringResource(
                if (display.target == SmartListTarget.Series) {
                    R.string.selection_delete_series_title
                } else {
                    R.string.selection_delete_books_title
                },
            ),
            message = stringResource(R.string.selection_delete_files_message, ids.size),
            onConfirm = {
                val started = viewModel.deleteSelected(ids) { failed ->
                    selectedIds = failed.takeIf { it.isNotEmpty() }
                }
                if (!started) reportActionFailure(actionDeleteFiles)
            },
            onDismiss = { batchDeleteOpen = false },
        )
    }
    menuBook?.let { book ->
        val ids = setOf(book.id)
        ContextMenuSheet(
            items = bookCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = book.progress != null,
                completed = book.progress == 1f,
                actions = BookCardMenuActions(
                    onRead = { onRead(book) },
                    onReadIncognito = { onReadIncognito(book) },
                    onOpenDetails = { onOpenBook(book) },
                    onMarkRead = {
                        if (!viewModel.markSelected(ids, true) {}) reportActionFailure(actionMarkRead)
                    },
                    onMarkUnread = {
                        if (!viewModel.markSelected(ids, false) {}) reportActionFailure(actionMarkUnread)
                    },
                    onAddToReadList = {
                        selectedIds = ids
                        viewModel.ensureBatchListsLoaded()
                        batchAddOpen = true
                    },
                    onEdit = {
                        selectedIds = ids
                        loadBatchBookMetadata(ids, true)
                    },
                    onAnalyze = {
                        viewModel.analyzeBook(book.id) { ok ->
                            if (!ok) reportActionFailure(actionAnalyze)
                        }
                    },
                    onRefresh = {
                        viewModel.refreshBookMetadata(book.id) { ok ->
                            if (!ok) reportActionFailure(actionRefreshMetadata)
                        }
                    },
                    onShare = { viewModel.bookWebUrl(book.id)?.let { shareText(context, it) } },
                    onDelete = {
                        selectedIds = ids
                        batchDeleteOpen = true
                    },
                ),
            ),
            onDismiss = { menuBook = null },
        )
    }
    menuSeries?.let { series ->
        val ids = setOf(series.id)
        ContextMenuSheet(
            items = seriesCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = series.progress != null,
                completed = series.unreadCount == 0,
                actions = SeriesCardMenuActions(
                    onMarkRead = {
                        if (!viewModel.markSelected(ids, true) {}) reportActionFailure(actionMarkRead)
                    },
                    onMarkUnread = {
                        if (!viewModel.markSelected(ids, false) {}) reportActionFailure(actionMarkUnread)
                    },
                    onAddToCollection = {
                        selectedIds = ids
                        viewModel.ensureBatchListsLoaded()
                        batchAddOpen = true
                    },
                    onEdit = {
                        selectedIds = ids
                        batchEditOpen = true
                    },
                    onAnalyze = {
                        viewModel.analyzeSeries(series.id) { ok ->
                            if (!ok) reportActionFailure(actionAnalyze)
                        }
                    },
                    onRefresh = {
                        viewModel.refreshSeriesMetadata(series.id) { ok ->
                            if (!ok) reportActionFailure(actionRefreshMetadata)
                        }
                    },
                    onKomfMatch = {
                        if (!viewModel.matchSelectedWithKomf(ids) {}) reportActionFailure(actionKomfMatch)
                    },
                    onShare = { viewModel.seriesWebUrl(series.id)?.let { shareText(context, it) } },
                    onDelete = {
                        selectedIds = ids
                        batchDeleteOpen = true
                    },
                ),
            ),
            onDismiss = { menuSeries = null },
        )
    }
    if (deleteConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.lists_delete_item_title, stringResource(R.string.smartlist_title)),
            message = stringResource(R.string.smartlist_delete_message, display.name),
            onConfirm = {
                deleteConfirm = false
                viewModel.delete { onBack() }
            },
            onDismiss = { deleteConfirm = false },
        )
    }
    if (shareOpen) {
        SmartListShareSheet(
            stableId = smartList.id,
            onDismiss = { shareOpen = false },
            onSaved = { shareOpen = false },
        )
    }
    if (editOpen) {
        // Filters are seeded from the stored search document; save passes a document back only when the
        // user changed full text or library scope (null keeps the stored document untouched).
        SmartListEditSheet(
            onSave = { name, summary, _, search, visibility, sharedWithUserIds ->
                viewModel.save(
                    name = name,
                    summary = summary,
                    search = search,
                    visibility = visibility,
                    sharedWithUserIds = sharedWithUserIds,
                ) { ok ->
                    // Keep the editor open when saving fails, to avoid silently losing changes
                    if (ok) editOpen = false
                }
            },
            onDismiss = { editOpen = false },
            initialName = display.name,
            initialSummary = display.summary ?: "",
            initialTarget = display.target,
            initialSearch = state.search,
            initialVisibility = state.visibility,
            initialSharedWithUserIds = state.sharedWithUserIds,
            isEdit = true,
            onDelete = if (state.canManage && state.hasRealSmartList) {
                {
                    editOpen = false
                    deleteConfirm = true
                }
            } else {
                null
            },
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

/** Hero: cover + title + target/visibility + full summary + localized timestamps. */
@Composable
private fun SmartListHero(
    display: SmartListDetail,
    visibility: String,
    coverHue: Float,
    centered: Boolean,
    stableId: Int? = null,
    createdLabel: String? = null,
    coverVersion: Int = 0,
) {
    val displayLocale = LocalConfiguration.current.locales[0]
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        // Cover = /api/v1/smart-lists/{id}/thumbnail (kmrs endpoint): a 2:3 collage, so the frame
        // keeps the cover shape instead of cropping it to a square.
        CoverArt(
            title = display.name,
            hue = coverHue,
            stableId = stableId,
            coverVersion = coverVersion,
            modifier = Modifier
                .width(168.dp)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
        )
        Spacer(Modifier.height(16.dp))
        DetailTitle(title = display.name, centered = centered)
        val target = stringResource(
            if (display.target == SmartListTarget.Book) R.string.browse_scope_books else R.string.common_series,
        )
        val visibilityLabel = when (visibility.uppercase()) {
            SmartListVisibilityPublic -> stringResource(R.string.smartlist_visibility_public)
            SmartListVisibilityShared -> stringResource(R.string.smartlist_visibility_shared)
            else -> null
        }
        Text(
            text = listOfNotNull(target, visibilityLabel).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        display.summary?.takeIf { it.isNotEmpty() }?.let {
            SelectionContainer {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        val timestamps = listOfNotNull(
            createdLabel?.takeIf { it.isNotBlank() }?.let {
                stringResource(R.string.lists_created_at, formatDetailDate(it, displayLocale))
            },
            display.modifiedLabel.takeIf { it.isNotBlank() }?.let {
                stringResource(R.string.lists_modified_at, formatDetailDate(it, displayLocale))
            },
        ).joinToString(" · ")
        if (timestamps.isNotBlank()) {
            Text(
                text = timestamps,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/** Toolbar row: filter chip flow (mirrors the filter row of SmartListBooksListView /
 *  SmartListSeriesListView). Membership itself stays server-defined; batch actions operate on its hits. */
@Composable
private fun SmartListToolbar(
    options: BrowseOptions,
    loading: Boolean,
    contentType: BrowseContentType,
    layout: BrowseLayout,
    onLayoutChange: (BrowseLayout) -> Unit,
    onOpenOptions: () -> Unit,
    onApplyPreset: (com.kmworks.kmreader.data.SavedFilter) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BrowseFilterChipFlow(
            options = options,
            contentType = contentType,
            layout = layout,
            onLayoutChange = onLayoutChange,
            onOpenOptions = onOpenOptions,
            onApplyPreset = onApplyPreset,
            modifier = Modifier.weight(1f),
            loading = loading,
        )
    }
}

/** Hit content grid: renders book or series cards by target type (mirrors the hit
 *  area of the Smart List detail). */
@Composable
private fun SmartListContent(
    smartList: SmartListDetail,
    books: List<Book>,
    series: List<Series>,
    loading: Boolean,
    layout: BrowseLayout,
    onReadBook: (Book) -> Unit,
    onBookLongClick: (Book) -> Unit,
    onSeriesLongClick: (Series) -> Unit,
    onOpenSeries: (Series) -> Unit,
    selectedIds: Set<Int>?,
    onToggleSelected: (Int) -> Unit,
) {
    val itemsEmpty = if (smartList.target == SmartListTarget.Book) books.isEmpty() else series.isEmpty()
    if (loading && itemsEmpty) {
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
    val minCell = if (layout == BrowseLayout.LargeGrid) 160 else 108
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val columns = maxOf(2, ((maxWidth + 12.dp) / (minCell.dp + 12.dp)).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (smartList.target == SmartListTarget.Book) {
                books.chunked(columns).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rowItems.forEach { book ->
                            BookGridCard(
                                book = book,
                                onClick = {
                                    if (selectedIds != null) onToggleSelected(book.id) else onReadBook(book)
                                },
                                onLongClick = if (selectedIds == null) {
                                    { onBookLongClick(book) }
                                } else {
                                    null
                                },
                                modifier = Modifier.weight(1f),
                                selected = selectedIds?.contains(book.id) == true,
                            )
                        }
                        repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else {
                series.chunked(columns).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rowItems.forEach { item ->
                            SeriesGridCard(
                                series = item,
                                onClick = {
                                    if (selectedIds != null) onToggleSelected(item.id) else onOpenSeries(item)
                                },
                                onLongClick = if (selectedIds == null) {
                                    { onSeriesLongClick(item) }
                                } else {
                                    null
                                },
                                modifier = Modifier.weight(1f),
                                selected = selectedIds?.contains(item.id) == true,
                            )
                        }
                        repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
