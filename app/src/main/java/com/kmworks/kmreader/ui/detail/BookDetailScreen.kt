package com.kmworks.kmreader.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kmworks.kmreader.ui.components.CoverShadowStyle
import com.kmworks.kmreader.ui.components.GlassActionButton
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.GlassTopBarContentHeight
import com.kmworks.kmreader.ui.components.glassPageContentWindowInsets
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.components.hasScrolled
import com.kmworks.kmreader.ui.components.glassBackdropSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch
import androidx.hilt.navigation.compose.hiltViewModel
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.AuthorRole
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BookDetailMeta
import com.kmworks.kmreader.ui.components.AgeRatingBadge
import com.kmworks.kmreader.ui.components.CollapsibleDetailChipFlow
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.DetailChipItem
import com.kmworks.kmreader.ui.components.DetailMembershipSection
import com.kmworks.kmreader.ui.components.DetailTitle
import com.kmworks.kmreader.ui.components.ExpandableDetailSummary
import com.kmworks.kmreader.ui.components.KomgaErrorCodeFormatter
import com.kmworks.kmreader.ui.components.formatDetailDate
import com.kmworks.kmreader.ui.components.languageDisplayName
import com.kmworks.kmreader.ui.components.localizedMetadataSorted
import com.kmworks.kmreader.ui.components.notableEntityGroups
import com.kmworks.kmreader.ui.components.sortedDetailCreators
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.automirrored.filled.FormatTextdirectionLToR
import androidx.compose.material.icons.automirrored.filled.FormatTextdirectionRToL
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.platform.LocalUriHandler
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.kmworks.kmreader.ui.components.mediaStatusDetailLabel
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.notableEntityIcon
import com.kmworks.kmreader.ui.components.DetailAlternateTitles
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.AppMenuItem
import com.kmworks.kmreader.ui.lists.AddToListSheet
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val WideLayoutBreakpoint = 960.dp
private val HeroCoverWidth = 168.dp
private val ActionCardMaxWidth = 480.dp
private val ActionCardShape = RoundedCornerShape(16.dp)

/** Wire tokens of the metadata-filter route parsed by LibraryScreen (internal routing values,
 *  display labels are localized at render time). */
private const val FILTER_KIND_AUTHOR = "author"
private const val FILTER_KIND_TAG = "tag"
private const val FILTER_KIND_NOTABLE = "notable"
private const val FILTER_KIND_PUBLISHER = "publisher"
private const val FILTER_KIND_GENRE = "genre"

/** Actions of the detail page "More" menu (mirrors the entries of the BookDetailView toolbar
 *  Menu). */
enum class BookMenuAction {
    Share, Edit, Analyze, Refresh, Delete
}

/** Book detail page (mirrors BookDetailView.swift): cover hero, metadata rows, action card,
 *  summary and the more menu. */
@Composable
fun BookDetailScreen(
    book: Book,
    seriesTitle: String?,
    onBack: () -> Unit,
    onRead: (Book) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSeries: () -> Unit = {},
    onMarkReadToggle: (Book) -> Unit = {},
    onDownload: (Book) -> Unit = {},
    onAddToReadList: (Book) -> Unit = {},
    onMenuAction: (BookMenuAction) -> Unit = {},
    onOpenReadList: (Int) -> Unit = {},
    onOpenCollection: (Int) -> Unit = {},
    onReadIncognito: () -> Unit = {},
    onBrowseFilter: (String) -> Unit = {},
    /** OneShot publisher/author/genre/tag chips filter Series; notable entities still filter Books. */
    onBrowseSeriesFilter: ((String) -> Unit)? = null,
) {
    BookDetailBody(
        book = book,
        seriesTitle = seriesTitle,
        onBack = onBack,
        onRead = onRead,
        onOpenSeries = onOpenSeries,
        onMarkReadToggle = onMarkReadToggle,
        onDownload = onDownload,
        onAddToReadList = onAddToReadList,
        onMenuAction = onMenuAction,
        onOpenReadList = onOpenReadList,
        onOpenCollection = onOpenCollection,
        onReadIncognito = onReadIncognito,
        onBrowseFilter = onBrowseFilter,
        onBrowseSeriesFilter = onBrowseSeriesFilter,
        modifier = modifier,
    )
}

/** Shared skeleton of the book/one-shot detail pages (mirrors BookDetailContentView; a null
 *  seriesTitle means the one-shot form). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookDetailBody(
    book: Book,
    seriesTitle: String?,
    onBack: () -> Unit,
    onRead: (Book) -> Unit,
    onOpenSeries: () -> Unit,
    onMarkReadToggle: (Book) -> Unit,
    onDownload: (Book) -> Unit,
    onAddToReadList: (Book) -> Unit,
    onMenuAction: (BookMenuAction) -> Unit,
    onOpenReadList: (Int) -> Unit = {},
    onOpenCollection: (Int) -> Unit = {},
    onReadIncognito: () -> Unit = {},
    onBrowseFilter: (String) -> Unit = {},
    /** OneShot publisher/author/genre/tag chips filter Series; notable entities still filter Books. */
    onBrowseSeriesFilter: ((String) -> Unit)? = null,
    // True when hosted inside AppModalDialog (ReaderDetailSheet): the Scaffold must be transparent
    // so the dialog's surfaceContainerHigh card shows through (otherwise it paints the page
    // `background` over the card — pure black in the dark theme — and the dialog shows a different
    // tone than every other sheet), and the action card steps up one tonal level to stay visible.
    inModal: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: BookDetailViewModel = hiltViewModel(),
) {
    var menuOpen by remember { mutableStateOf(false) }
    var addToReadListOpen by remember { mutableStateOf(false) }
    var editOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Strings delivered from deferred callbacks (share intent, save result) are resolved here at
    // composition: stringResource is a composable call, so it cannot run inside those callbacks.
    val shareChooserTitle = stringResource(R.string.book_share_chooser)
    val saveFailedMsg = stringResource(R.string.detail_save_failed)
    // real data: resolve DTO id from registry, fetch book; fall back to sample data
    val state by viewModel.uiState.collectAsState()
    val readLists by viewModel.readLists.collectAsState()
    LaunchedEffect(book.id) { viewModel.load(book.id) }
    // With no DTO on screen (offline, nothing cached) the page paints the entry it was opened with,
    // whose progress is always null. The durable store still knows where the reader stopped, so that
    // fraction fills in until a real book body replaces this one.
    val stateBook = state.book
    val baseBook = if (stateBook == null) {
        state.offlineProgress?.let { book.copy(progress = it) } ?: book
    } else {
        stateBook
    }
    // design mock: mark-read / download toggle locally for instant feedback
    var progressToggled by remember(book.id) { mutableStateOf(false) }
    // Download state: the real file state wins (VM file scan); without a session a local demo
    // toggle is used
    val vmDownloaded by viewModel.downloaded.collectAsState()
    var localDownloaded by remember(book.id) { mutableStateOf(false) }
    val downloaded = vmDownloaded ?: localDownloaded
    val meta = state.meta
    val progress = if (progressToggled) {
        if (baseBook.progress == 1f) null else 1f
    } else {
        baseBook.progress
    }
    val displayed = baseBook.copy(progress = progress)
    val browseSeriesFilter = onBrowseSeriesFilter ?: onBrowseFilter

    // The frosted bar floats inside the page box instead of occupying a Scaffold slot, so the page
    // scrolls underneath it and whatever passes under the row is frosted (same as the tab roots).
    val barHazeState = rememberHazeState()
    val railScrollState = rememberScrollState()
    val detailScrollState = rememberScrollState()
    val narrowScrollState = rememberScrollState()
    val barSheetVisible = railScrollState.hasScrolled() || detailScrollState.hasScrolled() || narrowScrollState.hasScrolled()
    // Bar content shared by the floating glass bar (full page) and the fixed sheet header (modal).
    val barNavigationIcon: @Composable () -> Unit = {
        GlassActionButton(onClick = onBack, hazeState = barHazeState) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
            )
        }
    }
    val barActions: @Composable RowScope.() -> Unit = {
        Box {
            GlassActionButton(onClick = { menuOpen = true }, hazeState = barHazeState) {
                Icon(
                    Icons.Filled.MoreHoriz,
                    contentDescription = stringResource(R.string.common_more),
                )
            }
            KmDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                // On My Device has no server page to point at: the item would only swallow the tap.
                if (!state.isLocal) {
                    AppMenuItem(
                        text = stringResource(R.string.common_share),
                        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            viewModel.bookWebUrl()?.let { url ->
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, url)
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        send,
                                        shareChooserTitle,
                                    ),
                                )
                            }
                            onMenuAction(BookMenuAction.Share)
                        },
                    )
                }
                if (state.isAdmin || state.isLocal) {
                    // Metadata editing works on device too: it writes the catalog row, not the file.
                    AppMenuItem(
                        text = stringResource(R.string.menu_edit_metadata),
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            editOpen = true
                            onMenuAction(BookMenuAction.Edit)
                        },
                    )
                }
                if (state.isAdmin) {
                    AppMenuItem(
                        text = stringResource(R.string.book_analyze),
                        leadingIcon = { Icon(Icons.Outlined.Analytics, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            viewModel.analyze { }
                            onMenuAction(BookMenuAction.Analyze)
                        },
                    )
                }
                // Refresh really does re-read the file on device; Analyze is a server job.
                if (state.isAdmin || state.isLocal) {
                    AppMenuItem(
                        text = stringResource(R.string.book_refresh_metadata),
                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            viewModel.refreshMetadata { }
                            onMenuAction(BookMenuAction.Refresh)
                        },
                    )
                }
                // A local catalog is the user's own: adding a book to a read list needs no role.
                if (state.isAdmin || state.isLocal) {
                    AppMenuItem(
                        text = stringResource(R.string.book_add_to_readlist),
                        leadingIcon = { Icon(Icons.Outlined.PlaylistAdd, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            viewModel.ensureReadListsLoaded()
                            addToReadListOpen = true
                            onAddToReadList(displayed)
                        },
                    )
                }
                val completed = displayed.progress == 1f
                val hasStarted = displayed.progress != null
                if (!completed) {
                    AppMenuItem(
                        text = stringResource(R.string.book_mark_read),
                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            if (!viewModel.setRead(true)) {
                                progressToggled = true
                            }
                            onMarkReadToggle(displayed)
                        },
                    )
                }
                if (hasStarted) {
                    AppMenuItem(
                        text = stringResource(R.string.book_mark_unread),
                        leadingIcon = {
                            Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = null)
                        },
                        onClick = {
                            menuOpen = false
                            if (!viewModel.setRead(false)) {
                                progressToggled = false
                            }
                            onMarkReadToggle(displayed)
                        },
                    )
                }
                if (state.isAdmin) {
                    AppMenuItem(
                        text = stringResource(R.string.common_delete),
                        destructive = true,
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            deleteOpen = true
                            onMenuAction(BookMenuAction.Delete)
                        },
                    )
                }
            }
        }
    }

    // The content box has to start under the status bar: if the Scaffold insets it instead, the
    // scrollers stop at the status bar and the bar has no backdrop for that strip (hard seam).
    Scaffold(
        modifier = modifier,
        containerColor = if (inModal) Color.Transparent else MaterialTheme.colorScheme.background,
        contentWindowInsets = glassPageContentWindowInsets(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (inModal) {
                // Modal host (ReaderDetailSheet): the floating glass bar has no page behind it to
                // frost (the card itself is the surface) and its corner-hugging icons fight the
                // card's 28dp rounded corners, so the sheet gets a fixed header in the card's own
                // tone instead — invisible at rest, covering scrolled content, with a hairline
                // divider that fades in once content scrolls under it (the boundary the glass
                // plate provides on the full page).
                Surface(
                    color = if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                        MiuixTheme.colorScheme.background
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .zIndex(2f),
                ) {
                    Column {
                        CompositionLocalProvider(
                            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(GlassTopBarContentHeight)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                barNavigationIcon()
                                Spacer(Modifier.weight(1f))
                                barActions()
                            }
                        }
                        AnimatedVisibility(visible = barSheetVisible) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            } else {
                GlassTopBar(
                    title = "",
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .zIndex(2f),
                    sheetVisible = false,
                    hazeState = barHazeState,
                    showTitle = false,
                    navigationIcon = barNavigationIcon,
                    actions = barActions,
                )
            }
            if (maxWidth >= WideLayoutBreakpoint) {
                // Wide golden split: info column maxOf(maxWidth*0.382f, 340.dp), both columns
                // scroll independently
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
                        BookHero(
                            displayed,
                            seriesTitle,
                            meta,
                            ageRating = state.seriesAgeRating,
                            centered = true,
                            onOpenSeries = onOpenSeries,
                            onBrowseFilter = onBrowseFilter,
                            onBrowseSeriesFilter = browseSeriesFilter,
                            seriesMeta = state.oneshotEditable,
                            localCover = state.localCoverFile,
                        )
                        BookActionCard(
                            book = displayed,
                            downloaded = downloaded,
                            showNumber = seriesTitle != null,
                            showDownload = !state.isLocal,
                            onRead = onRead,
                            onDownloadToggle = {
                                // Real data enqueues a download; demo data toggles locally
                                if (!viewModel.downloadBook()) {
                                    localDownloaded = !localDownloaded
                                }
                                onDownload(displayed)
                            },
                            onReadIncognito = onReadIncognito,
                            inModal = inModal,
                        )
                        DetailTimestamps(
                            created = meta?.created,
                            lastModified = meta?.lastModified,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(detailScrollState)
                            .padding(
                                start = 24.dp,
                                end = 24.dp,
                                top = glassTopBarTopPadding() + 16.dp,
                                bottom = 16.dp,
                            ),
                    ) {
                        meta?.let {
                            BookSecondaryContent(
                                it,
                                onBrowseFilter = onBrowseFilter,
                                onBrowseSeriesFilter = browseSeriesFilter,
                                seriesMeta = state.oneshotEditable,
                            )
                        }
                        if (!inModal) {
                            if (displayed.oneshot) {
                                DetailMembershipSection(
                                    titleRes = R.string.browse_scope_collections,
                                    icon = Icons.Outlined.CollectionsBookmark,
                                    entries = state.oneshotCollections,
                                    onOpen = onOpenCollection,
                                )
                            }
                            DetailMembershipSection(
                                titleRes = R.string.browse_scope_readlists,
                                icon = Icons.AutoMirrored.Filled.ListAlt,
                                entries = state.readLists,
                                onOpen = onOpenReadList,
                            )
                        }
                    }
                }
            } else {
                // Narrow: hero + action card stay centered (same as the wide rail); only the section under the
                // summary (tag chips, media info, read-list chips) is left aligned so it lines up with the rows
                // around it instead of floating in the middle of the page.
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .glassBackdropSource(barHazeState)
                        .verticalScroll(narrowScrollState)
                        .padding(top = glassTopBarTopPadding() + 16.dp, bottom = 16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BookHero(
                            displayed,
                            seriesTitle,
                            meta,
                            ageRating = state.seriesAgeRating,
                            centered = true,
                            onOpenSeries = onOpenSeries,
                            onBrowseFilter = onBrowseFilter,
                            onBrowseSeriesFilter = browseSeriesFilter,
                            seriesMeta = state.oneshotEditable,
                            localCover = state.localCoverFile,
                        )
                        BookActionCard(
                            book = displayed,
                            downloaded = downloaded,
                            showNumber = seriesTitle != null,
                            showDownload = !state.isLocal,
                            onRead = onRead,
                            onDownloadToggle = {
                                // Real data enqueues a download; demo data toggles locally
                                if (!viewModel.downloadBook()) {
                                    localDownloaded = !localDownloaded
                                }
                                onDownload(displayed)
                            },
                            onReadIncognito = onReadIncognito,
                            inModal = inModal,
                        )
                        DetailTimestamps(
                            created = meta?.created,
                            lastModified = meta?.lastModified,
                        )
                    }
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        meta?.let {
                            BookSecondaryContent(
                                it,
                                onBrowseFilter = onBrowseFilter,
                                onBrowseSeriesFilter = browseSeriesFilter,
                                seriesMeta = state.oneshotEditable,
                            )
                        }
                        if (!inModal) {
                            if (displayed.oneshot) {
                                DetailMembershipSection(
                                    titleRes = R.string.browse_scope_collections,
                                    icon = Icons.Outlined.CollectionsBookmark,
                                    entries = state.oneshotCollections,
                                    onOpen = onOpenCollection,
                                )
                            }
                            DetailMembershipSection(
                                titleRes = R.string.browse_scope_readlists,
                                icon = Icons.AutoMirrored.Filled.ListAlt,
                                entries = state.readLists,
                                onOpen = onOpenReadList,
                            )
                        }
                    }
                }
            }
        }
    }

    // "Add to Read List" picker: real list data, selection calls the API (empty without a session).
    // The selection seeds a read list created from here (Komga refuses a read list without books).
    if (addToReadListOpen) {
        AddToListSheet(
            collections = emptyList(),
            readLists = readLists ?: emptyList(),
            selection = ListSelection(bookIds = listOf(book.id)),
            onCreateReadList = viewModel::createReadListEntry,
            onSelect = { entry ->
                viewModel.addToReadList(entry)
                addToReadListOpen = false
            },
            onDismiss = { addToReadListOpen = false },
        )
    }

    if (editOpen) {
        if (displayed.oneshot) {
            // oneshot: combined series+book editing (mirrors iOS OneShotDetailView →
            // OneshotEditSheet)
            OneshotEditSheet(
                book = displayed,
                meta = meta,
                seriesValues = state.oneshotEditable,
                seriesTitleFallback = seriesTitle ?: displayed.seriesTitle,
                saving = saving,
                onSave = { draft, seriesUpdate ->
                    saving = true
                    viewModel.saveOneshotMetadata(draft, seriesUpdate) { ok ->
                        saving = false
                        if (ok) {
                            editOpen = false
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(saveFailedMsg)
                            }
                        }
                    }
                },
                onDismiss = { if (!saving) editOpen = false },
            )
        } else {
            BookEditSheet(
                book = displayed,
                meta = meta,
                saving = saving,
                onSave = { draft ->
                    saving = true
                    viewModel.saveMetadata(draft) { ok ->
                        saving = false
                        if (ok) {
                            editOpen = false
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(saveFailedMsg)
                            }
                        }
                    }
                },
                onDismiss = { if (!saving) editOpen = false },
            )
        }
    }

    if (deleteOpen) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.book_delete_title),
            message = stringResource(R.string.book_delete_message, displayed.title),
            onConfirm = {
                deleteOpen = false
                viewModel.deleteBook { ok -> if (ok) onBack() }
            },
            onDismiss = { deleteOpen = false },
        )
    }
}

/** Hero: cover, owning-series entry, title, author chips, metadata rows (mirrors the book form of
 *  DetailHeroView). [ageRating] is the owning series' rating, shown only on the one-shot detail
 *  (mirrors iOS OneShotDetailContentView). [seriesMeta] carries the owning series metadata and is
 *  non-null only on the one-shot detail: its publisher joins the creator chips and its language /
 *  reading direction join the metadata rows, as on iOS. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookHero(
    book: Book,
    seriesTitle: String?,
    meta: BookDetailMeta?,
    ageRating: Int?,
    centered: Boolean,
    onOpenSeries: () -> Unit,
    onBrowseFilter: (String) -> Unit = {},
    onBrowseSeriesFilter: (String) -> Unit = onBrowseFilter,
    seriesMeta: SeriesEditValues? = null,
    /** Cover saved with the download; only painted when the server thumbnail is unavailable. */
    localCover: File? = null,
) {
    val localCoverUrl = remember(localCover) {
        localCover?.let { Uri.fromFile(it).toString() }
    }
    val displayLocale = LocalConfiguration.current.locales[0]
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        CoverArt(
            title = seriesTitle ?: book.title,
            hue = book.hue,
            stableId = book.id,
            fallbackImageUrl = localCoverUrl,
            modifier = Modifier
                .width(HeroCoverWidth)
                .aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
            shadowStyle = CoverShadowStyle.Basic,
        )
        Spacer(Modifier.height(16.dp))
        if (seriesTitle != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSeries)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.CollectionsBookmark,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = seriesTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        DetailTitle(
            title = book.title,
            centered = centered,
            trailing = {
                ageRating?.takeIf { it > 0 }?.let { rating ->
                    Spacer(Modifier.width(8.dp))
                    AgeRatingBadge(rating)
                }
            },
        )
        val authors = meta?.authors.orEmpty()
        val publisher = seriesMeta?.publisher?.takeIf { it.isNotBlank() }
        if (authors.isNotEmpty() || publisher != null) {
            // Publisher comes first on OneShot. Ordinary book authors filter Books; all OneShot
            // creator chips filter Series, matching the different iOS NavDestination cases.
            val creatorChips = buildList {
                if (publisher != null) {
                    add(
                        DetailChipItem(
                            text = publisher,
                            icon = Icons.Outlined.Business,
                            value = "$FILTER_KIND_PUBLISHER · $publisher",
                        ),
                    )
                }
                sortedDetailCreators(authors, displayLocale).forEach { creator ->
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
                modifier = Modifier.padding(top = 12.dp),
                onClick = { item ->
                    if (seriesMeta != null) onBrowseSeriesFilter(item.value) else onBrowseFilter(item.value)
                },
            )
        }
        val heroMeta = buildList {
            meta?.releaseDate?.let { releaseDate ->
                add(
                    Icons.Filled.DateRange to
                        stringResource(R.string.book_release_date, releaseDate),
                )
            }
            if (seriesMeta != null) {
                // One-shot: the series-side language / reading direction belong to the hero row
                // group (mirrors OneShotDetailContentView's DetailHeroMetadataGroup)
                seriesMeta.language.takeIf { it.isNotBlank() }?.let {
                    add(Icons.Filled.Public to languageDisplayName(it, displayLocale))
                }
                readingDirectionMeta(seriesMeta.readingDirection)?.let { add(it) }
            }
            meta?.isbn?.takeIf { it.isNotBlank() }?.let { add(Icons.Outlined.QrCode to it) }
        }
        if (centered) {
            // Mirrors DetailHeroMetadataGroup / the series detail: the centered form wraps
            // horizontally instead of giving each item a full row.
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                heroMeta.forEach { (icon, text) -> MetaRow(icon = icon, text = text) }
            }
        } else {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                heroMeta.forEach { (icon, text) -> MetaRow(icon = icon, text = text) }
            }
        }
    }
}

/** Action card: number/page count/read state/download state + the primary button and secondary
 *  actions (mirrors DetailActionCard + BookActionsSection).
 *  The iOS BookActionsSection has only three actions (primary read button + peek + download);
 *  every other action lives in the toolbar menu. */
@Composable
internal fun BookActionCard(
    book: Book,
    downloaded: Boolean,
    showNumber: Boolean,
    onRead: (Book) -> Unit,
    onDownloadToggle: () -> Unit,
    /** False on On My Device: the file on disk *is* the book, so there is nothing to download. */
    showDownload: Boolean = true,
    onReadIncognito: () -> Unit = {},
    // Inside a modal dialog the page `surface` would sit BELOW the dialog's surfaceContainerHigh
    // (inverted hierarchy); step up one tonal level to keep the card lighter than its backdrop.
    inModal: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = ActionCardMaxWidth)
                .fillMaxWidth()
                .background(
                    detailActionCardContainerColor(inModal = inModal),
                    ActionCardShape,
                )
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Mirrors iOS BookDetailContentView: on a media error the status row replaces the
                // number/page count (tinted with detailColor)
                val mediaStatus = mediaStatusDetailLabel(book.mediaStatus)
                if (mediaStatus != null) {
                    Icon(
                        imageVector = when (book.mediaStatus) {
                            "ERROR" -> Icons.Outlined.ErrorOutline
                            "OUTDATED" -> Icons.Outlined.Schedule
                            else -> Icons.Outlined.HelpOutline
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = mediaStatus.second,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = mediaStatus.first,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = mediaStatus.second,
                    )
                } else {
                    if (showNumber) {
                        Text(
                            text = "#${book.number}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = pluralStringResource(
                            R.plurals.book_pages,
                            book.pageCount,
                            book.pageCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Mirrors iOS: marked deleted on the server → red "Unavailable"
                if (book.deleted) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.book_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (showDownload && downloaded) {
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Outlined.Download,
                        contentDescription = stringResource(R.string.book_downloaded),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.book_downloaded),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    book.progress == 1f -> {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.common_completed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    book.progress != null -> {
                        val currentPage = (book.progress * book.pageCount).toInt().coerceAtLeast(1)
                        Icon(
                            Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                R.string.book_progress_pages,
                                currentPage,
                                book.pageCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    else -> {
                        Icon(
                            Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.common_unread),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // Mirrors iOS DetailActionCard: the last read date sits under the read state row
            book.lastReadAtMs?.takeIf { !book.deleted }?.let { readAt ->
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.History,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.book_last_read, mediumDate(readAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            ReadingActionButton(book = book, onRead = { onRead(book) })
            Spacer(Modifier.height(8.dp))
            // secondary row: peek (incognito read) + download toggle (mirrors BookActionsSection)
            // Mirrors iOS optimizedControlSize(.mini): mini capsule (height 28, 13pt text,
            // small icons)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Filled like the rest of the detail actions; an outlined capsule under the white
                // primary button read as a different control family rather than the quieter sibling.
                FilledTonalButton(
                    onClick = onReadIncognito,
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp),
                    shape = CircleShape,
                    colors = detailSecondaryButtonColors(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(
                        Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.book_peek), fontSize = 13.sp, maxLines = 1)
                }
                if (showDownload) {
                    FilledTonalButton(
                        onClick = onDownloadToggle,
                        enabled = !downloaded,
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp),
                        shape = CircleShape,
                        colors = detailSecondaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Icon(
                            if (downloaded) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (downloaded) R.string.book_downloaded else R.string.common_download,
                            ),
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Secondary actions: peek + download toggle (mirrors BookActionsSection, outlined
            // capsules)
        }
    }
}

/** Primary button: primary-colored capsule, action line 15sp semibold on top, detail line
 *  12sp/0.85 below (mirrors ReadingActionButton: label="Resume/Start Reading",
 *  detail="Page N · %"/"N pages"; the book title is not repeated). */
@Composable
private fun ReadingActionButton(book: Book, onRead: () -> Unit) {
    val started = book.progress != null && book.progress != 1f
    val percent = ((book.progress ?: 0f) * 100).toInt()
    val currentPage = ((book.progress ?: 0f) * book.pageCount).toInt().coerceAtLeast(1)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .clickable(onClick = onRead),
        color = MaterialTheme.colorScheme.primary,
        shape = CircleShape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = stringResource(
                        if (started) R.string.book_resume_reading else R.string.book_start_reading,
                    ),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (started) {
                        stringResource(R.string.book_page_progress, currentPage, percent)
                    } else {
                        pluralStringResource(R.plurals.book_pages, book.pageCount, book.pageCount)
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Summary → notable/genre/tag/link flows → alternate titles → media info, mirroring the iOS
 *  BookDetailContentView and OneShotDetailContentView section order. */
@Composable
internal fun BookSecondaryContent(
    meta: BookDetailMeta,
    onBrowseFilter: (String) -> Unit = {},
    onBrowseSeriesFilter: (String) -> Unit = onBrowseFilter,
    seriesMeta: SeriesEditValues? = null,
) {
    val displayLocale = LocalConfiguration.current.locales[0]
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    ExpandableDetailSummary(summary = meta.summary)

    // Notable entities always filter Books, including OneShot. Each kind owns an independent flow.
    notableEntityGroups(meta.notableEntities, displayLocale).forEach { group ->
        CollapsibleDetailChipFlow(
            items = group.entities.map { entity ->
                DetailChipItem(
                    text = entity.name,
                    icon = notableEntityIcon(entity.kind),
                    value = "$FILTER_KIND_NOTABLE · ${entity.kind} · ${entity.name}",
                )
            },
            limit = 6,
            modifier = Modifier.padding(top = 12.dp),
            onClick = { item -> onBrowseFilter(item.value) },
        )
    }

    val genres = localizedMetadataSorted(seriesMeta?.genres.orEmpty(), displayLocale)
    if (genres.isNotEmpty()) {
        CollapsibleDetailChipFlow(
            items = genres.map { genre ->
                DetailChipItem(
                    text = genre,
                    icon = Icons.Outlined.TheaterComedy,
                    value = "$FILTER_KIND_GENRE · $genre",
                )
            },
            limit = 6,
            modifier = Modifier.padding(top = 12.dp),
            onClick = { item -> onBrowseSeriesFilter(item.value) },
        )
    }

    val tags = localizedMetadataSorted(meta.tags, displayLocale)
    if (tags.isNotEmpty()) {
        CollapsibleDetailChipFlow(
            items = tags.map { tag ->
                DetailChipItem(
                    text = tag,
                    icon = Icons.Outlined.Sell,
                    value = "$FILTER_KIND_TAG · $tag",
                )
            },
            limit = 6,
            modifier = Modifier.padding(top = 12.dp),
            onClick = { item ->
                // OneShot tag values come from the book but navigate to a Series filter on iOS.
                if (seriesMeta != null) onBrowseSeriesFilter(item.value) else onBrowseFilter(item.value)
            },
        )
    }

    if (meta.links.isNotEmpty()) {
        CollapsibleDetailChipFlow(
            items = meta.links.map { (label, url) ->
                DetailChipItem(text = label, icon = Icons.Outlined.Link, value = url)
            },
            limit = 6,
            modifier = Modifier.padding(top = 12.dp),
            onClick = { item -> runCatching { uriHandler.openUri(item.value) } },
        )
    }
    // One-shot alternate titles (mirrors iOS SeriesAlternateTitlesView). Shared with the series page.
    DetailAlternateTitles(items = seriesMeta?.alternateTitles.orEmpty())
    Text(
        text = stringResource(R.string.book_media_info),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 20.dp),
    )
    Column(modifier = Modifier.padding(top = 8.dp)) {
        MetaRow(icon = Icons.Outlined.Description, text = meta.format)
        MetaRow(icon = Icons.Outlined.Storage, text = meta.sizeLabel)
        MetaRow(icon = Icons.Outlined.Folder, text = meta.filePath)
    }
    val mediaComment = remember(context, meta.mediaComment) {
        KomgaErrorCodeFormatter.localizedMessage(context, meta.mediaComment)
    }
    mediaComment?.let { comment ->
        // Mirrors iOS BookMediaInfoSection: an orange warning icon with the localized comment in red
        SelectionContainer {
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Color(0xFFFFA726),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = comment,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** Quiet created/modified caption under the action card (mirrors DetailTimestampsView: caption
 *  size, secondary color, no chip chrome). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailTimestamps(
    created: String?,
    lastModified: String?,
    centered: Boolean = true,
) {
    val displayLocale = LocalConfiguration.current.locales[0]
    val rows = buildList {
        created?.takeIf { it.isNotBlank() }?.let {
            add(Icons.Outlined.Event to stringResource(R.string.lists_created_at, formatDetailDate(it, displayLocale)))
        }
        lastModified?.takeIf { it.isNotBlank() }?.let {
            add(Icons.Outlined.Schedule to stringResource(R.string.lists_modified_at, formatDetailDate(it, displayLocale)))
        }
    }
    if (rows.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(
                12.dp,
                if (centered) Alignment.CenterHorizontally else Alignment.Start,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            rows.forEach { (icon, text) -> MetaRow(icon = icon, text = text) }
        }
    }
}

/** Reading-direction hero row (icon + localized label) of the one-shot page. Blank values are hidden;
 *  unknown non-empty tokens use iOS ReadingDirection.fromString's LTR fallback. */
@Composable
private fun readingDirectionMeta(direction: String): Pair<ImageVector, String>? =
    when (direction.uppercase()) {
        "RIGHT_TO_LEFT" -> Icons.AutoMirrored.Filled.FormatTextdirectionRToL to
            stringResource(R.string.series_direction_rtl)

        "VERTICAL" -> Icons.Filled.SwapVert to stringResource(R.string.series_direction_vertical)
        "WEBTOON" -> Icons.Filled.ViewStream to stringResource(R.string.series_direction_webtoon)
        "LEFT_TO_RIGHT" -> Icons.AutoMirrored.Filled.FormatTextdirectionLToR to
            stringResource(R.string.series_direction_ltr)

        "" -> null
        else -> Icons.AutoMirrored.Filled.FormatTextdirectionLToR to
            stringResource(R.string.series_direction_ltr)
    }

/** Medium date of an epoch-millis timestamp (mirrors iOS formattedMediumDate). */
private fun mediumDate(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/** Author role icons, mirrors the AuthorRole.icon of SeriesDetailScreen. */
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

/** Metadata row: icon + one line of text (same as the MetaRow of SeriesDetailScreen). */
@Composable
private fun MetaRow(
    icon: ImageVector?,
    text: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = Modifier.padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = tint,
            )
            Spacer(Modifier.width(8.dp))
        }
        SelectionContainer {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = tint,
            )
        }
    }
}
