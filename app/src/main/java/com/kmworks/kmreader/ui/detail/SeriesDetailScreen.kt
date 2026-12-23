package com.kmworks.kmreader.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatTextdirectionLToR
import androidx.compose.material.icons.automirrored.filled.FormatTextdirectionRToL
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.kmworks.kmreader.R
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kmworks.kmreader.ui.components.CoverShadowStyle
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.glassPageContentWindowInsets
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.glassBackdropSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.hilt.navigation.compose.hiltViewModel
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.AuthorRole
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.data.SeriesStatus
import com.kmworks.kmreader.ui.components.bookCountLineText
import com.kmworks.kmreader.ui.components.completedLastReadText
import com.kmworks.kmreader.ui.components.languageDisplayName
import com.kmworks.kmreader.ui.components.oneshotLineText
import com.kmworks.kmreader.ui.components.pageLabelText
import com.kmworks.kmreader.ui.components.subtitleText
import com.kmworks.kmreader.ui.components.AgeRatingBadge
import com.kmworks.kmreader.ui.components.CollapsibleDetailChipFlow
import com.kmworks.kmreader.ui.components.DetailChipItem
import com.kmworks.kmreader.ui.components.DetailMembershipSection
import com.kmworks.kmreader.ui.components.DetailTitle
import com.kmworks.kmreader.ui.components.ExpandableDetailSummary
import com.kmworks.kmreader.ui.components.combinedSeriesTags
import com.kmworks.kmreader.ui.components.localizedMetadataSorted
import com.kmworks.kmreader.ui.components.notableEntityGroups
import com.kmworks.kmreader.ui.components.sortedDetailCreators
import com.kmworks.kmreader.ui.components.BookGridCard
import com.kmworks.kmreader.ui.components.BookListRow
import com.kmworks.kmreader.ui.components.BrowseFilterChipFlow
import com.kmworks.kmreader.ui.components.BrowseLayout
import com.kmworks.kmreader.ui.components.deviceBrowseLayoutDefault
import com.kmworks.kmreader.ui.components.rememberPersistentBrowseLayout
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.ContextMenuSheet
import com.kmworks.kmreader.ui.components.BookCardMenuActions
import com.kmworks.kmreader.ui.components.CardMenuCapabilities
import com.kmworks.kmreader.ui.components.bookCardMenuItems
import com.kmworks.kmreader.ui.components.rememberBrowseFilterSuggestions
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.DetailAlternateTitles
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.PersistentBrowseOptions
import com.kmworks.kmreader.ui.components.AppMenuItem
import com.kmworks.kmreader.ui.components.notableEntityIcon
import com.kmworks.kmreader.ui.lists.AddToListSheet
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.tracker.TrackerSection
import com.kmworks.kmreader.ui.tracker.TrackerSeriesSheet
import com.kmworks.kmreader.ui.util.shareText
import kotlinx.coroutines.launch

// Mirrors LayoutConfig.detailWideLayoutMinimumWidth = 960 (the threshold for the wide detail layout)
private val WideLayoutBreakpoint = 960.dp
private val HeroCoverWidth = 168.dp
private val ActionCardMaxWidth = 480.dp
private val ActionCardShape = RoundedCornerShape(16.dp)

/** Wire tokens of the metadata-filter route shared with the library screen (this screen emits, it
 *  consumes). Internal routing values only; display labels are localized at render time. */
private const val FILTER_KIND_AUTHOR = "author"
private const val FILTER_KIND_TAG = "tag"
private const val FILTER_KIND_PUBLISHER = "publisher"
private const val FILTER_KIND_GENRE = "genre"
private const val FILTER_KIND_NOTABLE = "notable"

/** Series detail, mirrors KMReader SeriesDetailView / SeriesDetailContentView:
 *  Hero (large cover + centered info) → DetailActionCard (book-count row + continue-reading capsule +
 *  download area) → timestamp → summary → left-aligned genre/tag/link chips → alternate titles → book list
 *  (filter/sort/layout/multi-select row). On wide screens (≥960dp) the left info rail sits beside the book
 *  list, matching SeriesDetailWideLayoutView. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesDetailScreen(
    series: Series,
    onBack: () -> Unit,
    onRead: (Book) -> Unit,
    onBrowseFilter: (String) -> Unit,
    onOpenBook: (Book) -> Unit = {},
    onOpenCollection: (Int) -> Unit = {},
    onReadIncognito: (Book) -> Unit = {},
    /** Navigation after a successful series delete (closes the detail screen). */
    onDeleted: () -> Unit = {},
    viewModel: SeriesDetailViewModel = hiltViewModel(),
) {
    // Real data: on entry, resolve the DTO id through the registry and load the series and its books;
    // fall back to the demo data when there is no session or the series is not registered
    val state by viewModel.uiState.collectAsState()
    // One capability set for every card menu on this page; the shared builders own the gating.
    val cardCapabilities = CardMenuCapabilities(
        isLocal = state.isLocal,
        isAdmin = state.isAdmin,
        komfAvailable = state.komfAvailable,
    )
    val bookBatchState by viewModel.bookBatchState.collectAsState()
    val offline by viewModel.offline.collectAsState()
    LaunchedEffect(series.id) { viewModel.load(series.id) }
    // Instant local feedback for "mark as read"/"mark as unread" on the demo data (no session)
    var demoReadOverride by remember(series.id) { mutableStateOf<Boolean?>(null) }
    val collections by viewModel.collections.collectAsState()
    val readLists by viewModel.readLists.collectAsState()
    val scope = rememberCoroutineScope()
    val displaySeries = (state.series ?: series).let { s ->
        if (state.series != null) {
            s
        } else {
            when (demoReadOverride) {
                true -> s.copy(progress = 1f, unreadCount = 0)
                false -> s.copy(progress = null, unreadCount = s.bookCount)
                null -> s
            }
        }
    }
    val rawBooks = state.books ?: emptyList()
    val books = if (state.books == null && demoReadOverride != null) {
        rawBooks.map { it.copy(progress = if (demoReadOverride == true) 1f else 0f) }
    } else {
        rawBooks
    }
    // Real sessions resolve the target across the whole filtered query; demo rows keep the local fallback.
    val continueBook = if (state.hasSession) state.continueBook else continueReadingBook(books)
    // Mirrors seriesDetailLayout: list / medium grid / large grid, persisted per page;
    // large grid on tablets, the normal grid on phones
    val (booksLayout, setBooksLayout) = rememberPersistentBrowseLayout(
        "seriesDetail",
        deviceBrowseLayoutDefault(tablet = BrowseLayout.LargeGrid),
    )
    // The books-of-a-series panel remembers its own sort/conditions, like the iOS
    // @AppStorage("seriesBookBrowseOptions") view; restoring it re-runs the same query as a manual edit.
    val browseOptions by viewModel.bookBrowseOptions.collectAsState()
    PersistentBrowseOptions(BrowseOptionsScope.SeriesDetail, browseOptions, viewModel::setBookBrowseOptions)
    // Selection state: null = selection mode off; once on, tapping a book toggles it
    // (mirrors BooksListViewForSeries selection mode)
    var selectedIds by remember { mutableStateOf<Set<Int>?>(null) }
    var selectingAll by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var showKomfSheet by remember { mutableStateOf(false) }
    var komfResetConfirm by remember { mutableStateOf(false) }
    var deleteSeriesConfirm by remember { mutableStateOf(false) }
    var showTrackerSheet by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var addToCollectionOpen by remember { mutableStateOf(false) }
    var addSeriesToReadListOpen by remember { mutableStateOf(false) }
    var addSelectedToReadListOpen by remember { mutableStateOf(false) }
    var deleteSelectedOpen by remember { mutableStateOf(false) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchEditLoading by remember { mutableStateOf(false) }
    var batchBookRows by remember { mutableStateOf<List<BookBatchMetadataRow>>(emptyList()) }
    var batchBookIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var batchBookLoadError by remember { mutableStateOf<String?>(null) }
    // Book long-press menu (mirrors iOS: long-pressing in the grid shows BookContextMenu; entering
    // multi-select goes through the toolbar button)
    var menuBook by remember { mutableStateOf<Book?>(null) }
    var addMenuBookToReadListOpen by remember { mutableStateOf(false) }
    // Book metadata edit sheet and delete confirmation (reached from the long-press menu)
    var editBook by remember { mutableStateOf<Book?>(null) }
    var deleteBookConfirm by remember { mutableStateOf<Book?>(null) }
    val context = LocalContext.current
    // Labels handed to deferred callbacks (menus, batch actions, save/share results):
    // stringResource is composable, so they are resolved here and the callbacks only consume them.
    val markReadLabel = stringResource(R.string.book_mark_read)
    val markUnreadLabel = stringResource(R.string.book_mark_unread)
    val downloadLabel = stringResource(R.string.common_download)
    val addToReadListLabel = stringResource(R.string.book_add_to_readlist)
    val editMetadataLabel = stringResource(R.string.menu_edit_metadata)
    val batchBooksLoadFailedMessage = stringResource(R.string.batch_books_load_failed)
    val loadFailedMsg = stringResource(R.string.common_load_failed)
    val shareFailedMsg = stringResource(R.string.detail_share_failed)
    val analyzeFailedMsg = stringResource(R.string.detail_analyze_failed)
    val refreshFailedMsg = stringResource(R.string.detail_refresh_failed)
    val deleteFailedMsg = stringResource(R.string.detail_delete_failed)
    val saveFailedMsg = stringResource(R.string.detail_save_failed)
    // Download state: real file scan result (stableId -> complete) + demo local feedback
    val downloadedMap by viewModel.downloaded.collectAsState()
    var demoDownloaded by remember { mutableStateOf(false) }
    val seriesDownloaded = state.seriesDownloaded || demoDownloaded
    val onDownloadSeries = {
        if (viewModel.downloadSeries()) {
            // Already queued; once finished, downloadedMap is refreshed by the file scan
        } else {
            demoDownloaded = true
        }
    }

    // In-page snackbar (shared by komf jobs and multi-select failure notices)
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(series.id, browseOptions) {
        selectedIds = null
        selectingAll = false
    }
    LaunchedEffect(offline) {
        if (offline && !bookBatchState.isRunning) selectedIds = null
    }
    LaunchedEffect(state.isAdmin, bookBatchState.isRunning) {
        if (!state.isAdmin && !bookBatchState.isRunning) {
            selectedIds = null
            batchEditOpen = false
            deleteSelectedOpen = false
            addSelectedToReadListOpen = false
        }
    }

    // Long-pressing a book while multi-select is off enters multi-select with that book
    // (mirrors the original long-press gesture)
    val toggleSelect: (Book) -> Unit = { book ->
        selectedIds = selectedIds?.let { if (book.id in it) it - book.id else it + book.id }
            ?: setOf(book.id)
    }

    val toggleSelectAll: () -> Unit = toggleSelectAll@{
        if (selectingAll) return@toggleSelectAll
        val total = state.booksTotal ?: books.size
        if (selectedIds?.size == total) {
            selectedIds = emptySet()
            return@toggleSelectAll
        }
        val query = browseOptions
        selectingAll = true
        val started = viewModel.selectAllBooks { ids ->
            selectingAll = false
            if (selectedIds == null || browseOptions != query) return@selectAllBooks
            if (ids == null) {
                scope.launch { snackbarHostState.showSnackbar(loadFailedMsg) }
            } else {
                selectedIds = ids
            }
        }
        if (!started) {
            selectingAll = false
            scope.launch { snackbarHostState.showSnackbar(loadFailedMsg) }
        }
    }

    // The action name only arrives with the event, so the template is formatted at event time;
    // reading it via context is deliberate (stringResource cannot run in this deferred lambda).
    val selectionFailure: suspend (String) -> Unit = { action ->
        @Suppress("LocalContextGetResourceValueCall")
        snackbarHostState.showSnackbar(
            context.getString(R.string.detail_selection_no_data, action),
        )
    }
    val onSelectedMarkRead: (Boolean) -> Unit = { read ->
        val ids = selectedIds.orEmpty()
        if (ids.isNotEmpty()) {
            val started = viewModel.markBooksRead(ids, read) { failedIds ->
                selectedIds = failedIds.takeIf { it.isNotEmpty() }
            }
            if (!started) {
                scope.launch { selectionFailure(if (read) markReadLabel else markUnreadLabel) }
            }
        }
    }
    val onSelectedDownload: () -> Unit = {
        val ids = selectedIds.orEmpty()
        if (ids.isNotEmpty()) {
            if (viewModel.downloadBooks(ids)) {
                selectedIds = null
            } else {
                scope.launch { selectionFailure(downloadLabel) }
            }
        }
    }
    val onSelectedAddToReadList: () -> Unit = {
        if (!selectedIds.isNullOrEmpty()) {
            viewModel.ensureReadListsLoaded()
            addSelectedToReadListOpen = true
        }
    }
    val onSelectedDelete: () -> Unit = {
        if (state.isAdmin && !selectedIds.isNullOrEmpty()) deleteSelectedOpen = true
    }
    val onSelectedEditMetadata: () -> Unit = {
        val selection = selectedIds.orEmpty()
        if (selection.isNotEmpty() && !batchEditLoading) {
            val selectedBookIds = viewModel.selectedBookDtoIds(selection)
            batchEditLoading = true
            scope.launch {
                val result = viewModel.loadSelectedBookMetadata(selection)
                batchEditLoading = false
                if (selectedIds != selection || offline || bookBatchState.isRunning) return@launch
                if (selectedBookIds.isNotEmpty()) {
                    batchBookIds = selectedBookIds
                    batchBookRows = result.rows
                    batchBookLoadError = batchBooksLoadFailedMessage.takeIf {
                        result.failedIds.isNotEmpty()
                    }
                    batchEditOpen = true
                } else {
                    selectionFailure(editMetadataLabel)
                }
            }
        }
    }

    // One-shot komf and selection-batch notifications (in-page snackbar, mirrors ErrorManager notifications)
    LaunchedEffect(viewModel) {
        viewModel.komfEvents.collect { snackbarHostState.showSnackbar(it) }
    }

    // The frosted bar floats inside the page box instead of occupying a Scaffold slot, so the page
    // scrolls underneath it and whatever passes under the row is frosted (same as the tab roots).
    val barHazeState = rememberHazeState()
    val railScrollState = rememberScrollState()
    val narrowBooksListState = rememberLazyListState()
    val booksListState = rememberLazyListState()
    LaunchedEffect(browseOptions) {
        narrowBooksListState.scrollToItem(0)
        booksListState.scrollToItem(0)
    }

    // Floating read capsule (narrow layout only): it takes over from the inline continue-reading
    // capsule once that one has scrolled behind the frosted bar, so the page never shows two reading
    // calls to action and never loses the only one it had. The anchor is measured in viewport
    // coordinates: the inline capsule's bottom edge relative to this page box, which does not scroll —
    // so the rule never has to mix in the scroll offset (and never depends on whether the scroller
    // translates its content in layout or in a graphics layer).
    var readPageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var readCtaAnchorPx by remember(series.id) { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    // Bar bottom edge in the same viewport coordinate space: the page box starts at the top of the
    // window (the Scaffold insets the status bar out), so this is the bar's height plus the insets.
    val barBottomPx = with(density) { glassTopBarTopPadding().toPx() }
    val systemNavigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val selectionContentReserve = if (selectedIds != null) 112.dp else 0.dp

    // The content box has to start under the status bar: if the Scaffold insets it instead, the
    // scrollers stop at the status bar and the bar has no backdrop for that strip (hard seam).
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // Pinned to the page bottom: the book list is long, and the inline row scrolled away with it,
        // forcing the user back to the top to act on the books they had just selected.
        bottomBar = {
            val selection = selectedIds
            if (selection != null) {
                BatchSelectionToolbar(
                    selectedCount = selection.size,
                    totalCount = state.booksTotal ?: books.size,
                    operationState = bookBatchState,
                    addToListLabel = stringResource(R.string.menu_add_to_read_list),
                    onSelectAll = toggleSelectAll,
                    onMarkRead = { onSelectedMarkRead(true) },
                    onMarkUnread = { onSelectedMarkRead(false) },
                    onAddToList = if (state.isAdmin) onSelectedAddToReadList else null,
                    onEditMetadata = if (state.isAdmin) onSelectedEditMetadata else null,
                    onDeleteFiles = if (state.isAdmin) onSelectedDelete else null,
                    onDownload = onSelectedDownload,
                    onCancel = { selectedIds = null },
                )
            }
        },
        contentWindowInsets = glassPageContentWindowInsets(),
    ) { padding ->
        val contentLayoutDirection = LocalLayoutDirection.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                // Keep the FAB's parent height independent of Scaffold.bottomBar. System navigation
                // space is added to scrollers/FAB explicitly below instead of resizing this container.
                .padding(
                    start = padding.calculateLeftPadding(contentLayoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateRightPadding(contentLayoutDirection),
                    bottom = 0.dp,
                )
                // Reference frame for the floating capsule's anchor measurement (does not scroll)
                .onGloballyPositioned { readPageCoords = it },
        ) {
            val isNarrowLayout = maxWidth < WideLayoutBreakpoint
            val hasReadTarget = continueBook != null
            val selectionActive = selectedIds != null
            // Derived, not composed: the scroller changes the anchor on every pixel of scroll, and the
            // page is expensive enough that it should only recompose when the capsule's visibility
            // actually flips.
            val showReadFab by remember(isNarrowLayout, hasReadTarget, selectionActive) {
                derivedStateOf {
                    shouldShowReadFab(
                        isNarrow = isNarrowLayout,
                        hasTarget = hasReadTarget,
                        selectionActive = selectionActive,
                        ctaBottomPx = readCtaAnchorPx,
                        barBottomPx = barBottomPx,
                    )
                }
            }
            GlassTopBar(
                title = displaySeries.title,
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
                    // Mirrors the original detail toolbar's single more menu (edit/komf/reset are admin-only)
                    Box {
                        GlassActionButton(onClick = { moreOpen = true }, hazeState = barHazeState) {
                            Icon(Icons.Filled.MoreHoriz, contentDescription = stringResource(R.string.common_more))
                        }
                        KmDropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                            // On My Device has no server page to point at, so sharing could only fail.
                            if (!state.isLocal) {
                                AppMenuItem(
                                    text = stringResource(R.string.common_share),
                                    leadingIcon = {
                                        Icon(Icons.Filled.Share, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        val url = viewModel.seriesWebUrl()
                                        if (url != null) {
                                            shareText(context, url)
                                        } else {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    shareFailedMsg,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            // Edit/analyze/refresh/delete: admin-gated (mirrors iOS current.isAdmin)
                            if (state.isAdmin || state.isLocal) {
                                AppMenuItem(
                                    text = stringResource(R.string.menu_edit_metadata),
                                    leadingIcon = {
                                        Icon(Icons.Filled.Edit, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        showEditSheet = true
                                    },
                                )
                            }
                            if (state.isAdmin) {
                                AppMenuItem(
                                    text = stringResource(R.string.book_analyze),
                                    leadingIcon = {
                                        Icon(Icons.Filled.MonitorHeart, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        viewModel.analyzeSeries { ok ->
                                            if (!ok) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        analyzeFailedMsg,
                                                    )
                                                }
                                            }
                                        }
                                    },
                                )
                                AppMenuItem(
                                    text = stringResource(R.string.book_refresh_metadata),
                                    leadingIcon = {
                                        Icon(Icons.Filled.Refresh, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        viewModel.refreshSeriesMetadata { ok ->
                                            if (!ok) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        refreshFailedMsg,
                                                    )
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                            // Three komf entries: a kmrs feature + admin-gated (mirrors KomfIntegrationStore)
                            if (state.komfAvailable) {
                                AppMenuItem(
                                    text = stringResource(R.string.komf_identify_menu),
                                    leadingIcon = {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        showKomfSheet = true
                                    },
                                )
                                AppMenuItem(
                                    text = stringResource(R.string.komf_match),
                                    leadingIcon = {
                                        Icon(Icons.Filled.Sync, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        viewModel.komfMatch()
                                    },
                                )
                                AppMenuItem(
                                    text = stringResource(R.string.komf_reset),
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.RestartAlt,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        moreOpen = false
                                        komfResetConfirm = true
                                    },
                                )
                            }
                            // A local catalog is the user's own: adding a series to a list needs no role.
                            if (state.isAdmin || state.isLocal) {
                                AppMenuItem(
                                    text = stringResource(R.string.series_add_to_collection),
                                    leadingIcon = {
                                        Icon(Icons.Outlined.CollectionsBookmark, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        viewModel.ensureCollectionsLoaded()
                                        addToCollectionOpen = true
                                    },
                                )
                                AppMenuItem(
                                    text = stringResource(R.string.menu_add_to_read_list),
                                    leadingIcon = {
                                        Icon(Icons.Outlined.PlaylistAdd, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        viewModel.ensureReadListsLoaded()
                                        addSeriesToReadListOpen = true
                                    },
                                )
                            }
                            // Mirrors the series context menu: "mark as read" only while there are
                            // unread books, "mark as unread" once reading has started.
                            val seriesStarted = displaySeries.progress != null
                            val seriesCompleted = displaySeries.progress == 1f
                            if (!seriesCompleted) {
                                AppMenuItem(
                                    text = stringResource(R.string.book_mark_read),
                                    leadingIcon = {
                                        Icon(Icons.Outlined.CheckCircle, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        // Real data goes through the API (updated inside the VM);
                                        // demo data gets local feedback
                                        if (!viewModel.markSeriesRead(true)) demoReadOverride = true
                                    },
                                )
                            }
                            if (seriesStarted) {
                                AppMenuItem(
                                    text = stringResource(R.string.book_mark_unread),
                                    leadingIcon = {
                                        Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = null)
                                    },
                                    onClick = {
                                        moreOpen = false
                                        if (!viewModel.markSeriesRead(false)) demoReadOverride = false
                                    },
                                )
                            }
                            if (state.isAdmin) {
                                AppMenuItem(
                                    text = stringResource(R.string.detail_delete_menu),
                                    destructive = true,
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        moreOpen = false
                                        deleteSeriesConfirm = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
            if (maxWidth >= WideLayoutBreakpoint) {
                // Wide layout: info rail on the left + book list on the right, both scrolling independently
                // Rail width = max(available width × 0.382, 340), mirroring the original DetailWideLayoutView
                // golden-ratio minor part (width / φ² ≈ 38.2%, with 340 as the minimum usable rail)
                val railWidth = maxOf(maxWidth * 0.382f, 340.dp)
                // One haze source over the whole split instead of one per pane: the bar's backdrop has to
                // be the full width of the page, and a scroller that is only as tall as its own pane
                // leaves the strip behind the bar empty whenever the other pane is the one scrolling.
                Row(modifier = Modifier.fillMaxSize().glassBackdropSource(barHazeState)) {
                    Column(
                        modifier = Modifier
                            .width(railWidth)
                            .fillMaxSize()
                            .verticalScroll(railScrollState)
                            .padding(
                                start = 24.dp,
                                end = 24.dp,
                                top = glassTopBarTopPadding() + 16.dp,
                                bottom = 16.dp + systemNavigationBottom + selectionContentReserve,
                            ),
                    ) {
                        DetailHero(
                            series = displaySeries,
                            centered = true,
                            onBrowseFilter = onBrowseFilter,
                        )
                        DetailActionCard(
                            series = displaySeries,
                            continueBook = continueBook,
                            centered = true,
                            downloaded = seriesDownloaded,
                            onRead = { continueBook?.let(onRead) },
                            onDownload = onDownloadSeries,
                            showDownload = !state.isLocal,
                        )
                        DetailTimestamps(
                            created = state.created,
                            lastModified = state.lastModified,
                            centered = false,
                        )
                        DetailSummary(displaySeries)
                        DetailChips(series = displaySeries, onBrowseFilter = onBrowseFilter)
                        if (state.hasSession && state.trackerSupported) {
                            TrackerSection(
                                links = state.trackerLinks,
                                onManage = { showTrackerSheet = true },
                            )
                        }
                        DetailAlternateTitles(items = state.alternateTitles)
                        DetailMembershipSection(
                            titleRes = R.string.browse_scope_collections,
                            icon = Icons.Outlined.CollectionsBookmark,
                            entries = state.collections,
                            onOpen = onOpenCollection,
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        state = booksListState,
                        contentPadding = PaddingValues(
                            top = glassTopBarTopPadding() + 8.dp,
                            bottom = 8.dp + systemNavigationBottom + selectionContentReserve,
                        ),
                    ) {
                        item(key = "books-toolbar") {
                            BooksToolbar(
                                options = browseOptions,
                                loading = state.loading,
                                layout = booksLayout,
                                onOptionsChange = { viewModel.setBookBrowseOptions(it) },
                                onOpenOptions = { showOptionsSheet = true },
                                onCycleLayout = { setBooksLayout(booksLayout.next) },
                                selectionMode = selectedIds != null,
                                selectionEnabled = state.isAdmin && state.hasSession && !offline && books.isNotEmpty(),
                                onEnterSelection = { selectedIds = emptySet() },
                            )
                        }
                        seriesBookItems(
                            books = books,
                            loading = state.loading,
                            layout = booksLayout,
                            columns = bookGridColumns(this@BoxWithConstraints.maxWidth - railWidth, booksLayout),
                            loadingMore = state.booksLoadingMore,
                            appendError = state.booksAppendError,
                            onLoadMore = viewModel::loadMoreBooks,
                            onReadBook = onRead,
                            onBookLongClick = { menuBook = it },
                            selection = selectedIds,
                            onToggleSelect = toggleSelect,
                        )
                    }
                }
            } else {
                // Phone: hero + action card stay centered (same as the wide rail, and the same as a tablet in
                // portrait); only the metadata block under the summary — notable entities / genres / tags /
                // links / collections — starts at the content edge so it lines up with the book list below
                // instead of floating in the middle of the page.
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .glassBackdropSource(barHazeState),
                    state = narrowBooksListState,
                    contentPadding = PaddingValues(
                        top = glassTopBarTopPadding() + 16.dp,
                        bottom = 16.dp + systemNavigationBottom + selectionContentReserve,
                    ),
                ) {
                    item(key = "series-header") {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            DetailHero(
                                series = displaySeries,
                                centered = true,
                                onBrowseFilter = onBrowseFilter,
                            )
                            DetailActionCard(
                                series = displaySeries,
                                continueBook = continueBook,
                                centered = true,
                                downloaded = seriesDownloaded,
                                onRead = { continueBook?.let(onRead) },
                                onDownload = onDownloadSeries,
                                showDownload = !state.isLocal,
                                readButtonModifier = Modifier.onGloballyPositioned { ctaCoords ->
                                    val page = readPageCoords ?: return@onGloballyPositioned
                                    // Viewport coordinates: the page box does not scroll, so this is where
                                    // the capsule's bottom edge currently sits on screen and the rule can
                                    // compare it straight against the bar's bottom edge.
                                    readCtaAnchorPx = page.localPositionOf(
                                        ctaCoords,
                                        Offset(0f, ctaCoords.size.height.toFloat()),
                                    ).y
                                },
                            )
                            DetailTimestamps(
                                created = state.created,
                                lastModified = state.lastModified,
                                centered = false,
                            )
                            DetailSummary(displaySeries)
                            // Left aligned even though the hero above is centered: this block reads as the start of
                            // the list section and continues into the book list below.
                            DetailChips(displaySeries, centered = false, onBrowseFilter = onBrowseFilter)
                            if (state.hasSession && state.trackerSupported) {
                                TrackerSection(
                                    links = state.trackerLinks,
                                    onManage = { showTrackerSheet = true },
                                )
                            }
                            DetailAlternateTitles(
                                items = state.alternateTitles,
                                centered = false,
                            )
                            DetailMembershipSection(
                                titleRes = R.string.browse_scope_collections,
                                icon = Icons.Outlined.CollectionsBookmark,
                                entries = state.collections,
                                onOpen = onOpenCollection,
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    item(key = "books-toolbar") {
                        BooksToolbar(
                            options = browseOptions,
                            loading = state.loading,
                            layout = booksLayout,
                            onOptionsChange = { viewModel.setBookBrowseOptions(it) },
                            onOpenOptions = { showOptionsSheet = true },
                            onCycleLayout = { setBooksLayout(booksLayout.next) },
                            selectionMode = selectedIds != null,
                            selectionEnabled = state.isAdmin && state.hasSession && !offline && books.isNotEmpty(),
                            onEnterSelection = { selectedIds = emptySet() },
                        )
                    }
                    seriesBookItems(
                        books = books,
                        loading = state.loading,
                        layout = booksLayout,
                        columns = bookGridColumns(this@BoxWithConstraints.maxWidth, booksLayout),
                        loadingMore = state.booksLoadingMore,
                        appendError = state.booksAppendError,
                        onLoadMore = viewModel::loadMoreBooks,
                        onReadBook = onRead,
                        onBookLongClick = { menuBook = it },
                        selection = selectedIds,
                        onToggleSelect = toggleSelect,
                    )
                    if (continueBook != null) {
                        item(key = "read-fab-reserve") {
                            // Reserved for the whole time a reading target exists, not only while the
                            // capsule is visible: toggling the reserve would shift the list under the
                            // finger that is scrolling it.
                            Spacer(Modifier.height(SeriesReadFabBottomReserve))
                        }
                    }
                }
            }
            AutoLoadMoreBooks(
                listState = if (isNarrowLayout) narrowBooksListState else booksListState,
                hasMore = state.booksHasMore,
                loading = state.loading,
                loadingMore = state.booksLoadingMore,
                appendError = state.booksAppendError,
                itemCount = books.size,
                onLoadMore = viewModel::loadMoreBooks,
            )

            // Floating read capsule: narrow layouts only, where the inline capsule can scroll away.
            // Placed after the content branch so it draws above the page, below the frosted bar
            // (which carries zIndex(2f)); the bottom selection bar lives in a Scaffold slot.
            if (isNarrowLayout) {
                AnimatedVisibility(
                    visible = showReadFab,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(
                            end = if (maxWidth < 600.dp) 16.dp else 24.dp,
                            bottom = 16.dp,
                        ),
                    // Enter on the way up, leave faster than it arrived: the capsule is a reappearing
                    // shortcut, and a slow exit would linger over the book the user just tapped.
                    enter = fadeIn(tween(120)) +
                        slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 3 },
                    exit = fadeOut(tween(90)) +
                        slideOutVertically(tween(120)) { it / 3 },
                ) {
                    continueBook?.let { book ->
                        SeriesReadFab(book = book, onRead = { onRead(book) })
                    }
                }
            }
        }
    }

    if (showOptionsSheet) {
        BrowseOptionsSheet(
            initialOptions = browseOptions,
            onConfirm = { viewModel.setBookBrowseOptions(it) },
            onDismiss = { showOptionsSheet = false },
            contentType = BrowseContentType.Books,
            suggestionSeriesStableId = series.id,
            downloadFilterEnabled = !state.isLocal,
        )
    }
    if (showEditSheet) {
        var editSaving by remember { mutableStateOf(false) }
        SeriesEditSheet(
            series = displaySeries,
            values = state.editable,
            saving = editSaving,
            onSave = { dto ->
                editSaving = true
                viewModel.saveMetadata(dto) { ok ->
                    editSaving = false
                    if (ok) showEditSheet = false
                }
            },
            onDismiss = { if (!editSaving) showEditSheet = false },
        )
    }
    if (showKomfSheet) {
        KomfIdentifySheet(
            series = displaySeries,
            books = state.books.orEmpty(),
            ready = true,
            searching = state.komfSearching,
            searchFailed = state.komfSearchFailed,
            results = state.komfSearchResults,
            onSearch = viewModel::komfSearch,
            onIdentify = { provider, providerSeriesId, onSubmitted, onFailed ->
                viewModel.komfIdentify(provider, providerSeriesId, onSubmitted, onFailed)
            },
            onDismiss = { showKomfSheet = false },
        )
    }
    if (komfResetConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.komf_reset),
            message = stringResource(R.string.komf_reset_message),
            confirmText = stringResource(R.string.common_reset),
            onConfirm = viewModel::komfReset,
            onDismiss = { komfResetConfirm = false },
        )
    }
    if (deleteSeriesConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.series_delete_files_title),
            message = stringResource(R.string.series_delete_files_message, displaySeries.title),
            onConfirm = {
                viewModel.deleteSeries { ok ->
                    if (ok) {
                        onDeleted()
                    } else {
                        scope.launch { snackbarHostState.showSnackbar(deleteFailedMsg) }
                    }
                }
            },
            onDismiss = { deleteSeriesConfirm = false },
        )
    }
    if (showTrackerSheet) {
        // TrackerSeriesSheet wires up its own real data via Hilt (TrackerSeriesViewModel)
        TrackerSeriesSheet(
            series = displaySeries,
            alternateTitles = state.editable?.alternateTitles.orEmpty().map { it.second },
            onDismiss = {
                showTrackerSheet = false
                viewModel.refreshTrackerLinks()
            },
        )
    }
    // "Add to collection" picker: real collection data, calls the API after selection (empty without a session).
    // The selection seeds a collection created from here (Komga refuses a collection without series).
    if (addToCollectionOpen) {
        AddToListSheet(
            collections = collections ?: emptyList(),
            readLists = emptyList(),
            selection = ListSelection(seriesIds = listOf(series.id)),
            onCreateCollection = viewModel::createCollectionEntry,
            onSelect = { entry ->
                viewModel.addToCollection(entry)
                addToCollectionOpen = false
            },
            onDismiss = { addToCollectionOpen = false },
        )
    }
    // "Add to read list" picker: every book of the series is appended (Komga read lists accept books only)
    if (addSeriesToReadListOpen) {
        AddToListSheet(
            collections = emptyList(),
            readLists = readLists ?: emptyList(),
            selection = ListSelection(seriesIds = listOf(series.id)),
            onCreateReadList = viewModel::createReadListEntry,
            onSelect = { entry ->
                if (!viewModel.addSeriesToReadList(entry)) {
                    scope.launch { snackbarHostState.showSnackbar(addToReadListLabel) }
                }
                addSeriesToReadListOpen = false
            },
            onDismiss = { addSeriesToReadListOpen = false },
        )
    }
    if (addSelectedToReadListOpen) {
        val ids = selectedIds.orEmpty()
        val orderedIds = viewModel.selectedBookStableIds(ids)
        AddToListSheet(
            collections = emptyList(),
            readLists = readLists ?: emptyList(),
            alreadyInIds = viewModel.listsAlreadyContaining(ids),
            selection = ListSelection(bookIds = orderedIds),
            onCreateReadList = viewModel::createReadListEntry,
            onSelect = { entry ->
                val started = viewModel.addBooksToReadList(entry, ids) { ok ->
                    if (ok) selectedIds = null
                }
                if (!started) scope.launch { selectionFailure(addToReadListLabel) }
                addSelectedToReadListOpen = false
            },
            onDismiss = { addSelectedToReadListOpen = false },
        )
    }
    // Book long-press menu (mirrors iOS: long-pressing in the grid shows BookContextMenu; the series
    // detail screen has no "open series" navigation)
    menuBook?.let { target ->
        ContextMenuSheet(
            items = bookCardMenuItems(
                capabilities = cardCapabilities,
                hasStarted = target.progress != null,
                completed = target.progress == 1f,
                downloaded = downloadedMap[target.id] == true,
                actions = BookCardMenuActions(
                    onRead = { onRead(target) },
                    onReadIncognito = { onReadIncognito(target) },
                    onOpenDetails = { onOpenBook(target) },
                    onMarkRead = { viewModel.markBooksRead(setOf(target.id), true) },
                    onMarkUnread = { viewModel.markBooksRead(setOf(target.id), false) },
                    onDownload = { viewModel.downloadBooks(setOf(target.id)) },
                    onAddToReadList = {
                        viewModel.ensureReadListsLoaded()
                        addMenuBookToReadListOpen = true
                    },
                    onEdit = { editBook = target },
                    onAnalyze = {
                        viewModel.analyzeBook(target.id) { ok ->
                            if (!ok) {
                                scope.launch { snackbarHostState.showSnackbar(analyzeFailedMsg) }
                            }
                        }
                    },
                    onRefresh = {
                        viewModel.refreshBookMetadata(target.id) { ok ->
                            if (!ok) {
                                scope.launch { snackbarHostState.showSnackbar(refreshFailedMsg) }
                            }
                        }
                    },
                    onShare = {
                        val url = viewModel.bookWebUrl(target.id)
                        if (url != null) {
                            shareText(context, url)
                        } else {
                            scope.launch { snackbarHostState.showSnackbar(shareFailedMsg) }
                        }
                    },
                    onDelete = { deleteBookConfirm = target },
                ),
            ),
            onDismiss = { menuBook = null },
        )
    }
    // Book metadata edit sheet (the baseline is loaded: the grid card only carries the card fields)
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
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                saveFailedMsg,
                            )
                        }
                    }
                }
            },
            onDismiss = { editBook = null },
        )
    }
    if (batchEditOpen) {
        selectedIds?.let { ids ->
            val selectedBookIds = batchBookIds
            if (selectedBookIds.isNotEmpty()) {
                BookBatchEditSheet(
                    books = batchBookRows,
                    selectedBookIds = selectedBookIds,
                    saving = bookBatchState.isRunning,
                    completedCount = bookBatchState.completedCount,
                    totalCount = if (bookBatchState.isRunning) {
                        bookBatchState.totalCount
                    } else {
                        selectedBookIds.size
                    },
                    loadError = batchBookLoadError,
                    onRetryLoad = {
                        if (!batchEditLoading && selectedIds == ids && !offline && !bookBatchState.isRunning) {
                            batchEditLoading = true
                            scope.launch {
                                val result = viewModel.loadSelectedBookMetadata(ids)
                                batchEditLoading = false
                                // A retry owns the same editor session; newer rows merge with dirty edits in the sheet.
                                if (selectedIds == ids && batchEditOpen && batchBookIds == selectedBookIds &&
                                    !offline && !bookBatchState.isRunning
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
                        val started = viewModel.updateSelectedBookMetadata(ids, bodies) { failed ->
                            selectedIds = failed.takeIf { it.isNotEmpty() }
                            batchEditOpen = false
                        }
                        if (!started) {
                            scope.launch { selectionFailure(editMetadataLabel) }
                            batchEditOpen = false
                        }
                    },
                    onDismiss = { batchEditOpen = false },
                )
            }
        }
    }
    // Delete book files confirmation (red button; on Komga deleting a book deletes its files, irreversible)
    deleteBookConfirm?.let { book ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.book_delete_files_title),
            message = stringResource(R.string.book_delete_files_message, book.title),
            onConfirm = {
                viewModel.deleteBook(book.id) { ok ->
                    if (!ok) scope.launch { snackbarHostState.showSnackbar(deleteFailedMsg) }
                }
            },
            onDismiss = { deleteBookConfirm = null },
        )
    }
    if (addMenuBookToReadListOpen) {
        menuBook?.let { target ->
            AddToListSheet(
                collections = emptyList(),
                readLists = readLists ?: emptyList(),
                selection = ListSelection(bookIds = listOf(target.id)),
                onCreateReadList = viewModel::createReadListEntry,
                onSelect = { entry ->
                    if (!viewModel.addBooksToReadList(entry, setOf(target.id))) {
                        scope.launch { selectionFailure(addToReadListLabel) }
                    }
                    addMenuBookToReadListOpen = false
                },
                onDismiss = { addMenuBookToReadListOpen = false },
            )
        }
    }
    if (deleteSelectedOpen) {
        val ids = selectedIds.orEmpty()
        ConfirmDeleteDialog(
            title = stringResource(R.string.series_delete_selected_title),
            message = pluralStringResource(
                R.plurals.series_delete_selected_message,
                ids.size,
                ids.size,
            ),
            onConfirm = {
                viewModel.deleteBooks(ids) { failedIds ->
                    selectedIds = failedIds.takeIf { it.isNotEmpty() }
                }
            },
            onDismiss = { deleteSelectedOpen = false },
        )
    }
}

/**
 * Hero: large cover on top with the info below it, mirrors DetailHeroView + SeriesHeroInfoView.
 * [centered] is true on phones and in the wide info rail (the default look); false keeps a left-aligned
 * variant where cover, title, creator chips and meta rows all align to the content edge.
 */
@Composable
private fun DetailHero(
    series: Series,
    centered: Boolean,
    onBrowseFilter: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        CoverArt(
            title = series.title,
            hue = series.hue,
            stableId = series.id,
            modifier = Modifier
                .width(HeroCoverWidth)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
            shadowStyle = CoverShadowStyle.Basic,
        )
        Spacer(Modifier.height(16.dp))
        DetailTitle(
            title = series.title,
            centered = centered,
            trailing = {
                series.ageRating?.takeIf { it > 0 }?.let { rating ->
                    Spacer(Modifier.width(8.dp))
                    AgeRatingBadge(rating)
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        // Publisher precedes role/name-sorted authors; every chip opens the matching Series filter.
        val creatorChips = buildList {
            series.publisher?.let {
                add(
                    DetailChipItem(
                        text = it,
                        icon = Icons.Outlined.Business,
                        value = "$FILTER_KIND_PUBLISHER · $it",
                    ),
                )
            }
            sortedDetailCreators(series.creators, LocalConfiguration.current.locales[0]).forEach { creator ->
                add(
                    DetailChipItem(
                        text = creator.name,
                        icon = creator.role.icon(),
                        value = "$FILTER_KIND_AUTHOR · ${creator.name}",
                    ),
                )
            }
        }
        CollapsibleDetailChipFlow(
            items = creatorChips,
            limit = 4,
            centered = centered,
            onClick = { item -> onBrowseFilter(item.value) },
        )
        Spacer(Modifier.height(12.dp))
        // DetailHeroMetadataGroup: the centered layout (phones and the wide rail) uses a horizontal wrapping
        // flow (wrapping only when a row does not fit), while the left-aligned variant puts each meta item on
        // its own row.
        if (centered) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroMetaItems(series)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HeroMetaItems(series)
            }
        }
    }
}

/** Localized publication-status label; unknown/custom server statuses are shown verbatim. */
@Composable
private fun seriesStatusLabel(token: String): String =
    SeriesStatus.fromApiName(token)?.let { stringResource(it.labelRes) } ?: token

@Composable
private fun HeroMetaItems(series: Series) {
    // Follow the per-app locale rather than Locale.getDefault(), matching the browse filters and
    // recomposing this row when the user changes the app language. The server keeps the original tag.
    val displayLocale = LocalConfiguration.current.locales[0]
    series.releaseDate?.let {
        MetaRow(
            icon = Icons.Filled.DateRange,
            text = it,
        )
    }
    series.status?.let { token ->
        // Mirror Series.statusIcon/statusColor: unknown values keep a quiet question-mark treatment.
        val normalized = token.uppercase()
        MetaRow(
            icon = when (normalized) {
                "ONGOING" -> Icons.Outlined.Bolt
                "ENDED" -> Icons.Outlined.CheckCircle
                "HIATUS" -> Icons.Outlined.Pause
                "ABANDONED" -> Icons.Outlined.ErrorOutline
                else -> Icons.AutoMirrored.Outlined.HelpOutline
            },
            text = seriesStatusLabel(token),
            tint = when (normalized) {
                "ONGOING" -> Color(0xFF007AFF)
                "ENDED" -> Color(0xFF4CAF50)
                "HIATUS" -> Color(0xFFFFA726)
                "ABANDONED" -> Color(0xFFFF3B30)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
    series.language?.let {
        MetaRow(icon = Icons.Filled.Public, text = languageDisplayName(it, displayLocale))
    }
    // Four server tokens, not a boolean: "LEFT_TO_RIGHT" itself contains the substring "RIGHT", so a
    // contains() test used to report every series as RTL and to collapse VERTICAL/WEBTOON into LTR.
    val readingDirection = series.readingDirection.uppercase()
    MetaRow(
        icon = when (readingDirection) {
            "RIGHT_TO_LEFT" -> Icons.AutoMirrored.Filled.FormatTextdirectionRToL
            "VERTICAL" -> Icons.Filled.SwapVert
            "WEBTOON" -> Icons.Filled.ViewStream
            else -> Icons.AutoMirrored.Filled.FormatTextdirectionLToR
        },
        text = when (readingDirection) {
            "RIGHT_TO_LEFT" -> stringResource(R.string.series_direction_rtl)
            "VERTICAL" -> stringResource(R.string.series_direction_vertical)
            "WEBTOON" -> stringResource(R.string.series_direction_webtoon)
            else -> stringResource(R.string.series_direction_ltr)
        },
    )
}

/** Action card: rounded 16 neutral container (maxWidth 480), book-count row + continue-reading capsule + download series.
 *  Mirrors DetailActionCard + SeriesBookCountView + SeriesReadingActionButton + SeriesDownloadActionsSection. */
@Composable
private fun DetailActionCard(
    series: Series,
    continueBook: Book?,
    centered: Boolean,
    downloaded: Boolean,
    onRead: () -> Unit,
    onDownload: () -> Unit,
    /** Applied to the inline reading capsule; the narrow layout measures it to anchor the floating one. */
    readButtonModifier: Modifier = Modifier,
    /** False on On My Device: the files on disk already are the series, so there is nothing to download. */
    showDownload: Boolean = true,
) {
    Column(
        modifier = Modifier
            .padding(top = 16.dp)
            .widthIn(max = ActionCardMaxWidth)
            .fillMaxWidth()
            .background(detailActionCardContainerColor(), ActionCardShape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (centered) Arrangement.Center else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = series.bookCountLineText(),
                style = MaterialTheme.typography.titleSmall,
            )
            // Mirrors the iOS SeriesBookCountView status line; per the user's request the partially-read
            // branch is phrased with the read count (iOS says "N unread"), never showing the word "unread".
            val allReadLabel = stringResource(R.string.series_status_all_read)
            val readingLabel = stringResource(R.string.series_status_reading)
            val statusLabel = when {
                series.unreadCount > 0 && series.unreadCount < series.bookCount ->
                    stringResource(R.string.series_status_partial_read, series.bookCount - series.unreadCount)
                series.progress != null && series.progress < 1f -> readingLabel
                series.unreadCount == 0 && series.bookCount > 0 -> allReadLabel
                else -> stringResource(R.string.common_unread)
            }
            Text(
                text = "  ·  $statusLabel",
                style = MaterialTheme.typography.bodySmall,
                color = when (statusLabel) {
                    allReadLabel -> Color(0xFF4CAF50)
                    readingLabel -> Color(0xFFFFA726)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        if (continueBook != null) {
            ReadingActionButton(
                continueBook = continueBook,
                onRead = onRead,
                modifier = readButtonModifier,
            )
        }
        // Secondary button mirrors iOS optimizedControlSize(.mini): mini capsule (28 high, 13sp text, small icon)
        if (showDownload) {
            FilledTonalButton(
                onClick = onDownload,
                enabled = !downloaded,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                shape = CircleShape,
                colors = detailSecondaryButtonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(
                    if (downloaded) Icons.Outlined.CheckCircle else Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (downloaded) {
                        stringResource(R.string.book_downloaded)
                    } else {
                        stringResource(R.string.series_download)
                    },
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Reading capsule: primary-colored, two lines — the action line at 15sp semibold on top, the target book line at 12sp/0.85 below.
 *  Mirrors SeriesReadingActionButton (label=.subheadline.semibold, detail=.caption, icon .callout). */
@Composable
private fun ReadingActionButton(
    continueBook: Book,
    onRead: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // caption: resume with page/percent when in progress, otherwise start (mirrors readLabel)
    val caption = continueBook.progress?.let { p ->
        if (p > 0f && p < 1f) {
            val page = (p * continueBook.pageCount).toInt().coerceAtLeast(1)
            val percent = (p * 100).toInt()
            stringResource(R.string.series_resume_reading_progress, page, percent)
        } else {
            stringResource(R.string.book_start_reading)
        }
    } ?: stringResource(R.string.book_start_reading)
    Button(
        onClick = onRead,
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = null,
            // 20dp, matching the floating SeriesReadFab: at 16dp the icon looked lost next to the
            // two-line label in this taller capsule.
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = caption,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "#${continueBook.number} - ${continueBook.title}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailSummary(series: Series) {
    val ownSummary = series.summary?.takeIf { it.isNotEmpty() }
    val fallbackSummary = series.booksSummary?.takeIf { it.isNotEmpty() }
    val subtitle = if (ownSummary == null && fallbackSummary != null) {
        series.booksSummaryNumber?.let { stringResource(R.string.detail_summary_from_book, it) }
    } else {
        null
    }
    ExpandableDetailSummary(
        summary = ownSummary ?: fallbackSummary,
        subtitle = subtitle,
    )
}

/** Notable entity / genre / merged tag / link flows, mirroring SeriesDetailChipsView. */
@Composable
private fun DetailChips(
    series: Series,
    centered: Boolean = false,
    onBrowseFilter: (String) -> Unit,
) {
    if (series.notableEntities.isEmpty() && series.genres.isEmpty() &&
        series.tags.isEmpty() && series.bookTags.isEmpty() && series.links.isEmpty()
    ) return
    val uriHandler = LocalUriHandler.current
    val displayLocale = LocalConfiguration.current.locales[0]
    Column(
        modifier = Modifier
            .then(if (centered) Modifier else Modifier.fillMaxWidth())
            .padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        notableEntityGroups(series.notableEntities, displayLocale).forEach { group ->
            CollapsibleDetailChipFlow(
                items = group.entities.map { entity ->
                    DetailChipItem(
                        text = entity.name,
                        icon = notableEntityIcon(entity.kind),
                        value = "$FILTER_KIND_NOTABLE · ${entity.kind} · ${entity.name}",
                    )
                },
                limit = 6,
                centered = centered,
                onClick = { item -> onBrowseFilter(item.value) },
            )
        }
        val genres = localizedMetadataSorted(series.genres, displayLocale)
        if (genres.isNotEmpty()) {
            CollapsibleDetailChipFlow(
                items = genres.map {
                    DetailChipItem(
                        text = it,
                        icon = Icons.Outlined.TheaterComedy,
                        value = "$FILTER_KIND_GENRE · $it",
                    )
                },
                limit = 6,
                centered = centered,
                onClick = { item -> onBrowseFilter(item.value) },
            )
        }
        val tags = combinedSeriesTags(series.tags, series.bookTags, displayLocale)
        if (tags.isNotEmpty()) {
            CollapsibleDetailChipFlow(
                items = tags.map {
                    DetailChipItem(
                        text = it,
                        icon = Icons.Outlined.Sell,
                        value = "$FILTER_KIND_TAG · $it",
                    )
                },
                limit = 6,
                centered = centered,
                onClick = { item -> onBrowseFilter(item.value) },
            )
        }
        if (series.links.isNotEmpty()) {
            CollapsibleDetailChipFlow(
                items = series.links.map { (label, url) ->
                    DetailChipItem(text = label, icon = Icons.Outlined.Link, value = url)
                },
                limit = 6,
                centered = centered,
                onClick = { item -> runCatching { uriHandler.openUri(item.value) } },
            )
        }
    }
}

/** Author role icon, mirroring AuthorRole.icon (writer=pencil / penciller=paintbrush / …). */
private fun AuthorRole.icon(): ImageVector = when (this) {
    AuthorRole.Writer -> Icons.Outlined.Create
    AuthorRole.Penciller -> Icons.Outlined.Brush
    AuthorRole.Inker -> Icons.Outlined.EditNote
    AuthorRole.Colorist -> Icons.Outlined.Palette
    AuthorRole.Letterer -> Icons.Outlined.TextFormat
    AuthorRole.Cover -> Icons.Outlined.Photo
    AuthorRole.Editor -> Icons.Outlined.ContentCut
    AuthorRole.Translator -> Icons.Filled.Public
    AuthorRole.Custom -> Icons.Outlined.Person
}

/** Shared notable-entity icon/label definition: icon → ui/components/NotableEntityUi.kt,
 *  kindLabel → data/SampleData.kt (custom kinds are shown as-is, mirroring iOS kindDisplayName). */

/** Requests another page near the end, and re-evaluates after an append while the user stays parked there. */
@Composable
private fun AutoLoadMoreBooks(
    listState: LazyListState,
    hasMore: Boolean,
    loading: Boolean,
    loadingMore: Boolean,
    appendError: Boolean,
    itemCount: Int,
    onLoadMore: () -> Unit,
) {
    val shouldLoadMore by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loading, loadingMore, appendError, itemCount) {
        if (shouldLoadMore && hasMore && !loading && !loadingMore && !appendError) onLoadMore()
    }
}

private const val LOAD_MORE_THRESHOLD = 6

private fun bookGridColumns(width: Dp, layout: BrowseLayout): Int {
    if (layout == BrowseLayout.List) return 1
    val minCell = if (layout == BrowseLayout.LargeGrid) 160.dp else 108.dp
    return maxOf(2, ((width + 12.dp) / (minCell + 12.dp)).toInt())
}

/**
 * Real lazy book content shared by narrow and wide layouts. List rows are individual items; grid rows are
 * items so only visible cards are composed. Keys retain row identity across appends and same-query reloads.
 */
private fun LazyListScope.seriesBookItems(
    books: List<Book>,
    loading: Boolean,
    layout: BrowseLayout,
    columns: Int,
    loadingMore: Boolean,
    appendError: Boolean,
    onLoadMore: () -> Unit,
    onReadBook: (Book) -> Unit,
    onBookLongClick: (Book) -> Unit,
    selection: Set<Int>?,
    onToggleSelect: (Book) -> Unit,
) {
    if (loading && books.isEmpty()) {
        item(key = "books-loading", contentType = "status") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        }
    } else if (layout == BrowseLayout.List) {
        items(items = books, key = { it.id }, contentType = { "book" }) { book ->
            if (selection == null) {
                BookListRow(
                    book = book,
                    onClick = { onReadBook(book) },
                    onLongClick = { onBookLongClick(book) },
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BookListRow(
                        book = book,
                        onClick = { onToggleSelect(book) },
                        modifier = Modifier.weight(1f),
                    )
                    Checkbox(
                        checked = book.id in selection,
                        onCheckedChange = { onToggleSelect(book) },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
        }
    } else {
        val rows = books.chunked(columns)
        items(
            items = rows,
            key = { row -> row.joinToString(separator = "-", prefix = "book-row:") { it.id.toString() } },
            contentType = { "book-row" },
        ) { row ->
            BooksGridRow(
                books = row,
                columns = columns,
                onReadBook = onReadBook,
                onBookLongClick = onBookLongClick,
                selection = selection,
                onToggleSelect = onToggleSelect,
            )
        }
    }
    if (loadingMore) {
        item(key = "books-loading-more", contentType = "status") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
    if (appendError) {
        item(key = "books-append-error", contentType = "status") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.common_load_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onLoadMore) {
                    Text(stringResource(R.string.common_retry))
                }
            }
        }
    }
}

@Composable
private fun BooksGridRow(
    books: List<Book>,
    columns: Int,
    onReadBook: (Book) -> Unit,
    onBookLongClick: (Book) -> Unit,
    selection: Set<Int>?,
    onToggleSelect: (Book) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        books.forEach { book ->
            Box(modifier = Modifier.weight(1f)) {
                val inSelection = selection != null
                BookGridCard(
                    book = book,
                    onClick = { if (inSelection) onToggleSelect(book) else onReadBook(book) },
                    onLongClick = { if (!inSelection) onBookLongClick(book) },
                )
                if (selection != null && book.id in selection) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.detail_selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .background(MaterialTheme.colorScheme.surface, CircleShape),
                    )
                }
            }
        }
        repeat(columns - books.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Books toolbar: the filter chip flow (layout / presets / sort / active conditions, mirroring
 *  BookFilterView) plus the enter-selection action. Selection actions live in the pinned bottom bar
 *  instead, so they stay reachable while the list is scrolled. */
@Composable
private fun BooksToolbar(
    options: BrowseOptions,
    loading: Boolean,
    layout: BrowseLayout,
    onOptionsChange: (BrowseOptions) -> Unit,
    onOpenOptions: () -> Unit,
    onCycleLayout: () -> Unit,
    selectionMode: Boolean,
    selectionEnabled: Boolean,
    onEnterSelection: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            BrowseFilterChipFlow(
                options = options,
                contentType = BrowseContentType.Books,
                layout = layout,
                onLayoutChange = { onCycleLayout() },
                onOpenOptions = onOpenOptions,
                onApplyPreset = { onOptionsChange(it.options) },
                loading = loading,
            )
        }
        // Hidden while a selection is active: the pinned bar owns the selection actions, and a second
        // entry here would just re-enter the mode the page is already in.
        if (!selectionMode && selectionEnabled) {
            IconButton(onClick = onEnterSelection) {
                Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.detail_multi_select))
            }
        }
    }
}

@Composable
private fun MetaRow(icon: ImageVector?, text: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(tint, CircleShape),
            )
        }
        Spacer(Modifier.width(8.dp))
        SelectionContainer {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = tint,
            )
        }
    }
}
