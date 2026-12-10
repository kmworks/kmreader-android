package com.kmworks.kmreader.ui.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassFilterButton
import com.kmworks.kmreader.ui.components.activeFilterLabels
import com.kmworks.kmreader.ui.components.ActiveFilterChipsRow
import com.kmworks.kmreader.ui.components.LibraryScopeButton
import com.kmworks.kmreader.ui.components.QueryLoadingAction
import com.kmworks.kmreader.ui.components.isLoading
import com.kmworks.kmreader.ui.components.rememberQueryLoadingController
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.glassPageContentWindowInsets
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.glassBackdropSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.DashboardSection
import com.kmworks.kmreader.data.ReadListsInProgressSectionId
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.BookGridCard
import com.kmworks.kmreader.ui.components.resolveLibraryScopeIds
import com.kmworks.kmreader.ui.components.BookListRow
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.ContextMenuItem
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.LibraryPinSheet
import com.kmworks.kmreader.ui.components.deviceBrowseLayoutDefault
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.SeriesGridCard
import com.kmworks.kmreader.ui.components.subtitleText
import com.kmworks.kmreader.ui.detail.BookBatchEditSheet
import com.kmworks.kmreader.ui.detail.BookBatchMetadataRow
import com.kmworks.kmreader.ui.detail.SeriesBatchEditSheet
import com.kmworks.kmreader.ui.lists.AddToListSheet
import com.kmworks.kmreader.ui.lists.ListSelection
import kotlinx.coroutines.launch

/**
 * Section detail page ("More" destination): adaptive grid/list with three-way layout
 * cycling, library scope menu and browse-options filter sheet. Shares the dashboard's view
 * model (AppRoot hands both the tab's instance), so the page paints the items the strip
 * already loaded and either destination grows the same feed — no page-0 refetch on entry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardSectionDetailScreen(
    section: DashboardSection<out Any>,
    onBack: () -> Unit,
    onOpenSeries: (Series) -> Unit,
    onOpenBook: (Book) -> Unit = {},
    onReadBook: (Book, incognito: Boolean) -> Unit = { _, _ -> },
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    // Large grid on tablets, the normal grid on phones
    val (layout, setLayout) = rememberPersistentBrowseLayout(
        "dashboardSection",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    var scopeMenuOpen by remember { mutableStateOf(false) }
    var actionsMenuOpen by remember { mutableStateOf(false) }
    var showPinSheet by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    val detail by viewModel.state.collectAsStateWithLifecycle()
    // This More page owns its scope independently of the home dashboard and of the next visit.
    var detailScope by remember(section.id) { mutableStateOf(detail.libraryScope) }
    // More-page overlays are independent: only an active overlay replaces the shared native rows.
    val overlay = detail.sectionOverlays[section.id]
    @Suppress("UNCHECKED_CAST")
    val liveSection = if (overlay != null) {
        (section as DashboardSection<Any>).copy(items = overlay.items)
    } else {
        detail.sections?.firstOrNull { it.id == section.id } ?: section
    }
    val items = liveSection.items
    val paging = overlay?.paging ?: detail.sectionPaging[section.id]
    val hasMore = paging?.hasMore == true
    val loadingMore = paging?.loadingMore == true
    // The continuations section has no paged feed; its "More" page says so instead of spinning.
    val unsupported = section.id == ReadListsInProgressSectionId
    // A dashboard section is either books or series (its id says which, the loaded items confirm it),
    // so its panel — and its default sort vocabulary — is the matching one.
    val sectionContentType = when {
        liveSection.items.firstOrNull() is Series -> BrowseContentType.Series
        liveSection.items.firstOrNull() is Book -> BrowseContentType.Books
        section.id.contains("Series", ignoreCase = true) -> BrowseContentType.Series
        else -> BrowseContentType.Books
    }
    // Keyed on the type: the first frame guesses from the section id, and the options must follow
    // that guess when the loaded items confirm (or correct) it.
    var options by remember(sectionContentType) { mutableStateOf(defaultBrowseOptions(sectionContentType)) }
    val queryLoading = rememberQueryLoadingController(detail.loading)
    val changeScope: (String) -> Unit = { next ->
        if (next != detailScope) {
            queryLoading.action = QueryLoadingAction.Scope
            detailScope = next
            viewModel.setSectionLibraryScope(section.id, next)
        }
    }
    DisposableEffect(section.id) {
        onDispose { viewModel.clearSectionBrowseOverlay(section.id) }
    }
    val hasCustomOptions = options != defaultBrowseOptions(sectionContentType) || detailScope != detail.libraryScope
    var menuBook by remember { mutableStateOf<Book?>(null) }

    val books = items.filterIsInstance<Book>()
    val seriesItems = items.filterIsInstance<Series>()
    val loadedIds = when (sectionContentType) {
        BrowseContentType.Books -> books.map { it.id }
        BrowseContentType.Series -> seriesItems.map { it.id }
    }
    // Null means selection mode is off; an empty set means it is on with no checked rows. Only this
    // loaded window participates, exactly like the iOS Dashboard section selection (PR #1343).
    var selectedIds by remember { mutableStateOf<Set<Int>?>(null) }
    var batchAddOpen by remember { mutableStateOf(false) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchDeleteOpen by remember { mutableStateOf(false) }
    var batchEditLoading by remember { mutableStateOf(false) }
    var batchBookRows by remember { mutableStateOf<List<BookBatchMetadataRow>>(emptyList()) }
    var batchBookIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var batchBookLoadError by remember { mutableStateOf<String?>(null) }
    var clearSelectionAfterBatch by remember { mutableStateOf(false) }
    val batchState by viewModel.batchState.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    // This pushed page covers the tab capsule; its selection bar must use the real bottom, not tab-nav space.
    val selectionBottomReserve = if (selectedIds != null) 112.dp else 0.dp
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actionMarkRead = stringResource(R.string.book_mark_read)
    val actionMarkUnread = stringResource(R.string.book_mark_unread)
    val actionEditMetadata = stringResource(R.string.menu_edit_metadata)
    val batchBooksLoadFailedMessage = stringResource(R.string.batch_books_load_failed)
    val actionKomfMatch = stringResource(R.string.komf_match)
    val actionDeleteFiles = stringResource(R.string.selection_delete_files)
    val actionAddToCollection = stringResource(R.string.menu_add_to_collection)
    val actionAddToReadList = stringResource(R.string.menu_add_to_read_list)

    fun clearSelection() {
        selectedIds = null
        clearSelectionAfterBatch = false
        batchAddOpen = false
        batchEditOpen = false
        batchDeleteOpen = false
        batchEditLoading = false
        batchBookRows = emptyList()
        batchBookIds = emptyList()
        batchBookLoadError = null
    }

    fun finishBatchSelection(remaining: Set<Int>) {
        val current = remaining.filter { it in loadedIds }.toSet()
        selectedIds = current.takeIf { it.isNotEmpty() }
    }

    fun toggleSelected(id: Int) {
        selectedIds = selectedIds?.let { selected -> if (id in selected) selected - id else selected + id }
    }

    val reportActionFailure: (String) -> Unit = { action ->
        scope.launch {
            @Suppress("LocalContextGetResourceValueCall")
            snackbarHostState.showSnackbar(context.getString(R.string.common_action_failed_retry, action))
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }
    // A new route, scope, filter/content type or session owns a new selection. If one arrives during a
    // sequential write, defer the reset rather than letting the old request publish into the new query.
    LaunchedEffect(section.id, detail.libraryScope, options, sectionContentType, detail.hasSession, detail.contentKey) {
        if (selectedIds != null) {
            if (batchState.isRunning) clearSelectionAfterBatch = true else clearSelection()
        }
    }
    // Appending a page enlarges the loaded-window selection domain; it must not cancel the mode.
    // Only rows that actually disappeared are removed from the checked set.
    LaunchedEffect(loadedIds) {
        val visibleIds = loadedIds.toSet()
        selectedIds = selectedIds?.let { it.intersect(visibleIds) }
    }
    LaunchedEffect(offline, batchState.isRunning) {
        if (!batchState.isRunning && (offline || clearSelectionAfterBatch)) clearSelection()
    }
    LaunchedEffect(detail.isAdmin, batchState.isRunning) {
        if (!detail.isAdmin && !batchState.isRunning) clearSelection()
    }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val listShouldLoadMore by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }
    }
    val gridShouldLoadMore by remember(gridState) {
        derivedStateOf {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }
    }
    val shouldLoadMore = if (layout == BrowseLayout.List) listShouldLoadMore else gridShouldLoadMore
    LaunchedEffect(shouldLoadMore, hasMore, detail.loading, loadingMore) {
        if (shouldLoadMore && hasMore && !detail.loading && !loadingMore) {
            viewModel.loadMoreSection(section.id)
        }
    }

    // The frosted bar floats inside the page box instead of occupying a Scaffold slot, so the page
    // scrolls underneath it and whatever passes under the row is frosted (same as the tab roots).
    val barHazeState = rememberHazeState()

    // The content box has to start under the status bar: if the Scaffold insets it instead, the
    // scrollers stop at the status bar and the bar has no backdrop for that strip (hard seam).
    Scaffold(contentWindowInsets = glassPageContentWindowInsets()) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            GlassTopBar(
                title = section.title,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f),
                sheetVisible = false,
                hazeState = barHazeState,
                showTitle = false,
                navigationIcon = {
                    GlassActionButton(onClick = onBack, hazeState = barHazeState) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
                actions = {
                    // library scope menu (aligned with LibraryScopeMenu). On My Device there is one library, so
                    // the switch is hidden rather than opening onto a single choice.
                    if (!detail.isLocal) Box {
                        LibraryScopeButton(
                            scope = detailScope,
                            pinnedIds = detail.pinnedIds,
                            libraryCount = detail.libraries.size,
                            contentDescription = stringResource(R.string.dashboard_library_scope),
                            loading = queryLoading.isLoading(QueryLoadingAction.Scope, detail.loading || overlay?.loading == true),
                            hazeState = barHazeState,
                            onClick = { scopeMenuOpen = true },
                            crossfadeLabel = "dashboardSectionScopeIcon",
                        )
                        KmDropdownMenu(
                            expanded = scopeMenuOpen,
                            onDismissRequest = { scopeMenuOpen = false },
                        ) {
                            // Aligned with iOS LibraryScopeMenu: Pinned (when any pinned) / All Libraries / single library / pin editing
                            if (detail.pinnedIds.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.dashboard_scope_pinned)) },
                                    onClick = {
                                        changeScope(AppSettingsStore.SCOPE_PINNED)
                                        scopeMenuOpen = false
                                    },
                                    trailingIcon = {
                                        if (detailScope == AppSettingsStore.SCOPE_PINNED) {
                                            Icon(Icons.Filled.Check, contentDescription = null)
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_all_libraries)) },
                                onClick = {
                                    changeScope(AppSettingsStore.SCOPE_ALL)
                                    scopeMenuOpen = false
                                },
                                trailingIcon = {
                                    if (detailScope == AppSettingsStore.SCOPE_ALL) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    }
                                },
                            )
                            detail.libraries.forEach { library ->
                                val libraryScope = AppSettingsStore.scopeForLibrary(library.id)
                                DropdownMenuItem(
                                    text = { Text(library.name) },
                                    onClick = {
                                        changeScope(libraryScope)
                                        scopeMenuOpen = false
                                    },
                                    trailingIcon = {
                                        if (detailScope == libraryScope) {
                                            Icon(Icons.Filled.Check, contentDescription = null)
                                        }
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.dashboard_pin_libraries)) },
                                onClick = {
                                    scopeMenuOpen = false
                                    showPinSheet = true
                                },
                            )
                        }
                    }
                    if (!unsupported && section.id != "onDeck") {
                        GlassFilterButton(
                            onClick = { showOptions = true },
                            hazeState = barHazeState,
                            activeCount = options.activeFilterLabels(sectionContentType).size,
                            loading = queryLoading.isLoading(QueryLoadingAction.Filter, detail.loading || overlay?.loading == true),
                        )
                    }
                    Box {
                        GlassActionButton(
                            onClick = { actionsMenuOpen = true },
                            hazeState = barHazeState,
                            enabled = !batchState.isRunning,
                        ) {
                            Icon(
                                Icons.Filled.MoreHoriz,
                                contentDescription = stringResource(R.string.common_more),
                            )
                        }
                        KmDropdownMenu(
                            expanded = actionsMenuOpen,
                            onDismissRequest = { actionsMenuOpen = false },
                        ) {
                            listOf(BrowseLayout.LargeGrid, BrowseLayout.Grid, BrowseLayout.List).forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.labelRes)) },
                                    leadingIcon = { Icon(option.icon, contentDescription = null) },
                                    onClick = {
                                        actionsMenuOpen = false
                                        setLayout(option)
                                    },
                                )
                            }
                            if (selectedIds == null && detail.isAdmin && detail.hasSession && !offline &&
                                !unsupported && loadedIds.isNotEmpty()
                            ) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.detail_multi_select)) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.CheckCircle, contentDescription = null)
                                    },
                                    onClick = {
                                        actionsMenuOpen = false
                                        selectedIds = emptySet()
                                    },
                                )
                            }
                        }
                    }
                },
            )
            when (layout) {
                BrowseLayout.List -> LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .glassBackdropSource(barHazeState),
                    contentPadding = PaddingValues(
                        top = glassTopBarTopPadding() + 8.dp,
                        bottom = 8.dp + selectionBottomReserve,
                    ),
                ) {
                    item(key = "active-filter-chips") {
                        ActiveFilterChipsRow(
                            options = options,
                            contentType = sectionContentType,
                            onOpenOptions = { showOptions = true },
                        )
                    }
                    items(books, key = { it.id }) { book ->
                        BookListRow(
                            book = book,
                            onClick = {
                                if (selectedIds != null) toggleSelected(book.id) else onReadBook(book, false)
                            },
                            onLongClick = if (selectedIds == null) ({ menuBook = book }) else null,
                            selected = selectedIds?.contains(book.id) == true,
                        )
                    }
                    items(seriesItems, key = { it.id }) { series ->
                        SeriesListRow(
                            series = series,
                            onClick = {
                                if (selectedIds != null) toggleSelected(series.id) else onOpenSeries(series)
                            },
                            selected = selectedIds?.contains(series.id) == true,
                        )
                    }
                    if (hasMore) {
                        item(key = "load-more") { LoadMoreRow() }
                    }
                }

                else -> LazyVerticalGrid(
                    // grid / largeGrid: adaptive columns sized from the layout card width
                    columns = GridCells.Adaptive(minSize = if (layout == BrowseLayout.LargeGrid) 152.dp else 110.dp),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .glassBackdropSource(barHazeState),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = glassTopBarTopPadding() + 16.dp,
                        end = 16.dp,
                        bottom = 16.dp + selectionBottomReserve,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item(key = "active-filter-chips", span = { GridItemSpan(maxLineSpan) }) {
                        ActiveFilterChipsRow(
                            options = options,
                            contentType = sectionContentType,
                            onOpenOptions = { showOptions = true },
                        )
                    }
                    // horizontal sections degrade to grid cards on this page
                    items(books, key = { it.id }) { book ->
                        BookGridCard(
                            book = book,
                            onClick = {
                                if (selectedIds != null) toggleSelected(book.id) else onReadBook(book, false)
                            },
                            onLongClick = if (selectedIds == null) ({ menuBook = book }) else null,
                            selected = selectedIds?.contains(book.id) == true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    items(seriesItems, key = { it.id }) { series ->
                        SeriesGridCard(
                            series = series,
                            onClick = {
                                if (selectedIds != null) toggleSelected(series.id) else onOpenSeries(series)
                            },
                            selected = selectedIds?.contains(series.id) == true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (hasMore) {
                        item(key = "load-more", span = { GridItemSpan(maxLineSpan) }) { LoadMoreRow() }
                    }
                }
            }
            // initial page spinner / error hint (both layouts)
            if ((detail.loading || overlay?.loading == true) && items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
            val emptyMessage = when {
                unsupported -> stringResource(R.string.dashboard_error_pagination_unsupported)
                items.isEmpty() && hasCustomOptions -> stringResource(R.string.browse_hint_no_results)
                else -> detail.error
            }
            emptyMessage?.let { message ->
                if (items.isEmpty() && detail.loading != true && overlay?.loading != true) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            selectedIds?.let { selection ->
                BatchSelectionToolbar(
                    selectedCount = selection.size,
                    totalCount = loadedIds.size,
                    overallTotalCount = paging?.total,
                    operationState = batchState,
                    addToListLabel = stringResource(
                        if (sectionContentType == BrowseContentType.Series) {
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
                        val started = viewModel.markSelected(
                            section.id, sectionContentType, selection, read = true,
                        ) { failed ->
                            finishBatchSelection(failed)
                        }
                        if (!started) reportActionFailure(actionMarkRead)
                    },
                    onMarkUnread = {
                        val started = viewModel.markSelected(
                            section.id, sectionContentType, selection, read = false,
                        ) { failed ->
                            finishBatchSelection(failed)
                        }
                        if (!started) reportActionFailure(actionMarkUnread)
                    },
                    onAddToList = {
                        if (selection.isNotEmpty()) {
                            viewModel.refreshBatchLists()
                            batchAddOpen = true
                        }
                    },
                    onEditMetadata = {
                        if (selection.isNotEmpty() && !batchEditLoading) {
                            when (sectionContentType) {
                                BrowseContentType.Books -> {
                                    val selectedBookIds = viewModel.selectedBookDtoIds(section.id, selection)
                                    batchEditLoading = true
                                    scope.launch {
                                        val result = viewModel.loadSelectedBookMetadata(section.id, selection)
                                        batchEditLoading = false
                                        // A scope/content/offline change while the baselines loaded owns the page now.
                                        if (selectedIds != selection || offline || batchState.isRunning) return@launch
                                        // Shared fields still target every resolved DTO after partial/all-failed loads.
                                        if (selectedBookIds.isNotEmpty()) {
                                            batchBookIds = selectedBookIds
                                            batchBookRows = result.rows
                                            batchBookLoadError = batchBooksLoadFailedMessage.takeIf {
                                                result.failedIds.isNotEmpty()
                                            }
                                            batchEditOpen = true
                                        } else {
                                            reportActionFailure(actionEditMetadata)
                                        }
                                    }
                                }
                                BrowseContentType.Series -> {
                                    if (viewModel.selectedSeriesDtoIds(section.id, selection).isNotEmpty()) {
                                        batchEditOpen = true
                                    } else {
                                        reportActionFailure(actionEditMetadata)
                                    }
                                }
                            }
                        }
                    },
                    onKomfMatch = if (sectionContentType == BrowseContentType.Series && detail.komfAvailable) {
                        {
                            val started = viewModel.matchSelectedWithKomf(section.id, selection) { failed ->
                                finishBatchSelection(failed)
                            }
                            if (!started) reportActionFailure(actionKomfMatch)
                        }
                    } else {
                        null
                    },
                    onDeleteFiles = if (detail.isAdmin) {
                        { if (selection.isNotEmpty()) batchDeleteOpen = true }
                    } else {
                        null
                    },
                    onCancel = { clearSelection() },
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
        }
    }

    if (showOptions) {
        BrowseOptionsSheet(
            initialOptions = options,
            onConfirm = {
                if (it != options) queryLoading.action = QueryLoadingAction.Filter
                options = it
                viewModel.setSectionBrowseOptions(section.id, it)
            },
            onDismiss = { showOptions = false },
            contentType = sectionContentType,
            suggestionLibraryIds = resolveLibraryScopeIds(detailScope, detail.pinnedIds),
        )
    }
    // Book long-press menu (aligned with the read group of iOS BookContextMenu: Read / Read Incognito / View Details)
    menuBook?.let { book ->
        ContextMenuSheet(
            items = listOf(
                ContextMenuItem(
                    stringResource(R.string.dashboard_action_read),
                    Icons.AutoMirrored.Outlined.MenuBook,
                    onClick = { onReadBook(book, false) },
                ),
                ContextMenuItem(
                    stringResource(R.string.dashboard_action_read_incognito),
                    Icons.Outlined.Visibility,
                    onClick = { onReadBook(book, true) },
                ),
                ContextMenuItem(
                    stringResource(R.string.dashboard_action_view_details),
                    Icons.Outlined.Info,
                    onClick = { onOpenBook(book) },
                ),
            ),
            onDismiss = { menuBook = null },
        )
    }
    // Batch list membership uses one repository write; creation is seeded in the same loaded-row order.
    if (batchAddOpen) {
        selectedIds?.let { ids ->
            val orderedIds = loadedIds.filter { it in ids }
            AddToListSheet(
                collections = if (sectionContentType == BrowseContentType.Series) {
                    detail.collections.orEmpty()
                } else {
                    emptyList()
                },
                readLists = if (sectionContentType == BrowseContentType.Books) {
                    detail.readLists.orEmpty()
                } else {
                    emptyList()
                },
                alreadyInIds = viewModel.listsAlreadyContaining(section.id, sectionContentType, ids),
                selection = if (sectionContentType == BrowseContentType.Series) {
                    ListSelection(seriesIds = orderedIds)
                } else {
                    ListSelection(bookIds = orderedIds)
                },
                onCreateCollection = if (sectionContentType == BrowseContentType.Series) {
                    viewModel::createCollectionEntry
                } else {
                    null
                },
                onCreateReadList = if (sectionContentType == BrowseContentType.Books) {
                    viewModel::createReadListEntry
                } else {
                    null
                },
                onSelect = { entry ->
                    val started = if (sectionContentType == BrowseContentType.Series) {
                        viewModel.addSelectedSeriesToCollection(section.id, entry, ids) { remaining ->
                            finishBatchSelection(remaining)
                        }
                    } else {
                        viewModel.addSelectedBooksToReadList(section.id, entry, ids) { remaining ->
                            finishBatchSelection(remaining)
                        }
                    }
                    if (!started) {
                        reportActionFailure(
                            if (sectionContentType == BrowseContentType.Series) {
                                actionAddToCollection
                            } else {
                                actionAddToReadList
                            },
                        )
                    }
                    batchAddOpen = false
                },
                onDismiss = { batchAddOpen = false },
            )
        }
    }
    if (batchEditOpen) {
        selectedIds?.let { ids ->
            when (sectionContentType) {
                BrowseContentType.Books -> {
                    val selectedBookIds = batchBookIds
                    if (selectedBookIds.isNotEmpty()) {
                        BookBatchEditSheet(
                            books = batchBookRows,
                            selectedBookIds = selectedBookIds,
                            saving = batchState.isRunning,
                            completedCount = batchState.completedCount,
                            totalCount = if (batchState.isRunning) {
                                batchState.totalCount
                            } else {
                                selectedBookIds.size
                            },
                            loadError = batchBookLoadError,
                            onRetryLoad = {
                                if (!batchEditLoading && selectedIds == ids && !offline && !batchState.isRunning) {
                                    batchEditLoading = true
                                    scope.launch {
                                        val result = viewModel.loadSelectedBookMetadata(section.id, ids)
                                        batchEditLoading = false
                                        // Keep the editor session; the sheet merges fresh rows with dirty edits.
                                        if (selectedIds == ids && batchEditOpen && batchBookIds == selectedBookIds &&
                                            !offline && !batchState.isRunning
                                        ) {
                                            batchBookRows = result.rows
                                            batchBookLoadError = batchBooksLoadFailedMessage.takeIf {
                                                result.failedIds.isNotEmpty()
                                            }
                                        }
                                    }
                                }
                            },
                            onSave = { bodies ->
                                val started = viewModel.updateSelectedBookMetadata(section.id, ids, bodies) { failed ->
                                    finishBatchSelection(failed)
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
                BrowseContentType.Series -> {
                    val dtoIds = viewModel.selectedSeriesDtoIds(section.id, ids)
                    if (dtoIds.isNotEmpty()) {
                        SeriesBatchEditSheet(
                            seriesIds = dtoIds,
                            saving = batchState.isRunning,
                            completedCount = batchState.completedCount,
                            totalCount = if (batchState.isRunning) batchState.totalCount else dtoIds.size,
                            onSave = { body ->
                                val started = viewModel.updateSelectedSeriesMetadata(section.id, ids, body) { failed ->
                                    finishBatchSelection(failed)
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
            }
        }
    }
    if (batchDeleteOpen && detail.isAdmin) {
        selectedIds?.let { ids ->
            ConfirmDeleteDialog(
                title = stringResource(
                    if (sectionContentType == BrowseContentType.Series) {
                        R.string.selection_delete_series_title
                    } else {
                        R.string.selection_delete_books_title
                    },
                ),
                message = stringResource(R.string.selection_delete_files_message, ids.size),
                onConfirm = {
                    val started = viewModel.deleteSelected(section.id, sectionContentType, ids) { failed ->
                        finishBatchSelection(failed)
                    }
                    if (!started) reportActionFailure(actionDeleteFiles)
                },
                onDismiss = { batchDeleteOpen = false },
            )
        }
    }
    // Pin-editing sheet (aligned with iOS LibraryPickerSheet)
    if (showPinSheet) {
        LibraryPinSheet(
            libraries = detail.libraries,
            pinnedIds = detail.pinnedIds,
            onSave = { ids ->
                if (ids != detail.pinnedIds) queryLoading.action = QueryLoadingAction.Scope
                viewModel.setPinnedLibraries(ids)
                showPinSheet = false
            },
            onDismiss = { showPinSheet = false },
        )
    }
}

/** Bottom loading row: shown while there is a next page, which is requested automatically on reaching it. */
@Composable
private fun LoadMoreRow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
    }
}

/** Series row for list layout; the selected check is opt-in so regular navigation stays unchanged. */
@Composable
private fun SeriesListRow(series: Series, onClick: () -> Unit, selected: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = series.subtitleText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.selection_item_selected),
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}
