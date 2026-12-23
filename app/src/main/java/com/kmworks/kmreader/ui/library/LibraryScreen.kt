package com.kmworks.kmreader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.LibraryDto
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.EmptyState
import com.kmworks.kmreader.ui.components.resolveLibraryScopeIds
import com.kmworks.kmreader.ui.components.BookGridCard
import com.kmworks.kmreader.ui.components.BookListRow
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassFilterButton
import com.kmworks.kmreader.ui.components.activeFilterLabels
import com.kmworks.kmreader.ui.components.ActiveFilterChipsRow
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.BrowseSortChip
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.browseChipShape
import com.kmworks.kmreader.ui.components.browseFilterChipColors
import com.kmworks.kmreader.ui.components.MetaChip
import com.kmworks.kmreader.ui.components.notableEntityIcon
import com.kmworks.kmreader.ui.components.LocalNavOverlaySpace
import com.kmworks.kmreader.ui.components.PullRefreshBox
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.hasScrolled
import com.kmworks.kmreader.ui.components.rememberBrowseFilterSuggestions
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.PersistentBrowseOptions
import com.kmworks.kmreader.ui.components.AppMenuItem
import com.kmworks.kmreader.ui.components.LibraryPinSheet
import com.kmworks.kmreader.ui.components.SeriesGridCard
import com.kmworks.kmreader.ui.components.SeriesListRow
import com.kmworks.kmreader.ui.components.libraryScopeLabel
import com.kmworks.kmreader.ui.components.LibraryScopeButton
import com.kmworks.kmreader.ui.components.QueryLoadingAction
import com.kmworks.kmreader.ui.components.isLoading
import com.kmworks.kmreader.ui.components.rememberQueryLoadingController
import com.kmworks.kmreader.ui.components.deviceBrowseLayoutDefault
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BookCardMenuActions
import com.kmworks.kmreader.ui.components.CardMenuCapabilities
import com.kmworks.kmreader.ui.components.SeriesCardMenuActions
import com.kmworks.kmreader.ui.components.bookCardMenuItems
import com.kmworks.kmreader.ui.components.seriesCardMenuItems
import com.kmworks.kmreader.ui.detail.BookBatchEditSheet
import com.kmworks.kmreader.ui.detail.BookBatchMetadataRow
import com.kmworks.kmreader.ui.detail.BookEditSheet
import com.kmworks.kmreader.ui.detail.KomfSeriesContextDialogs
import com.kmworks.kmreader.ui.detail.KomfSeriesViewModel
import com.kmworks.kmreader.ui.detail.SeriesBatchEditSheet
import com.kmworks.kmreader.ui.detail.SeriesEditSheet
import com.kmworks.kmreader.ui.lists.AddToListSheet
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.util.shareText
import com.kmworks.kmreader.ui.components.glassBackdropSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

/** Library: content-first browsing (Apple Books style). Top = content type chips (series/books,
 *  with counts) and the sort chip, directly followed by the grid; the scope
 *  (all/pinned/single library) is switched in place from the toolbar menu, is persisted per server
 *  and defaults to all libraries.
 *  Mirrors KMReader LibraryBrowseView + BrowseContentView. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    // Set when this list was pushed by a metadata chip: the page opens already filtered by that route and
    // keeps its own view model, so the library tab's own conditions are never touched.
    initialFilter: LibraryFilterRequest? = null,
    // Pops this page; the header shows a back arrow exactly when the page was pushed (null on the tab).
    onBack: (() -> Unit)? = null,
    onOpenSeries: (Series) -> Unit,
    onOpenBook: (Book) -> Unit = {},
    onVisitSeries: (Book) -> Unit = {},
    onReadBook: (Book, incognito: Boolean) -> Unit = { _, _ -> },
    // A pushed filtered list gets a page-scoped view model from the AppRoot; the library tab keeps its own
    viewModel: LibraryViewModel = hiltViewModel(),
    komfViewModel: KomfSeriesViewModel = hiltViewModel(),
    // False while another tab is selected or a page is pushed above this one. The tab stays composed so its
    // scroll state survives; only content-change re-queries are held back until it is actually on screen.
    active: Boolean = true,
) {
    // rememberSaveable so the chip choice survives leaving the tab (the tab content is wrapped in a
    // SaveableStateProvider in AppRoot; a plain remember would reset to Series on every tab switch).
    var contentType by rememberSaveable { mutableStateOf(initialFilter?.contentType ?: LibraryContentType.Series) }
    // The panel type of the current tab: series and books each keep their own filter options.
    val browseContentType = contentType.toBrowseContentType()
    // The route restricting this page (null = none). The applied condition lives in the view model, so it
    // survives this screen leaving composition and can always be taken back -- both when the page is popped
    // and when the chip is cleared.
    var activeFilter by remember { mutableStateOf(initialFilter) }
    // On My Device imports from the system picker. The MIME list is broad because providers disagree
    // about a .cbz (often octet-stream); the importer validates the bytes instead of trusting it.
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> viewModel.importLocal(uris) }
    // Report visibility to the view model: a scan that lands while another tab (or a pushed page)
    // covers this one leaves a dirty mark instead of re-querying under the user's scroll position.
    // The onDispose also covers leaving the tab entirely, where the view model outlives this screen.
    DisposableEffect(active) {
        viewModel.setActive(active)
        onDispose {
            if (active) viewModel.setActive(false)
        }
    }
    LaunchedEffect(initialFilter?.route) {
        viewModel.setStandingOptionsEnabled(initialFilter == null)
        val request = initialFilter ?: return@LaunchedEffect
        contentType = request.contentType
        viewModel.applyMetadataRoute(request.contentType.toBrowseContentType(), request.route)
        activeFilter = request
    }
    // Layout persisted per content type (mirrors iOS seriesBrowseLayout / bookBrowseLayout):
    // large grid on tablets, the normal grid on phones
    val (seriesLayout, setSeriesLayout) = rememberPersistentBrowseLayout(
        "librarySeries",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    val (booksLayout, setBooksLayout) = rememberPersistentBrowseLayout(
        "libraryBooks",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    val layout = if (contentType == LibraryContentType.Series) seriesLayout else booksLayout
    val setLayout = if (contentType == LibraryContentType.Series) setSeriesLayout else setBooksLayout
    var scopeMenuOpen by remember { mutableStateOf(false) }
    var actionsMenuOpen by remember { mutableStateOf(false) }
    var showPinSheet by remember { mutableStateOf(false) }
    // Target of the "Add to Collection/Read List" sheet
    var addTarget by remember { mutableStateOf<Any?>(null) }
    var addToCollectionOpen by remember { mutableStateOf(false) }
    var addToReadListOpen by remember { mutableStateOf(false) }
    // komf identify sheet + reset confirmation targets (series context menu)
    var komfIdentifyTarget by remember { mutableStateOf<Series?>(null) }
    var komfResetTarget by remember { mutableStateOf<Series?>(null) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    // Long-press context menu target (mirrors the original card contextMenu)
    var menuSeries by remember { mutableStateOf<Series?>(null) }
    var menuBook by remember { mutableStateOf<Book?>(null) }
    // Edit/delete sheet targets (entered from the context menu)
    var editSeries by remember { mutableStateOf<Series?>(null) }
    var editBook by remember { mutableStateOf<Book?>(null) }
    var deleteSeriesTarget by remember { mutableStateOf<Series?>(null) }
    var deleteBookTarget by remember { mutableStateOf<Book?>(null) }
    // null = selection off; empty = selection on with nothing checked. Selection is deliberately
    // page-local and covers only loaded rows, mirroring the iOS browse/Dashboard loaded-window scope.
    var selectedIds by remember { mutableStateOf<Set<Int>?>(null) }
    var batchAddOpen by remember { mutableStateOf(false) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchDeleteOpen by remember { mutableStateOf(false) }
    var batchEditLoading by remember { mutableStateOf(false) }
    var batchBookRows by remember { mutableStateOf<List<BookBatchMetadataRow>>(emptyList()) }
    var batchBookLoadError by remember { mutableStateOf<String?>(null) }
    // True while the pull-to-refresh control is up: its own indicator already says a reload is running,
    // so the list-wide loading bar below would only duplicate it.
    var pulling by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Shown from the save-result callback; stringResource is composable, so resolve it here.
    val saveFailedMsg = stringResource(R.string.detail_save_failed)
    val batchBooksLoadFailedMsg = stringResource(R.string.batch_books_load_failed)
    val actionMarkRead = stringResource(R.string.book_mark_read)
    val actionMarkUnread = stringResource(R.string.book_mark_unread)
    val actionEditMetadata = stringResource(R.string.menu_edit_metadata)
    val actionKomfMatch = stringResource(R.string.komf_match)
    val actionDeleteFiles = stringResource(R.string.selection_delete_files)
    val actionAddToCollection = stringResource(R.string.menu_add_to_collection)
    val actionAddToReadList = stringResource(R.string.menu_add_to_read_list)

    val state by viewModel.state.collectAsState()
    // The tab's two panels remember their own choices. The pushed metadata-chip page (initialFilter)
    // is a transient query: it must neither inherit nor overwrite what the library tab has saved.
    if (initialFilter == null) {
        PersistentBrowseOptions(
            scope = BrowseOptionsScope.LibrarySeries,
            options = state.seriesBrowseOptions,
            onOptionsChange = { viewModel.setBrowseOptions(BrowseContentType.Series, it) },
        )
        PersistentBrowseOptions(
            scope = BrowseOptionsScope.LibraryBooks,
            options = state.booksBrowseOptions,
            onOptionsChange = { viewModel.setBrowseOptions(BrowseContentType.Books, it) },
        )
    }
    // One capability set for every card menu on this page; the shared builders own the gating.
    val cardCapabilities = CardMenuCapabilities(
        isLocal = state.isLocal,
        isAdmin = state.isAdmin,
        komfAvailable = state.komfAvailable,
    )
    val komfState by komfViewModel.uiState.collectAsState()
    val batchState by viewModel.batchState.collectAsState()
    val offline by viewModel.offline.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(komfViewModel) {
        komfViewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }
    val reportActionFailure: (String) -> Unit = { action ->
        scope.launch {
            // The action label is resolved in composition; only the parameterized template is deferred.
            @Suppress("LocalContextGetResourceValueCall")
            snackbarHostState.showSnackbar(context.getString(R.string.common_action_failed_retry, action))
        }
    }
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
                        contentType == LibraryContentType.Books &&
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
    // real content only; empty state when there is no session or nothing loaded
    val series = state.series ?: emptyList()
    val allBooks = state.books ?: emptyList()
    // Nothing to show for the active tab yet: the loading row only belongs above an empty list, never above
    // rows that are already on screen (inserting it shifted the whole list by one row on every re-read).
    val activeListEmpty = if (contentType == LibraryContentType.Series) series.isEmpty() else allBooks.isEmpty()
    val loadedIds = if (contentType == LibraryContentType.Series) series.map { it.id } else allBooks.map { it.id }
    LaunchedEffect(loadedIds) {
        val visibleIds = loadedIds.toSet()
        selectedIds = selectedIds?.let { it.intersect(visibleIds) }
    }
    val selectionBottomReserve = if (selectedIds != null) 112.dp else 0.dp
    val toggleSelected: (Int) -> Unit = { id ->
        selectedIds = selectedIds?.let { selected -> if (id in selected) selected - id else selected + id }
    }
    val changeContentType: (LibraryContentType) -> Unit = {
        if (!batchState.isRunning) {
            selectedIds = null
            batchAddOpen = false
            batchEditOpen = false
            batchDeleteOpen = false
            contentType = it
        }
    }
    LaunchedEffect(state.scope, activeFilter?.route, state.seriesBrowseOptions, state.booksBrowseOptions) {
        if (!batchState.isRunning) selectedIds = null
    }
    LaunchedEffect(offline) {
        if (offline && !batchState.isRunning) selectedIds = null
    }
    LaunchedEffect(state.isAdmin, batchState.isRunning) {
        if (!state.isAdmin && !batchState.isRunning) {
            selectedIds = null
            batchAddOpen = false
            batchEditOpen = false
            batchDeleteOpen = false
        }
    }
    // Display name of the current scope (mirrors iOS LibraryScopeMenu)
    val scopeLabel = libraryScopeLabel(state.scope, state.libraries)
    val queryLoading = rememberQueryLoadingController(state.loading && !pulling)
    val changeScope: (String) -> Unit = { next ->
        if (next != state.scope) {
            queryLoading.action = QueryLoadingAction.Scope
            viewModel.setScope(next)
        }
    }

    // Series/books keep independent scroll positions, so both grids feed the same haze state for the bar.
    val seriesGridState = rememberLazyGridState()
    val booksGridState = rememberLazyGridState()
    val gridState = if (contentType == LibraryContentType.Series) seriesGridState else booksGridState
    val seriesListState = rememberLazyListState()
    val booksListState = rememberLazyListState()
    val listState = if (contentType == LibraryContentType.Series) seriesListState else booksListState
    // A pushed filtered list starts from the top instead of wherever the library scrollers happened to rest
    // (the old content is gone, so the saved index means nothing).
    LaunchedEffect(initialFilter?.requestId) {
        if (initialFilter == null) return@LaunchedEffect
        seriesGridState.scrollToItem(0)
        booksGridState.scrollToItem(0)
        seriesListState.scrollToItem(0)
        booksListState.scrollToItem(0)
    }
    // Backdrop the bar blurs: whichever scroll container is showing feeds the haze state.
    val hazeState = rememberHazeState()
    // Load the next page when the last row comes into reach
    val gridShouldLoadMore by remember(contentType, gridState) {
        derivedStateOf {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index
                ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }
    }
    val listShouldLoadMore by remember(contentType, listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index
                ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }
    }
    val shouldLoadMore = if (layout == BrowseLayout.List) listShouldLoadMore else gridShouldLoadMore
    val hasMore = when (contentType) {
        LibraryContentType.Series -> state.seriesHasMore
        LibraryContentType.Books -> state.booksHasMore
    }
    // loadedCount joins the key: keep requesting pages while still at the bottom after a page was appended
    val loadedCount = if (contentType == LibraryContentType.Series) series.size else allBooks.size
    LaunchedEffect(shouldLoadMore, contentType, hasMore, loadedCount) {
        if (!shouldLoadMore || !hasMore) return@LaunchedEffect
        when (contentType) {
            LibraryContentType.Series -> viewModel.loadMoreSeries()
            LibraryContentType.Books -> viewModel.loadMoreBooks()
        }
    }

    // Content-first page: the bar floats over the content (it reserves no layout height) and only the header rows
    // scroll away with it, so the grid starts right below the bar instead of below four stacked caption rows.
    // The page paints its own surface: it is also pushed above another page (a metadata-chip jump), and a stack
    // slot paints none of its own -- it must not, or a page that fades in (the reader out of black) would lose
    // that backdrop -- so without this the page the jump started from would show through and both would interleave.
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PullRefreshBox(
            onRefresh = { viewModel.refresh().join() },
            modifier = Modifier.fillMaxSize(),
            indicatorTopPadding = if (state.hasSession) glassTopBarTopPadding() else 0.dp,
            onRefreshingChange = { pulling = it },
        ) {
            when {
                !state.hasSession -> Column(modifier = Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(glassTopBarTopPadding()))
                    EmptyState(
                        title = stringResource(R.string.library_offline_title),
                        subtitle = stringResource(R.string.library_offline_subtitle),
                        modifier = Modifier.weight(1f),
                    )
                }

                layout == BrowseLayout.List -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().glassBackdropSource(hazeState),
                    contentPadding = PaddingValues(
                        top = glassTopBarTopPadding() + 4.dp,
                        bottom = 8.dp + LocalNavOverlaySpace.current + selectionBottomReserve,
                    ),
                ) {
                    if (state.loading && !pulling && activeListEmpty) {
                        item(key = "loading") {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    state.error?.let { message ->
                        item(key = "error") { LibraryErrorText(message) }
                    }
                    item(key = "library-header") {
                        LibraryHeader(
                            contentType = contentType,
                            onContentTypeChange = changeContentType,
                            seriesCount = state.seriesTotal ?: series.size.toLong(),
                            booksCount = state.booksTotal ?: allBooks.size.toLong(),
                            activeFilter = activeFilter?.route,
                            onClearFilter = {
                                if (!batchState.isRunning) {
                                    viewModel.clearMetadataRoute()
                                    activeFilter = null
                                }
                            },
                            sortOptions = when (contentType) {
                                LibraryContentType.Series -> state.seriesBrowseOptions
                                LibraryContentType.Books -> state.booksBrowseOptions
                            },
                            sortContentType = browseContentType,
                            onOpenSort = { if (!batchState.isRunning) showOptionsSheet = true },
                            horizontalPadding = 16.dp,
                        )
                    }
                    when (contentType) {
                        LibraryContentType.Series -> items(series.size, key = { series[it].id }) { index ->
                            val item = series[index]
                            SeriesListRow(
                                series = item,
                                onClick = {
                                    if (selectedIds != null) toggleSelected(item.id) else onOpenSeries(item)
                                },
                                onLongClick = if (selectedIds == null) ({ menuSeries = item }) else null,
                                selected = selectedIds?.contains(item.id) == true,
                            )
                        }
                        LibraryContentType.Books -> items(allBooks.size, key = { allBooks[it].id }) { index ->
                            val book = allBooks[index]
                            BookListRow(
                                book = book,
                                onClick = {
                                    if (selectedIds != null) toggleSelected(book.id) else onReadBook(book, false)
                                },
                                onLongClick = if (selectedIds == null) ({ menuBook = book }) else null,
                                selected = selectedIds?.contains(book.id) == true,
                            )
                        }
                    }
                    if (hasMore) {
                        item(key = "load-more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (layout == BrowseLayout.LargeGrid) 152.dp else 110.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize().glassBackdropSource(hazeState),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = glassTopBarTopPadding() + 4.dp,
                        end = 16.dp,
                        bottom = 16.dp + LocalNavOverlaySpace.current + selectionBottomReserve,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (state.loading && !pulling && activeListEmpty) {
                        item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    state.error?.let { message ->
                        item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                            LibraryErrorText(message, horizontalPadding = 0.dp)
                        }
                    }
                    item(key = "library-header", span = { GridItemSpan(maxLineSpan) }) {
                        LibraryHeader(
                            contentType = contentType,
                            onContentTypeChange = changeContentType,
                            seriesCount = state.seriesTotal ?: series.size.toLong(),
                            booksCount = state.booksTotal ?: allBooks.size.toLong(),
                            activeFilter = activeFilter?.route,
                            onClearFilter = {
                                if (!batchState.isRunning) {
                                    viewModel.clearMetadataRoute()
                                    activeFilter = null
                                }
                            },
                            sortOptions = when (contentType) {
                                LibraryContentType.Series -> state.seriesBrowseOptions
                                LibraryContentType.Books -> state.booksBrowseOptions
                            },
                            sortContentType = browseContentType,
                            onOpenSort = { if (!batchState.isRunning) showOptionsSheet = true },
                            horizontalPadding = 0.dp,
                        )
                    }
                    when (contentType) {
                        LibraryContentType.Series -> items(series, key = { it.id }) { item ->
                            SeriesGridCard(
                                series = item,
                                onClick = {
                                    if (selectedIds != null) toggleSelected(item.id) else onOpenSeries(item)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                onLongClick = if (selectedIds == null) ({ menuSeries = item }) else null,
                                selected = selectedIds?.contains(item.id) == true,
                            )
                        }
                        LibraryContentType.Books -> items(allBooks, key = { it.id }) { book ->
                            BookGridCard(
                                book = book,
                                onClick = {
                                    if (selectedIds != null) toggleSelected(book.id) else onReadBook(book, false)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                onLongClick = if (selectedIds == null) ({ menuBook = book }) else null,
                                selected = selectedIds?.contains(book.id) == true,
                            )
                        }
                    }
                    if (hasMore) {
                        item(
                            key = "load-more",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }

        GlassTopBar(
            title = stringResource(R.string.library_title),
            modifier = Modifier.zIndex(1f),
            // Same real backdrop blur as the dashboard/list tab roots: the scrolling grid or list feeds
            // this state, so content sliding under the bar is blurred instead of hidden by a solid sheet.
            sheetVisible = false,
            hazeState = hazeState,
            largeTitle = true,
            titleVisible = !(seriesGridState.hasScrolled() || booksGridState.hasScrolled() || seriesListState.hasScrolled() || booksListState.hasScrolled()),
            // Only a pushed list (a metadata-chip jump) leaves somewhere: the tab root has no predecessor.
            navigationIcon = onBack?.let { back ->
                {
                    GlassActionButton(onClick = back, hazeState = hazeState) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                }
            },
            actions = {
                if (state.isLocal) {
                    GlassActionButton(
                        onClick = { importPicker.launch(LOCAL_IMPORT_MIME_TYPES) },
                        hazeState = hazeState,
                        enabled = !batchState.isRunning,
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.local_import_action),
                        )
                    }
                }
                // One shelf has nothing to scope: hide the switch instead of offering a menu whose every
                // entry resolves to the same shelf. On My Device holds one library per linked folder, so
                // that is a count, not a mode — the import action is not the only thing up here any more.
                // The menu must live inside the same Box as its anchor button: a DropdownMenu placed directly in
                // the actions Row anchors its popup to that full-width Row and opens against the screen's left edge.
                if (!state.isLocal || state.libraries.size > 1) Box {
                    LibraryScopeButton(
                        scope = state.scope,
                        pinnedIds = state.pinnedIds,
                        libraryCount = state.libraries.size,
                        contentDescription = scopeLabel,
                        loading = queryLoading.isLoading(QueryLoadingAction.Scope, state.loading && !pulling),
                        hazeState = hazeState,
                        enabled = !batchState.isRunning,
                        onClick = { scopeMenuOpen = true },
                        crossfadeLabel = "libraryScopeIcon",
                    )
                    KmDropdownMenu(
                        expanded = scopeMenuOpen,
                        onDismissRequest = { scopeMenuOpen = false },
                    ) {
                        // Mirrors iOS LibraryScopeMenu: Pinned (when pins exist) / All Libraries /
                        // single libraries / pin editing
                        if (state.pinnedIds.isNotEmpty()) {
                            AppMenuItem(
                                text = stringResource(R.string.library_scope_pinned),
                                leadingIcon = {
                                    Icon(Icons.Filled.PushPin, contentDescription = null)
                                },
                                onClick = {
                                    changeScope(AppSettingsStore.SCOPE_PINNED)
                                    scopeMenuOpen = false
                                },
                            )
                        }
                        AppMenuItem(
                            text = stringResource(R.string.common_all_libraries),
                            onClick = {
                                changeScope(AppSettingsStore.SCOPE_ALL)
                                scopeMenuOpen = false
                            },
                        )
                        state.libraries.forEach { library ->
                            AppMenuItem(
                                text = library.name,
                                onClick = {
                                    changeScope(AppSettingsStore.scopeForLibrary(library.id))
                                    scopeMenuOpen = false
                                },
                            )
                        }
                        HorizontalDivider()
                        AppMenuItem(
                            text = stringResource(R.string.library_pin_libraries),
                            onClick = {
                                scopeMenuOpen = false
                                showPinSheet = true
                            },
                        )
                    }
                }
                GlassFilterButton(
                    onClick = { showOptionsSheet = true },
                    hazeState = hazeState,
                    enabled = !batchState.isRunning && !state.restoringOptions,
                    activeCount = when (contentType) {
                        LibraryContentType.Series -> state.seriesBrowseOptions
                        LibraryContentType.Books -> state.booksBrowseOptions
                    }.activeFilterLabels(browseContentType).size,
                    loading = state.restoringOptions ||
                        queryLoading.isLoading(QueryLoadingAction.Filter, state.loading && !pulling),
                )
                Box {
                    GlassActionButton(
                        onClick = { actionsMenuOpen = true },
                        hazeState = hazeState,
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
                            AppMenuItem(
                                text = stringResource(option.labelRes),
                                leadingIcon = { Icon(option.icon, contentDescription = null) },
                                onClick = {
                                    actionsMenuOpen = false
                                    setLayout(option)
                                },
                            )
                        }
                        if (selectedIds == null && state.isAdmin && state.hasSession && !offline && loadedIds.isNotEmpty()) {
                            HorizontalDivider()
                            AppMenuItem(
                                text = stringResource(R.string.detail_multi_select),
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
        // Local import is a queue, not a one-shot: the bar shows what is copying, and a failure stays
        // visible with a retry instead of vanishing with the picker.
        if (state.isLocal && (state.importing || state.failedImports > 0)) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .zIndex(1f)
                    .padding(top = glassTopBarTopPadding() + 44.dp, start = 16.dp, end = 16.dp),
            ) {
                if (state.importing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = state.importCurrent?.let { stringResource(R.string.local_importing, it) }
                            ?: stringResource(R.string.local_importing_generic),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (state.failedImports > 0) {
                    LocalImportFailureBanner(
                        count = state.failedImports,
                        onRetry = { viewModel.retryFailedImports() },
                    )
                }
            }
        }

        // A device library starts empty: the only useful thing on that screen is the way to fill it.
        val localShelfEmpty = state.isLocal && !state.loading && !state.importing &&
            state.series.orEmpty().isEmpty() && state.books.orEmpty().isEmpty()
        if (localShelfEmpty) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.local_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.local_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = { importPicker.launch(LOCAL_IMPORT_MIME_TYPES) }) {
                    Text(stringResource(R.string.local_import_action))
                }
            }
        }

        selectedIds?.let { selection ->
            BatchSelectionToolbar(
                selectedCount = selection.size,
                totalCount = loadedIds.size,
                overallTotalCount = if (contentType == LibraryContentType.Series) {
                    state.seriesTotal
                } else {
                    state.booksTotal
                },
                operationState = batchState,
                addToListLabel = stringResource(
                    if (contentType == LibraryContentType.Series) {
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
                    val started = viewModel.markSelected(contentType, selection, read = true) { failed ->
                        selectedIds = failed.takeIf { it.isNotEmpty() }
                    }
                    if (!started) reportActionFailure(actionMarkRead)
                },
                onMarkUnread = {
                    val started = viewModel.markSelected(contentType, selection, read = false) { failed ->
                        selectedIds = failed.takeIf { it.isNotEmpty() }
                    }
                    if (!started) reportActionFailure(actionMarkUnread)
                },
                onAddToList = { if (selection.isNotEmpty()) batchAddOpen = true },
                onEditMetadata = {
                    if (selection.isNotEmpty() && !batchEditLoading) {
                        if (contentType == LibraryContentType.Books) {
                            loadBatchBookMetadata(selection, true)
                        } else {
                            batchEditOpen = true
                        }
                    }
                },
                onKomfMatch = if (contentType == LibraryContentType.Series && state.komfAvailable) {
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
                onCancel = { selectedIds = null },
                // Fixed at the real bottom from the first frame. Do not animate this with the
                // disappearing tab-capsule reserve, or the bar visibly drops into place.
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f),
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = LocalNavOverlaySpace.current + selectionBottomReserve + 8.dp),
        )
    }

    if (showOptionsSheet) {
        BrowseOptionsSheet(
            initialOptions = when (contentType) {
                LibraryContentType.Series -> state.seriesBrowseOptions
                LibraryContentType.Books -> state.booksBrowseOptions
            },
            onConfirm = { options ->
                val current = when (contentType) {
                    LibraryContentType.Series -> state.seriesBrowseOptions
                    LibraryContentType.Books -> state.booksBrowseOptions
                }
                if (options != current) {
                    queryLoading.action = QueryLoadingAction.Filter
                    viewModel.setBrowseOptions(browseContentType, options)
                }
            },
            onDismiss = { showOptionsSheet = false },
            contentType = browseContentType,
            suggestionLibraryIds = resolveLibraryScopeIds(state.scope, state.pinnedIds),
            downloadFilterEnabled = !state.isLocal,
        )
    }
    if (showPinSheet) {
        LibraryPinSheet(
            libraries = state.libraries,
            pinnedIds = state.pinnedIds,
            onSave = { ids ->
                if (ids != state.pinnedIds) queryLoading.action = QueryLoadingAction.Scope
                viewModel.setPinnedLibraries(ids)
                showPinSheet = false
            },
            onDismiss = { showPinSheet = false },
        )
    }
    menuSeries?.let { series ->
        ContextMenuSheet(
            items = seriesCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = series.progress != null,
                completed = series.progress == 1f,
                actions = SeriesCardMenuActions(
                    onMarkRead = { viewModel.markSeriesRead(series, true) },
                    onMarkUnread = { viewModel.markSeriesRead(series, false) },
                    onDownload = { viewModel.downloadSeries(series.id) },
                    onAddToCollection = {
                        addTarget = series
                        addToCollectionOpen = true
                    },
                    onAddToReadList = {
                        addTarget = series
                        addToReadListOpen = true
                    },
                    onEdit = { editSeries = series },
                    onAnalyze = { viewModel.analyzeSeries(series.id) {} },
                    onRefresh = { viewModel.refreshSeriesMetadata(series.id) {} },
                    onKomfIdentify = {
                        komfViewModel.prepare(series.id) { viewModel.refresh() }
                        komfIdentifyTarget = series
                    },
                    onKomfMatch = { komfViewModel.komfMatch(series.id) { viewModel.refresh() } },
                    onKomfReset = { komfResetTarget = series },
                    onRefreshCover = { viewModel.refreshCover(series.id) },
                    onShare = {
                        viewModel.seriesWebUrl(series.id)?.let { url -> shareText(context, url) }
                    },
                    onDelete = { deleteSeriesTarget = series },
                ),
            ),
            onDismiss = { menuSeries = null },
        )
    }
    menuBook?.let { book ->
        ContextMenuSheet(
            items = bookCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = book.progress != null,
                completed = book.progress == 1f,
                oneshot = book.oneshot,
                actions = BookCardMenuActions(
                    onOpenSeries = { onVisitSeries(book) },
                    onRead = { onReadBook(book, false) },
                    onReadIncognito = { onReadBook(book, true) },
                    onOpenDetails = { onOpenBook(book) },
                    onMarkRead = { viewModel.markBookRead(book, true) },
                    onMarkUnread = { viewModel.markBookRead(book, false) },
                    onDownload = { viewModel.downloadBook(book) },
                    onAddToReadList = {
                        addTarget = book
                        addToReadListOpen = true
                    },
                    onEdit = { editBook = book },
                    onAnalyze = { viewModel.analyzeBook(book.id) {} },
                    onRefresh = { viewModel.refreshBookMetadata(book.id) {} },
                    onShare = {
                        viewModel.bookWebUrl(book.id)?.let { url -> shareText(context, url) }
                    },
                    onDelete = { deleteBookTarget = book },
                ),
            ),
            onDismiss = { menuBook = null },
        )
    }
    // Edit series/book metadata (mirrors SeriesEditSheet/BookEditSheet; closes directly when
    // unchanged)
    editSeries?.let { series ->
        SeriesEditSheet(
            series = series,
            loadValues = { viewModel.seriesEditValues(series.id) },
            onSave = { dto ->
                viewModel.saveSeriesMetadata(series.id, dto) { ok ->
                    if (ok) {
                        editSeries = null
                    } else {
                        scope.launch {
                            snackbarHostState.showSnackbar(saveFailedMsg)
                        }
                    }
                }
            },
            onDismiss = { editSeries = null },
        )
    }
    editBook?.let { book ->
        BookEditSheet(
            book = book,
            meta = null,
            loadMeta = { viewModel.bookMetadata(book.id) },
            onSave = { draft ->
                viewModel.saveBookMetadata(book.id, book.title, draft) { ok ->
                    if (ok) {
                        editBook = null
                    } else {
                        scope.launch {
                            snackbarHostState.showSnackbar(saveFailedMsg)
                        }
                    }
                }
            },
            onDismiss = { editBook = null },
        )
    }
    // Delete confirmation (deletes the files on the server, destructive)
    deleteSeriesTarget?.let { series ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.series_delete_files_title),
            message = stringResource(R.string.series_delete_files_message, series.title),
            onConfirm = { viewModel.deleteSeries(series.id) {} },
            onDismiss = { deleteSeriesTarget = null },
        )
    }
    deleteBookTarget?.let { book ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.book_delete_files_title),
            message = stringResource(R.string.book_delete_files_message, book.title),
            onConfirm = { viewModel.deleteBook(book.id) {} },
            onDismiss = { deleteBookTarget = null },
        )
    }
    // "Add to Collection/Read List" pickers: real list data (empty without a session). The selection seeds a
    // list created from the picker, so a new collection/read list is born holding what the user picked.
    if (addToCollectionOpen) {
        (addTarget as? Series)?.let { series ->
            AddToListSheet(
                collections = state.collections ?: emptyList(),
                readLists = emptyList(),
                selection = ListSelection(seriesIds = listOf(series.id)),
                onCreateCollection = viewModel::createCollectionEntry,
                onSelect = { entry ->
                    viewModel.addSeriesToCollection(entry, series)
                    addToCollectionOpen = false
                    addTarget = null
                },
                onDismiss = {
                    addToCollectionOpen = false
                    addTarget = null
                },
            )
        }
    }
    if (addToReadListOpen) {
        when (val target = addTarget) {
            is Series -> AddToListSheet(
                collections = emptyList(),
                readLists = state.readLists ?: emptyList(),
                selection = ListSelection(seriesIds = listOf(target.id)),
                onCreateReadList = viewModel::createReadListEntry,
                onSelect = { entry ->
                    // Komga read lists accept books only: appending a series adds its books
                    // one by one
                    viewModel.addSeriesToReadList(entry, target)
                    addToReadListOpen = false
                    addTarget = null
                },
                onDismiss = {
                    addToReadListOpen = false
                    addTarget = null
                },
            )
            is Book -> AddToListSheet(
                collections = emptyList(),
                readLists = state.readLists ?: emptyList(),
                selection = ListSelection(bookIds = listOf(target.id)),
                onCreateReadList = viewModel::createReadListEntry,
                onSelect = { entry ->
                    viewModel.addBookToReadList(entry, target)
                    addToReadListOpen = false
                    addTarget = null
                },
                onDismiss = {
                    addToReadListOpen = false
                    addTarget = null
                },
            )
            else -> Unit
        }
    }
    if (batchAddOpen) {
        val ids = selectedIds.orEmpty()
        val orderedIds = loadedIds.filter { it in ids }
        AddToListSheet(
            collections = if (contentType == LibraryContentType.Series) state.collections.orEmpty() else emptyList(),
            readLists = if (contentType == LibraryContentType.Books) state.readLists.orEmpty() else emptyList(),
            alreadyInIds = viewModel.listsAlreadyContaining(contentType, ids),
            selection = if (contentType == LibraryContentType.Series) {
                ListSelection(seriesIds = orderedIds)
            } else {
                ListSelection(bookIds = orderedIds)
            },
            onCreateCollection = if (contentType == LibraryContentType.Series) {
                viewModel::createCollectionEntry
            } else {
                null
            },
            onCreateReadList = if (contentType == LibraryContentType.Books) {
                viewModel::createReadListEntry
            } else {
                null
            },
            onSelect = { entry ->
                val started = if (contentType == LibraryContentType.Series) {
                    viewModel.addSelectedSeriesToCollection(entry, ids) { ok ->
                        if (ok) selectedIds = null
                    }
                } else {
                    viewModel.addSelectedBooksToReadList(entry, ids) { ok ->
                        if (ok) selectedIds = null
                    }
                }
                if (!started) {
                    reportActionFailure(
                        if (contentType == LibraryContentType.Series) actionAddToCollection else actionAddToReadList,
                    )
                }
                batchAddOpen = false
            },
            onDismiss = { batchAddOpen = false },
        )
    }
    if (batchEditOpen) {
        val ids = selectedIds.orEmpty()
        when (contentType) {
            LibraryContentType.Books -> {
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
            }
            LibraryContentType.Series -> SeriesBatchEditSheet(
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
                if (contentType == LibraryContentType.Series) {
                    R.string.selection_delete_series_title
                } else {
                    R.string.selection_delete_books_title
                },
            ),
            message = stringResource(R.string.selection_delete_files_message, ids.size),
            onConfirm = {
                val started = viewModel.deleteSelected(contentType, ids) { failed ->
                    selectedIds = failed.takeIf { it.isNotEmpty() }
                }
                if (!started) reportActionFailure(actionDeleteFiles)
            },
            onDismiss = { batchDeleteOpen = false },
        )
    }
    KomfSeriesContextDialogs(
        identifyTarget = komfIdentifyTarget,
        resetTarget = komfResetTarget,
        state = komfState,
        viewModel = komfViewModel,
        onRefresh = { viewModel.refresh() },
        onDismissIdentify = { komfIdentifyTarget = null },
        onDismissReset = { komfResetTarget = null },
    )
}

/** Inline error line of the library page; the grid already applies its own horizontal content padding. */
@Composable
private fun LibraryErrorText(message: String, horizontalPadding: Dp = 16.dp) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp),
    )
}

/**
 * Header rows of the library page: content-type chips carrying the server-side totals, the sort chip, the
 * active-condition row and the active metadata-filter chip. It lives inside the scrolling content (instead of above it like the original
 * toolbar captions), so it scrolls away under the frosted bar and the grid starts right below it.
 */
@Composable
private fun LibraryHeader(
    contentType: LibraryContentType,
    onContentTypeChange: (LibraryContentType) -> Unit,
    seriesCount: Long,
    booksCount: Long,
    activeFilter: String?,
    onClearFilter: () -> Unit,
    sortOptions: BrowseOptions,
    sortContentType: BrowseContentType,
    onOpenSort: () -> Unit,
    horizontalPadding: Dp,
) {
    // The injected route is already worn by the dedicated chip below. Hide that same value from the generic
    // condition row so a jump does not paint it twice; the panel and the query still see the real options.
    val injectedRoute = activeFilter?.let(::parseFilterRoute)
    val rowOptions = injectedRoute?.let { route ->
        revokeFilterRoute(sortOptions, AppliedMetadataRoute(route.kind, route.value, added = true))
    } ?: sortOptions
    Column(modifier = Modifier.padding(horizontal = horizontalPadding)) {
        Row(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Current sort of the visible tab, ahead of the tab chips: tapping it opens the filter panel
            // (the same target as the filter icon in the frosted bar).
            BrowseSortChip(options = sortOptions, contentType = sortContentType, onOpenOptions = onOpenSort)
            LibraryContentType.entries.forEach { type ->
                FilterChip(
                    selected = contentType == type,
                    onClick = { onContentTypeChange(type) },
                    label = {
                        Text(
                            stringResource(
                                R.string.library_content_count,
                                stringResource(type.labelRes),
                                if (type == LibraryContentType.Series) seriesCount else booksCount,
                            ),
                        )
                    },
                    shape = browseChipShape(),
                    colors = browseFilterChipColors(),
                    border = null,
                )
            }
        }
        ActiveFilterChipsRow(
            options = rowOptions,
            contentType = sortContentType,
            onOpenOptions = onOpenSort,
        )
        // Target of the metadata-chip jump. It wears the very chip that was tapped on the detail page (field
        // icon + value, no close glyph): the condition is metadata, not a text filter, and tapping the chip
        // drops it again (the page itself stays, like a browse page whose filter was reset).
        activeFilter?.let { filter ->
            val parts = filter.split("·").map { it.trim() }
            val notableKind = parts.getOrNull(1).takeIf { parts.size == 3 && parts[0] == FILTER_KIND_NOTABLE }
            val chipLabel = when {
                parts.size == 3 && parts[0] == FILTER_KIND_NOTABLE -> parts[2]
                parts.size == 2 -> parts[1]
                else -> filter
            }
            Row(
                modifier = Modifier.padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetaChip(
                    text = chipLabel,
                    icon = filterKindIcon(parts.firstOrNull().orEmpty(), notableKind),
                    onClickLabel = stringResource(R.string.browse_clear_filter),
                    onClick = onClearFilter,
                )
            }
        }
    }
}

/** The pin-editing sheet and library-scope resolution/labeling live in
 *  ui/components/LibraryScope.kt (shared by dashboard/search/library). */

/**
 * Icon of the injected-filter chip: the same one the detail page puts on the chip of that field, so the jump
 * reads as "this metadata" rather than as a named filter (publishers are buildings, tags are tags, genres are
 * masks, notable entities keep their own character/team/location icon).
 */
private fun filterKindIcon(kind: String, notableKind: String?): ImageVector = when (kind) {
    FILTER_KIND_AUTHOR -> Icons.Outlined.Person
    FILTER_KIND_TAG -> Icons.Outlined.Sell
    FILTER_KIND_PUBLISHER -> Icons.Outlined.Business
    FILTER_KIND_GENRE -> Icons.Outlined.TheaterComedy
    FILTER_KIND_AGE_RATING -> Icons.Outlined.StarBorder
    FILTER_KIND_LANGUAGE -> Icons.Outlined.Translate
    FILTER_KIND_RELEASE_YEAR -> Icons.Outlined.CalendarMonth
    FILTER_KIND_NOTABLE -> notableEntityIcon(notableKind.orEmpty())
    else -> Icons.Outlined.Sell
}

@Composable
private fun LocalImportFailureBanner(count: Int, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.local_import_failed, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.common_retry))
        }
    }
}

/**
 * Everything the importer validates. EPUB is included: the picker filters on the *declared* MIME
 * type, so a `.epub` offered as `application/epub+zip` was invisible and the import looked broken.
 * RAR/CBR are listed for the same reason; the importer still validates by extension and bytes.
 */
private val LOCAL_IMPORT_MIME_TYPES = arrayOf(
    "application/zip",
    "application/x-cbz",
    "application/vnd.comicbook+zip",
    "application/vnd.comicbook-rar",
    "application/x-cbr",
    "application/x-rar-compressed",
    "application/vnd.rar",
    "application/pdf",
    "application/epub+zip",
    "application/octet-stream",
)
