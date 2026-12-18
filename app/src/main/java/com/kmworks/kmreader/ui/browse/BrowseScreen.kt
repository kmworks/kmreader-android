package com.kmworks.kmreader.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import com.kmworks.kmreader.ui.components.rememberBrowseFilterSuggestions
import com.kmworks.kmreader.ui.components.resolveLibraryScopeIds
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.browseAssistChipColors
import com.kmworks.kmreader.ui.components.browseChipShape
import com.kmworks.kmreader.ui.components.browseFilterChipColors
import com.kmworks.kmreader.ui.components.BrowseSortChip
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import androidx.compose.foundation.combinedClickable
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.lists.CollectionEditSheet
import com.kmworks.kmreader.ui.lists.ReadListEditSheet
import com.kmworks.kmreader.ui.lists.ListEntryCard
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.lists.AddToListSheet
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.DashboardCardKind
import com.kmworks.kmreader.data.SampleData
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.data.defaultSearchOptions
import com.kmworks.kmreader.data.searchSortFieldsFor
import com.kmworks.kmreader.ui.components.BookGridCard
import com.kmworks.kmreader.ui.components.activeFilterLabels
import com.kmworks.kmreader.ui.components.ActiveFilterChipsRow
import com.kmworks.kmreader.ui.components.BookListRow
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.LibraryScopeButton
import com.kmworks.kmreader.ui.components.QueryLoadingAction
import com.kmworks.kmreader.ui.components.isLoading
import com.kmworks.kmreader.ui.components.rememberQueryLoadingController
import com.kmworks.kmreader.ui.components.glassBackdropSource
import com.kmworks.kmreader.ui.components.hasScrolled
import dev.chrisbanes.haze.rememberHazeState
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.LibraryPinSheet
import com.kmworks.kmreader.ui.components.LocalNavOverlaySpace
import com.kmworks.kmreader.ui.components.SeriesGridCard
import com.kmworks.kmreader.ui.components.SeriesListRow
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.libraryScopeLabel
import com.kmworks.kmreader.ui.components.deviceBrowseLayoutDefault
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BookCardMenuActions
import com.kmworks.kmreader.ui.components.CardMenuCapabilities
import com.kmworks.kmreader.ui.components.SeriesCardMenuActions
import com.kmworks.kmreader.ui.components.bookCardMenuItems
import com.kmworks.kmreader.ui.components.seriesCardMenuItems
import com.kmworks.kmreader.ui.components.ListEntryMenuActions
import com.kmworks.kmreader.ui.components.ListEntryMenuKind
import com.kmworks.kmreader.ui.components.listEntryCardMenuItems
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.detail.BookEditSheet
import com.kmworks.kmreader.ui.detail.SeriesEditSheet
import com.kmworks.kmreader.ui.util.shareText
import androidx.compose.ui.platform.LocalContext

/** Search tab: search field + scope chips + grouped results. Mirrors the KMReader browse (search role) tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    onOpenSeries: (Series) -> Unit,
    onOpenBook: (Book) -> Unit = {},
    onOpenReadList: (Int) -> Unit = {},
    onOpenCollection: (Int) -> Unit = {},
    onVisitSeries: (Book) -> Unit = {},
    onReadBook: (Book, incognito: Boolean) -> Unit = { _, _ -> },
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // One capability set for every card menu on this page; the shared builders own the gating.
    val cardCapabilities = CardMenuCapabilities(
        isLocal = state.isLocal,
        isAdmin = state.isAdmin && !state.isLocal,
    )
    DisposableEffect(viewModel) {
        onDispose { viewModel.resetBrowseOptions() }
    }
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    // rememberSaveable so the scope chip survives leaving the tab (see LibraryScreen's contentType).
    var scope by rememberSaveable { mutableStateOf(SearchScope.All) }
    // Library scope switch (pinned/all/single library + pin editing), mirroring iOS LibraryScopeMenu;
    // the search tab scope is persisted per server and defaults to all libraries
    var scopeMenuOpen by remember { mutableStateOf(false) }
    var showPinSheet by remember { mutableStateOf(false) }
    var menuBook by remember { mutableStateOf<Book?>(null) }
    var menuSeries by remember { mutableStateOf<Series?>(null) }
    var editSeriesTarget by remember { mutableStateOf<Series?>(null) }
    var editBookTarget by remember { mutableStateOf<Book?>(null) }
    var deleteSeriesTarget by remember { mutableStateOf<Series?>(null) }
    var deleteBookTarget by remember { mutableStateOf<Book?>(null) }
    var addTarget by remember { mutableStateOf<Series?>(null) }
    var addBookTarget by remember { mutableStateOf<Book?>(null) }
    var addSeriesReadListTarget by remember { mutableStateOf<Series?>(null) }
    var menuEntry by remember { mutableStateOf<Pair<SearchScope, SampleData.ListEntry>?>(null) }
    var editEntry by remember { mutableStateOf<Pair<SearchScope, SampleData.ListEntry>?>(null) }
    var deleteEntry by remember { mutableStateOf<Pair<SearchScope, SampleData.ListEntry>?>(null) }
    // Results grid layout (list/grid/large grid, persisted per page, mirroring iOS per-page layout memory):
    // large grid on tablets, the normal grid on phones
    val (resultsLayout, setResultsLayout) = rememberPersistentBrowseLayout(
        "search",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    var showFilterSheet by remember { mutableStateOf(false) }
    val seriesBrowseOptions by viewModel.seriesBrowseOptionsFlow.collectAsStateWithLifecycle()
    val booksBrowseOptions by viewModel.booksBrowseOptionsFlow.collectAsStateWithLifecycle()
    // Filters belong to the dedicated series/books scopes. In the mixed All scope (whose series/books
    // results would otherwise be narrowed behind the user's back) and in the collections/read lists scopes
    // (whose endpoints take no filter conditions) the chip is disabled and nothing is applied.
    val filtersEnabled = scope == SearchScope.Series || scope == SearchScope.Books
    val filterContentType =
        if (scope == SearchScope.Books) BrowseContentType.Books else BrowseContentType.Series
    val filterOptions =
        when {
            // Outside the series/books scopes nothing is applied, so the chip reads the server's own
            // order (relevance) instead of a field stored for a scope that is not in use.
            !filtersEnabled -> defaultSearchOptions(filterContentType)
            filterContentType == BrowseContentType.Books -> booksBrowseOptions
            else -> seriesBrowseOptions
        }
    // Conditions narrowing the results, shown as a corner badge on the sort chip (the filter chip
    // that used to carry the count is gone)
    val filterCount =
        if (filtersEnabled) filterOptions.activeFilterLabels(filterContentType).size else 0
    val queryLoading = rememberQueryLoadingController(state.loading)
    val changeLibraryScope: (String) -> Unit = { next ->
        if (next != state.libraryScope) {
            queryLoading.action = QueryLoadingAction.Scope
            viewModel.onLibraryScopeChange(next)
        }
    }
    val changeSearchScope: (SearchScope) -> Unit = { next ->
        if (next != scope) {
            queryLoading.action = QueryLoadingAction.Query
            viewModel.onScopeChange(next)
        }
    }

    // Same floating frosted bar as the other tab roots (dashboard / library / lists): a stock M3 TopAppBar
    // painted its own surface-coloured strip above the page, which read as a separate band instead of
    // belonging to the content.
    val hazeState = rememberHazeState()
    val resultsGridState = rememberLazyGridState()
    val groupedListState = rememberLazyListState()
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .glassBackdropSource(hazeState)
                // The glass bar draws over the page instead of reserving layout space, so the search field
                // has to start below it explicitly.
                .padding(top = glassTopBarTopPadding() + 4.dp),
        ) {
            SearchField(
                query = query,
                onQueryChange = {
                    query = it
                    queryLoading.action = QueryLoadingAction.Query
                    viewModel.onQueryChange(it)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    // 10dp rather than 8dp: the sort chip's count badge overhangs its corner by ~8dp,
                    // and the scroll row clips at its own bounds -- two dp of slack keep the badge
                    // clear of the edge.
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Sort chip, always drawn: it carries the conditions and the order in one panel, so
                // the filter chip is not needed as a second door. Only the series/books scopes have
                // that panel at all -- elsewhere the results are relevance-ranked by the server, and
                // the chip says so without being a way in.
                BrowseSortChip(
                    options = filterOptions,
                    contentType = filterContentType,
                    onOpenOptions = { showFilterSheet = true },
                    clickable = filtersEnabled,
                    activeFilters = filterCount,
                    loading = queryLoading.isLoading(QueryLoadingAction.Filter, state.loading),
                )
                // Collections and read lists are server objects: On My Device has neither, so their
                // chips would only lead to a permanently empty result page.
                // On My Device has collections and read lists too now, so the search tab offers
                // every scope; hiding them made their results impossible to isolate.
                val scopes = SearchScope.entries.toList()
                // A scope restored by rememberSaveable from a server session must not leave the tab
                // filtering on a chip that is no longer offered.
                LaunchedEffect(state.isLocal) {
                    if (state.isLocal && scope !in scopes) scope = SearchScope.All
                }
                scopes.forEach { s ->
                    FilterChip(
                        selected = s == scope,
                        onClick = {
                            scope = s
                            changeSearchScope(s)
                        },
                        label = { Text(stringResource(s.labelRes)) },
                        shape = browseChipShape(),
                        colors = browseFilterChipColors(),
                        border = null,
                    )
                }
            }
            ActiveFilterChipsRow(
                options = filterOptions,
                contentType = filterContentType,
                onOpenOptions = { showFilterSheet = true },
            )
            if (state.loading && (queryLoading.action == null || queryLoading.action == QueryLoadingAction.Query)) {
                // Text/content-type searches use a content-level bar; explicit scope/filter actions
                // keep their progress on the corresponding icon instead of duplicating it here.
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            SearchResults(
                state = state,
                query = query,
                scope = scope,
                layout = resultsLayout,
                gridState = resultsGridState,
                groupedListState = groupedListState,
                onShowMore = { target ->
                    scope = target
                    changeSearchScope(target)
                },
                onOpenSeries = onOpenSeries,
                onOpenBook = onOpenBook,
                onOpenReadList = onOpenReadList,
                onOpenCollection = onOpenCollection,
                onLoadMore = viewModel::loadMore,
                onLoadMoreKind = viewModel::loadMoreKind,
                onReadBook = { book -> onReadBook(book, false) },
                onBookLongClick = { menuBook = it },
                onSeriesLongClick = { menuSeries = it },
                onEntryLongClick = { entryScope, entry -> menuEntry = entryScope to entry },
            )

            if (showFilterSheet && filtersEnabled) {
                BrowseOptionsSheet(
                    initialOptions = filterOptions,
                    onConfirm = { options ->
                        if (options != filterOptions) {
                            queryLoading.action = QueryLoadingAction.Filter
                            viewModel.setBrowseOptions(filterContentType, options)
                        }
                    },
                    onDismiss = { showFilterSheet = false },
                    // Each dedicated scope edits its own set: Series edits the series filters, Books the
                    // book filters. Both stay stored while the chip is disabled in the other scopes.
                    contentType = filterContentType,
                    // Sort card: relevance first, then the scope's own fields (a picked field applies
                    // even while a term is present).
                    sortFields = searchSortFieldsFor(filterContentType),
                    suggestionLibraryIds = resolveLibraryScopeIds(state.libraryScope, state.pinnedIds),
                )
            }
        }

        GlassTopBar(
            title = stringResource(R.string.common_search),
            // The query field and filter chips are a fixed header here, so nothing ever slides under the
            // bar: there would be nothing to frost, so this page keeps the bare title floating over the
            // page background.
            sheetVisible = false,
            hazeState = hazeState,
            largeTitle = true,
            titleVisible = !(resultsGridState.hasScrolled() || groupedListState.hasScrolled()),
            modifier = Modifier.zIndex(1f),
            actions = {
                GlassActionButton(
                    onClick = { setResultsLayout(resultsLayout.next) },
                    hazeState = hazeState,
                ) {
                    Icon(resultsLayout.icon, contentDescription = stringResource(resultsLayout.labelRes))
                }
                // A single shelf has nothing to scope, so the switch is hidden — and On My Device now
                // holds one library per linked folder, so "one shelf" is a count, not a mode.
                // Same visibility-scope switch as the library/list pages: text button + dropdown
                if (!state.isLocal || state.libraries.size > 1) Box {
                    LibraryScopeButton(
                        scope = state.libraryScope,
                        pinnedIds = state.pinnedIds,
                        libraryCount = state.libraries.size,
                        contentDescription = libraryScopeLabel(state.libraryScope, state.libraries),
                        loading = queryLoading.isLoading(QueryLoadingAction.Scope, state.loading),
                        hazeState = hazeState,
                        onClick = { scopeMenuOpen = true },
                        crossfadeLabel = "browseScopeIcon",
                    )
                    KmDropdownMenu(
                        expanded = scopeMenuOpen,
                        onDismissRequest = { scopeMenuOpen = false },
                    ) {
                        // Mirrors iOS LibraryScopeMenu: Pinned (when pins exist) / All Libraries / single library / pin editing
                        if (state.pinnedIds.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_scope_pinned)) },
                                leadingIcon = {
                                    Icon(Icons.Filled.PushPin, contentDescription = null)
                                },
                                onClick = {
                                    changeLibraryScope(AppSettingsStore.SCOPE_PINNED)
                                    scopeMenuOpen = false
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.common_all_libraries)) },
                            onClick = {
                                changeLibraryScope(AppSettingsStore.SCOPE_ALL)
                                scopeMenuOpen = false
                            },
                        )
                        state.libraries.forEach { library ->
                            DropdownMenuItem(
                                text = { Text(library.name) },
                                onClick = {
                                    changeLibraryScope(AppSettingsStore.scopeForLibrary(library.id))
                                    scopeMenuOpen = false
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_pin_libraries)) },
                            onClick = {
                                scopeMenuOpen = false
                                showPinSheet = true
                            },
                        )
                    }
                }
            },
        )
    }
    // Book and series cards use exactly the same capability-gated menu specification as the
    // dashboard, library and detail pages: no per-tab copy of the action list.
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
                    onAddToReadList = { addBookTarget = book },
                    onEdit = { editBookTarget = book },
                    onAnalyze = { viewModel.analyzeBook(book) },
                    onRefresh = { viewModel.refreshBookMetadata(book) },
                    onRefreshCover = { viewModel.refreshCover(book.id) },
                    onShare = { viewModel.bookWebUrl(book)?.let { shareText(context, it) } },
                    onDelete = { deleteBookTarget = book },
                ),
            ),
            onDismiss = { menuBook = null },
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
                    onDownload = { viewModel.downloadSeries(series) },
                    onAddToCollection = { addTarget = series },
                    onAddToReadList = { addSeriesReadListTarget = series },
                    onEdit = { editSeriesTarget = series },
                    onAnalyze = { viewModel.analyzeSeries(series) },
                    onRefresh = { viewModel.refreshSeriesMetadata(series) },
                    onRefreshCover = { viewModel.refreshCover(series.id) },
                    onShare = { viewModel.seriesWebUrl(series)?.let { shareText(context, it) } },
                    onDelete = { deleteSeriesTarget = series },
                ),
            ),
            onDismiss = { menuSeries = null },
        )
    }
    addTarget?.let { series ->
        LaunchedEffect(series) { viewModel.ensureListTargets() }
        val targets = viewModel.listTargets.collectAsStateWithLifecycle().value
        AddToListSheet(
            collections = targets?.first.orEmpty(),
            readLists = emptyList(),
            selection = ListSelection(seriesIds = listOf(series.id)),
            onSelect = { entry ->
                viewModel.addToList(entry, series = series, book = null) { addTarget = null }
            },
            onDismiss = { addTarget = null },
        )
    }
    addBookTarget?.let { book ->
        LaunchedEffect(book) { viewModel.ensureListTargets() }
        val targets = viewModel.listTargets.collectAsStateWithLifecycle().value
        AddToListSheet(
            collections = emptyList(),
            readLists = targets?.second.orEmpty(),
            selection = ListSelection(bookIds = listOf(book.id)),
            onSelect = { entry ->
                viewModel.addToList(entry, series = null, book = book) { addBookTarget = null }
            },
            onDismiss = { addBookTarget = null },
        )
    }
    addSeriesReadListTarget?.let { series ->
        LaunchedEffect(series) { viewModel.ensureListTargets() }
        val targets = viewModel.listTargets.collectAsStateWithLifecycle().value
        AddToListSheet(
            collections = emptyList(),
            readLists = targets?.second.orEmpty(),
            selection = ListSelection(seriesIds = listOf(series.id)),
            onSelect = { entry ->
                viewModel.addSeriesToReadList(entry, series)
                addSeriesReadListTarget = null
            },
            onDismiss = { addSeriesReadListTarget = null },
        )
    }
    // Metadata edit sheets and delete confirmations use the same components as the library/detail pages.
    editSeriesTarget?.let { series ->
        SeriesEditSheet(
            series = series,
            loadValues = { viewModel.seriesEditValues(series.id) },
            onSave = { body ->
                viewModel.saveSeriesMetadata(series.id, body) { ok -> if (ok) editSeriesTarget = null }
            },
            onDismiss = { editSeriesTarget = null },
        )
    }
    editBookTarget?.let { book ->
        BookEditSheet(
            book = book,
            meta = null,
            loadMeta = { viewModel.bookMetadata(book.id) },
            onSave = { draft ->
                viewModel.saveBookMetadata(book.id, book.title, draft) { ok -> if (ok) editBookTarget = null }
            },
            onDismiss = { editBookTarget = null },
        )
    }
    deleteSeriesTarget?.let { series ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.series_delete_files_title),
            message = stringResource(R.string.series_delete_files_message, series.title),
            onConfirm = { viewModel.deleteSeries(series) { deleteSeriesTarget = null } },
            onDismiss = { deleteSeriesTarget = null },
        )
    }
    deleteBookTarget?.let { book ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.book_delete_files_title),
            message = stringResource(R.string.book_delete_files_message, book.title),
            onConfirm = { viewModel.deleteBook(book) { deleteBookTarget = null } },
            onDismiss = { deleteBookTarget = null },
        )
    }

    // Long-press on a collection/read list result uses the same menu spec as the Lists tab.
    menuEntry?.let { (entryScope, entry) ->
        ContextMenuSheet(
            items = listEntryCardMenuItems(
                kind = if (entryScope == SearchScope.Collections) {
                    ListEntryMenuKind.Collection
                } else {
                    ListEntryMenuKind.ReadList
                },
                capabilities = cardCapabilities,
                pinned = entry.pinned,
                ownerId = entry.ownerId,
                actions = ListEntryMenuActions(
                    onTogglePin = { viewModel.togglePinned(entryScope, entry) },
                    onEdit = { editEntry = entryScope to entry },
                    onRefreshCover = { viewModel.refreshCover(entry.id) },
                    onShare = if (entryScope == SearchScope.ReadLists) {
                        { viewModel.readListWebUrl(entry)?.let { shareText(context, it) } }
                    } else {
                        null
                    },
                    onDelete = { deleteEntry = entryScope to entry },
                ),
            ),
            onDismiss = { menuEntry = null },
        )
    }
    deleteEntry?.let { (entryScope, entry) ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.lists_delete_item_title, stringResource(entryScope.labelRes)),
            message = stringResource(R.string.lists_delete_item_message, entry.title),
            onConfirm = {
                if (entryScope == SearchScope.Collections) {
                    viewModel.deleteCollection(entry) { deleteEntry = null }
                } else {
                    viewModel.deleteReadList(entry) { deleteEntry = null }
                }
            },
            onDismiss = { deleteEntry = null },
        )
    }
    editEntry?.let { (entryScope, entry) ->
        if (entryScope == SearchScope.Collections) {
            CollectionEditSheet(
                onSave = { name, ordered ->
                    viewModel.saveCollection(entry, name, ordered) { ok -> if (ok) editEntry = null }
                },
                onDismiss = { editEntry = null },
                initialName = entry.title,
                initialOrdered = entry.ordered ?: false,
                isEdit = true,
                onDelete = { viewModel.deleteCollection(entry) { ok -> if (ok) editEntry = null } },
            )
        } else {
            ReadListEditSheet(
                onSave = { name, summary, ordered ->
                    viewModel.saveReadList(entry, name, summary, ordered) { ok -> if (ok) editEntry = null }
                },
                onDismiss = { editEntry = null },
                initialName = entry.title,
                initialSummary = entry.summary.orEmpty(),
                initialOrdered = entry.ordered ?: true,
                isEdit = true,
                onDelete = { viewModel.deleteReadList(entry) { ok -> if (ok) editEntry = null } },
            )
        }
    }

    // Pin-editing sheet (mirrors iOS LibraryPickerSheet)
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
}

/** Grouped results area: a single scope is an adaptive grid with bottom paging; "All" is a dashboard-style
 *  grouped horizontal-scroll preview with a "More" entry per group. */
@Composable
private fun SearchResults(
    state: BrowseUiState,
    query: String,
    scope: SearchScope,
    layout: BrowseLayout,
    gridState: LazyGridState,
    groupedListState: LazyListState,
    onShowMore: (SearchScope) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onSeriesLongClick: (Series) -> Unit = {},
    onOpenBook: (Book) -> Unit,
    onOpenReadList: (Int) -> Unit,
    onOpenCollection: (Int) -> Unit,
    onEntryLongClick: (SearchScope, SampleData.ListEntry) -> Unit = { _, _ -> },
    onLoadMore: () -> Unit,
    onLoadMoreKind: (SearchScope) -> Unit,
    onReadBook: (Book) -> Unit = {},
    onBookLongClick: (Book) -> Unit = {},
) {
    if (scope == SearchScope.All) {
        GroupedSearchResults(
            state = state,
            query = query,
            layout = layout,
            listState = groupedListState,
            onShowMore = onShowMore,
            onLoadMoreKind = onLoadMoreKind,
            onOpenSeries = onOpenSeries,
            onSeriesLongClick = onSeriesLongClick,
            onOpenReadList = onOpenReadList,
            onOpenCollection = onOpenCollection,
            onReadBook = onReadBook,
            onBookLongClick = onBookLongClick,
            onEntryLongClick = onEntryLongClick,
        )
        return
    }
    // Bottom detection: request the next page once the last visible item enters the final 6;
    // the VM guards against loading/no-more itself.
    val shouldLoadMore by remember(gridState) {
        derivedStateOf {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(shouldLoadMore, state.hasMore, state.loading, state.loadingMore) {
        if (shouldLoadMore && state.hasMore && !state.loading && !state.loadingMore) onLoadMore()
    }
    val gridColumns = when (layout) {
        BrowseLayout.List -> GridCells.Fixed(1)
        BrowseLayout.Grid -> GridCells.Adaptive(minSize = 110.dp)
        BrowseLayout.LargeGrid -> GridCells.Adaptive(minSize = 160.dp)
    }
    LazyVerticalGrid(
        columns = gridColumns,
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = 16.dp + LocalNavOverlaySpace.current,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.loading) {
            item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }
        state.error?.let { error ->
            item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
        if (!state.loading && state.error == null) {
            if (!state.hasSession) {
                item(key = "hint-offline", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = stringResource(R.string.browse_hint_offline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else if (query.isBlank()) {
                item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = stringResource(R.string.browse_hint_enter_query),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else if (state.isEmpty) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = stringResource(R.string.browse_hint_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                if (state.series.isNotEmpty() && (scope == SearchScope.All || scope == SearchScope.Series)) {
                    item(key = "header-series", span = { GridItemSpan(maxLineSpan) }) {
                        ResultSectionHeader(stringResource(R.string.common_series))
                    }
                    items(
                        state.series,
                        key = { "series-${it.id}" },
                        span = if (layout == BrowseLayout.List) {
                            { GridItemSpan(maxLineSpan) }
                        } else {
                            null
                        },
                    ) { series ->
                        if (layout == BrowseLayout.List) {
                            SeriesListRow(
                                series = series,
                                onClick = { onOpenSeries(series) },
                                onLongClick = { onSeriesLongClick(series) },
                            )
                        } else {
                            SeriesGridCard(
                                series = series,
                                onClick = { onOpenSeries(series) },
                                onLongClick = { onSeriesLongClick(series) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (state.books.isNotEmpty() && (scope == SearchScope.All || scope == SearchScope.Books)) {
                    item(key = "header-books", span = { GridItemSpan(maxLineSpan) }) {
                        ResultSectionHeader(stringResource(R.string.browse_scope_books))
                    }
                    items(
                        state.books,
                        key = { "book-${it.id}" },
                        span = if (layout == BrowseLayout.List) {
                            { GridItemSpan(maxLineSpan) }
                        } else {
                            null
                        },
                    ) { book ->
                        if (layout == BrowseLayout.List) {
                            BookListRow(
                                book = book,
                                onClick = { onReadBook(book) },
                                onLongClick = { onBookLongClick(book) },
                            )
                        } else {
                            BookGridCard(
                                book = book,
                                onClick = { onReadBook(book) },
                                onLongClick = { onBookLongClick(book) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                // Collections before read lists, matching the lists tab's group order.
                if (state.collections.isNotEmpty() && (scope == SearchScope.All || scope == SearchScope.Collections)) {
                    item(key = "header-collections", span = { GridItemSpan(maxLineSpan) }) {
                        ResultSectionHeader(stringResource(R.string.browse_scope_collections))
                    }
                    items(
                        state.collections,
                        key = { "collection-${it.id}" },
                        span = if (layout == BrowseLayout.List) {
                            { GridItemSpan(maxLineSpan) }
                        } else {
                            // A full-line span would stretch the cover to the screen's width; the
                            // adaptive cell is the same width the Lists tab draws its cards at.
                            null
                        },
                    ) { entry ->
                        if (layout == BrowseLayout.List) {
                            SearchListRow(
                                entry = entry,
                                onClick = { onOpenCollection(entry.id) },
                                onLongClick = { onEntryLongClick(SearchScope.Collections, entry) },
                            )
                        } else {
                            ListEntryCard(
                                entry = entry,
                                onClick = { onOpenCollection(entry.id) },
                                onLongClick = { onEntryLongClick(SearchScope.Collections, entry) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (state.readLists.isNotEmpty() && (scope == SearchScope.All || scope == SearchScope.ReadLists)) {
                    item(key = "header-readlists", span = { GridItemSpan(maxLineSpan) }) {
                        ResultSectionHeader(stringResource(R.string.browse_scope_readlists))
                    }
                    items(
                        state.readLists,
                        key = { "readlist-${it.id}" },
                        span = if (layout == BrowseLayout.List) {
                            { GridItemSpan(maxLineSpan) }
                        } else {
                            null
                        },
                    ) { entry ->
                        if (layout == BrowseLayout.List) {
                            SearchListRow(
                                entry = entry,
                                onClick = { onOpenReadList(entry.id) },
                                onLongClick = { onEntryLongClick(SearchScope.ReadLists, entry) },
                            )
                        } else {
                            ListEntryCard(
                                entry = entry,
                                onClick = { onOpenReadList(entry.id) },
                                onLongClick = { onEntryLongClick(SearchScope.ReadLists, entry) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
        // Bottom loading row: shown while another page exists; reaching the bottom auto-requests it
        if (!state.loading && state.hasMore) {
            item(key = "load-more", span = { GridItemSpan(maxLineSpan) }) {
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

/** Section header (dashboard SectionHeader style, text only). */
@Composable
private fun ResultSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** "All" results: dashboard-style groups — a section header (title + "More ›") plus a horizontally
 *  scrolling preview per group. Previews always use horizontal cards (list layout does not apply);
 *  card width follows the grid setting: grid = medium card / large grid = large card. */
@Composable
private fun GroupedSearchResults(
    state: BrowseUiState,
    query: String,
    layout: BrowseLayout,
    listState: LazyListState,
    onShowMore: (SearchScope) -> Unit,
    onLoadMoreKind: (SearchScope) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onOpenReadList: (Int) -> Unit,
    onOpenCollection: (Int) -> Unit,
    onReadBook: (Book) -> Unit,
    onBookLongClick: (Book) -> Unit,
    onSeriesLongClick: (Series) -> Unit = {},
    onEntryLongClick: (SearchScope, SampleData.ListEntry) -> Unit = { _, _ -> },
) {
    // Group preview card width matches the dashboard card tiers (large grid uses large cards)
    val previewCardWidth = if (layout == BrowseLayout.LargeGrid) {
        DashboardCardKind.Large.widthDp.dp
    } else {
        DashboardCardKind.Medium.widthDp.dp
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp + LocalNavOverlaySpace.current),
    ) {
        if (state.loading) {
            item(key = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }
        state.error?.let { error ->
            item(key = "error") {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 24.dp),
                )
            }
        }
        if (!state.loading && state.error == null) {
            when {
                !state.hasSession -> item(key = "hint-offline") {
                    SearchHint(stringResource(R.string.browse_hint_offline))
                }
                query.isBlank() -> item(key = "hint") {
                    SearchHint(stringResource(R.string.browse_hint_enter_query))
                }
                state.isEmpty -> item(key = "empty") {
                    SearchHint(stringResource(R.string.browse_hint_no_results))
                }
                else -> {
                    if (state.series.isNotEmpty()) {
                        item(key = "section-series") {
                            SearchGroup(
                                title = stringResource(R.string.common_series),
                                count = state.seriesTotal,
                                showMore = state.seriesHasMore,
                                onShowMore = { onShowMore(SearchScope.Series) },
                                hasMore = state.seriesHasMore,
                                loadingMore = state.loadingMore,
                                onLoadMore = { onLoadMoreKind(SearchScope.Series) },
                            ) {
                                items(state.series, key = { "series-${it.id}" }) { series ->
                                    SeriesGridCard(
                                        series = series,
                                        onClick = { onOpenSeries(series) },
                                        onLongClick = { onSeriesLongClick(series) },
                                        modifier = Modifier.width(previewCardWidth),
                                        reserveProgressSpace = true,
                                    )
                                }
                            }
                        }
                    }
                    if (state.books.isNotEmpty()) {
                        item(key = "section-books") {
                            SearchGroup(
                                title = stringResource(R.string.browse_scope_books),
                                count = state.booksTotal,
                                showMore = state.booksHasMore,
                                onShowMore = { onShowMore(SearchScope.Books) },
                                hasMore = state.booksHasMore,
                                loadingMore = state.loadingMore,
                                onLoadMore = { onLoadMoreKind(SearchScope.Books) },
                            ) {
                                items(state.books, key = { "book-${it.id}" }) { book ->
                                    BookGridCard(
                                        book = book,
                                        onClick = { onReadBook(book) },
                                        onLongClick = { onBookLongClick(book) },
                                        modifier = Modifier.width(previewCardWidth),
                                        reserveProgressSpace = true,
                                    )
                                }
                            }
                        }
                    }
                    // Collections before read lists, matching the lists tab's group order.
                    if (state.collections.isNotEmpty()) {
                        item(key = "section-collections") {
                            SearchGroup(
                                title = stringResource(R.string.browse_scope_collections),
                                count = state.collectionsTotal,
                                showMore = state.collectionsHasMore,
                                onShowMore = { onShowMore(SearchScope.Collections) },
                                hasMore = state.collectionsHasMore,
                                loadingMore = state.loadingMore,
                                onLoadMore = { onLoadMoreKind(SearchScope.Collections) },
                            ) {
                                items(state.collections, key = { "collection-${it.id}" }) { entry ->
                                    ListEntryCard(
                                        entry = entry,
                                        onClick = { onOpenCollection(entry.id) },
                                        onLongClick = { onEntryLongClick(SearchScope.Collections, entry) },
                                        modifier = Modifier.width(previewCardWidth),
                                    )
                                }
                            }
                        }
                    }
                    if (state.readLists.isNotEmpty()) {
                        item(key = "section-readlists") {
                            SearchGroup(
                                title = stringResource(R.string.browse_scope_readlists),
                                count = state.readListsTotal,
                                showMore = state.readListsHasMore,
                                onShowMore = { onShowMore(SearchScope.ReadLists) },
                                hasMore = state.readListsHasMore,
                                loadingMore = state.loadingMore,
                                onLoadMore = { onLoadMoreKind(SearchScope.ReadLists) },
                            ) {
                                items(state.readLists, key = { "readlist-${it.id}" }) { entry ->
                                    ListEntryCard(
                                        entry = entry,
                                        onClick = { onOpenReadList(entry.id) },
                                        onLongClick = { onEntryLongClick(SearchScope.ReadLists, entry) },
                                        modifier = Modifier.width(previewCardWidth),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Search input: a filled pill instead of the outlined M3 field. The stock OutlinedTextField drew a 1dp
 * white outline around a full-width square, which read as a bare box on the dark page; the pill fills with
 * a surface role, keeps a hairline only for definition (brighter while focused) and carries a trailing
 * clear button.
 */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(22.dp)
    // Filled-field role from M3: surfaceContainerHighest in both states.  surfaceContainerHigh
    // (#F0F0F2) is barely distinguishable from the #F7F7F8 light background, so the pill vanished
    // there; focus is carried by the outline instead of by a second fill level.
    val container = MaterialTheme.colorScheme.surfaceContainerHighest
    // primary is white in the dark palette and near-black in the light one, so a single alpha yields
    // two weights. Light strokes read thinner on black than dark strokes read on white, so the rings
    // are tuned apart: 0.42 white on #242428 (≈#7E7E80) and 0.35 black on #E8E8EB (≈#9D9DA0) land
    // at comparable perceived strength and neither reads as an outline.
    val lightSurface = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val outline =
        if (focused) MaterialTheme.colorScheme.primary.copy(alpha = if (lightSurface) 0.35f else 0.42f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    // The clear disc is an inverted chip: a soft neutral under a high-contrast cross.  Its alpha
    // follows the surface polarity — 0.62 on a dark pill yields the reference's pale grey (#9E9EA1),
    // while the same value on the light pill would read as a near-black dot, so it drops to 0.45.
    val clearDisc =
        MaterialTheme.colorScheme.onSurface.copy(alpha = if (lightSurface) 0.45f else 0.62f)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(container, shape)
            .border(1.dp, outline, shape),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource = interactionSource,
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.browse_search_placeholder),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                if (query.isNotEmpty()) {
                    // M3 icon button owns the 44dp touch target and the ripple, but its container is
                    // transparent: the visible 18dp disc is painted inside. One composable therefore
                    // gives a small, quiet glyph and a full-size hit area.
                    FilledIconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(44.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(clearDisc, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.browse_search_clear),
                                tint = MaterialTheme.colorScheme.background,
                                modifier = Modifier.size(9.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}

/** Group container: section header (title · total + "More ›") + horizontal LazyRow (content slot).
 *  "More" is hidden when there are no further results; the strip itself pages when scrolled to
 *  its end, so reaching the dedicated page is no longer the only way to see further results. */
@Composable
private fun SearchGroup(
    title: String,
    count: Long? = null,
    showMore: Boolean,
    onShowMore: () -> Unit,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: () -> Unit = {},
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    // Strip end detection: request this kind's next page once the last visible card is within the
    // final 3, and keep requesting while still parked at the end after an append.
    val stripState = rememberLazyListState()
    val shouldLoadMore by remember(stripState) {
        derivedStateOf {
            val info = stripState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loadingMore, stripState.layoutInfo.totalItemsCount) {
        if (shouldLoadMore && hasMore && !loadingMore) onLoadMore()
    }
    Column(modifier = Modifier.padding(top = 12.dp)) {
        // Fixed height: the title-to-cards gap must not depend on whether "More" is drawn (a TextButton
        // brought its own 48dp touch height, so groups without further results sat tighter).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            if (count != null) {
                // Server-side total ("系列 · 65"), the muted number of the reference search UI.
                Text(
                    text = " · $count",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            if (showMore) {
                // Plain clickable row instead of a TextButton: its content padding kept "More" inset from
                // the 16dp card edge. Bottom padding keeps a 44dp touch target inside the fixed header.
                Row(
                    modifier = Modifier
                        .clickable(onClick = onShowMore)
                        .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.common_more),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        LazyRow(
            state = stripState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content()
            if (hasMore) {
                item(key = "load-more") {
                    // The cards own the strip height; the spinner must not resize their section.
                    Box(
                        modifier = Modifier.width(72.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

/** Hint row (empty-state / guidance for grouped results). */
@Composable
private fun SearchHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp),
    )
}

/** Read list / collection result row: cover + title + count; tapping opens the detail page. */
@Composable
private fun SearchListRow(
    entry: SampleData.ListEntry,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A list has a cover like any book: the first member's, local file or server thumbnail.
        CoverArt(
            title = entry.title,
            hue = entry.hue,
            stableId = entry.id,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)),
            followThumbnailPreference = true,
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = entry.title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                text = pluralStringResource(R.plurals.browse_entry_count, entry.count, entry.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
