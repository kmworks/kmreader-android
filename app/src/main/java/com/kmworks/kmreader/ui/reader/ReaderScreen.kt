package com.kmworks.kmreader.ui.reader

import android.app.Activity
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kmworks.kmreader.ui.components.AppModalDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.window.Dialog
import com.kmworks.kmreader.ui.settings.MangaTranslationSettingsContent
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.ReaderAdjacentBooks
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.kmworks.kmreader.core.mangatranslation.TranslationState
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.image.BorderCropTransformation
import com.kmworks.kmreader.core.image.upscale.EnhancementCache
import com.kmworks.kmreader.core.image.upscale.EnhancementDecoder
import com.kmworks.kmreader.core.image.upscale.EnhancementSchedulingPolicy
import com.kmworks.kmreader.core.image.upscale.ImageEnhancer
import com.kmworks.kmreader.core.image.upscale.UpscaleConfig
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BookSaver
import com.kmworks.kmreader.data.NotableEntity
import com.kmworks.kmreader.data.ReaderPage
import com.kmworks.kmreader.data.ReaderPosition
import com.kmworks.kmreader.data.ReaderViewItem
import com.kmworks.kmreader.data.ReaderViewItemAnchor
import com.kmworks.kmreader.data.ReaderViewItemGenerator
import com.kmworks.kmreader.data.cellKey
import com.kmworks.kmreader.data.cellKeys
import com.kmworks.kmreader.data.indexOfPosition
import com.kmworks.kmreader.data.isReaderPreviousEndInsertion
import com.kmworks.kmreader.data.readerPosition
import com.kmworks.kmreader.data.resolveReaderPageTurnTarget
import dagger.hilt.android.EntryPointAccessors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

private val PageFill = Color(0xFF1C1C1F)
private val PageLine = Color.White.copy(alpha = 0.12f)

/** The active reading surface captured before a style or direction switch. */
private class OutgoingReaderState(
    val items: List<ReaderViewItem>,
    val webtoon: LazyListState?,
    val turn: ReaderTurnState?,
)

/** Keeps a zoomed page panned within the scaled content bounds (no blank area revealed). */
internal fun clampReaderPan(pan: Offset, scale: Float, size: IntSize): Offset {
    if (scale <= 1.01f) return Offset.Zero
    if (size.width <= 0 || size.height <= 0) return pan
    val maxX = (size.width * (scale - 1f)) / 2f
    val maxY = (size.height * (scale - 1f)) / 2f
    return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
}

/** Look-ahead geometry probe window, in reader cells (ahead of the preload Wi-Fi gate). */
private const val ProbeWindowBefore = 2
private const val ProbeWindowAfter = 3

/**
 * Comic reader (DIVINA): real page pipeline (ReaderViewModel → BookPagesApi). Every option in the
 * settings sheet is truly applied to the canvas (background / page number / shadow / page-turn
 * animation / tap zones / double tap / long press / preloading / border cropping).
 *
 * Behavior mirrors the original DivinaReaderView / ReaderViewModel 1:1:
 * - Initial page: completed or incognito starts from page 0, otherwise restores readProgress.page
 *   (the VM provides initialPage)
 * - Reading direction and wide-page splitting: the value remembered in the menu wins — a per-book
 *   exception first, then the series value; otherwise direction falls back to the global default /
 *   series metadata chain (resolveReadingDirection) and splitting to the reader default. Layout /
 *   solo cover / rotation stay SESSION-scoped — changes never write back to the defaults (mirrors
 *   @State + reset semantics)
 * - Dual page only in landscape (shouldUseDualPage: width > height && layout != single && direction
 *   not vertical/webtoon); layout == dual forces dual pages (same landscape gating)
 * - Split wide pages: none keeps pages whole / auto·ltr·rtl split into halves. Splitting
 *   only applies on a portrait screen (landscape already shows the spread at full size) and only on
 *   an upright page (a 90°/270° rotation makes the page portrait, so nothing is split); each half is a
 *   crop of one side of the page, never a scaled-down whole spread
 * - ltr / rtl: horizontal paging; vertical: vertical paging; webtoon: continuous vertical scroll
 *   (page width and tap-scroll height are adjustable)
 * - Gestures: tap zones (six layouts + inversion), double-tap zoom (can be disabled), pinch
 *   zoom/pan, long-press context menu (share / solo)
 * - Progress: ReaderProgressRecordingGate (3-page threshold / completed bypass / incognito skip),
 *   flushed on exit
 * - Preloading: ReaderPreloadProfile window + 0.3s debounce + "preload on Wi-Fi only" gating
 * - End of book: the last cell is the end page (previous/next book hint, mirrors the original
 *   ReaderViewItem.end); the next book is opened in this same session, keeping the reader options,
 *   or handed to [onOpenBook] when it is read by another reader (EPUB)
 * - Start of book: symmetric, the first cell is the previous book's end page (the original appends
 *   `.end` after every segment, so the item before a segment's first page is the previous segment's
 *   end page); turning back past it reopens that book on its own progress
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    book: Book,
    onBack: () -> Unit,
    incognito: Boolean = false,
    viewModel: ReaderViewModel = hiltViewModel(),
    settingsViewModel: DivinaSettingsViewModel = hiltViewModel(),
    onVisitSeries: (Book) -> Unit = {},
    onOpenReadList: (Int) -> Unit = {},
    onBrowseFilter: (String) -> Unit = {},
    onBrowseSeriesFilter: (String) -> Unit = onBrowseFilter,
    /** Hands a book another reader owns (EPUB) to the route; [startAtEnd] opens it on its last page. */
    onOpenBook: (Book, Boolean) -> Unit = { _, _ -> },
    /** The read list the entry book was opened from (null from everywhere else); the session keeps its order. */
    readListStableId: Int? = null,
    /** Open the entry book on its last page (explicit end-of-book entry); the seam cards resume progress. */
    startAtEnd: Boolean = false,
    /** DTO id saved with the restored route: resolves the book after process death, before the stable-id registry rebuilds. */
    entryBookDtoId: String? = null,
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val defaultDirection by settingsViewModel.defaultDirection.collectAsStateWithLifecycle()
    val wifiOnlyPreload by settingsViewModel.wifiOnlyPreload.collectAsStateWithLifecycle()
    val darkTheme = androidx.compose.foundation.isSystemInDarkTheme()
    val readerBackground = settings.background.color(darkTheme)
    val pageContentColor = settings.background.contentColor(darkTheme)
    // Adaptive chrome: in solid (capsule) mode the bars are tinted with the reader
    // background itself, so they match the page in every theme and every background
    // option (black/white/gray/sepia/system), and the icons and text use the
    // background's own content color.
    // Gradient mode instead keeps the original always-black scrim with white content:
    // an adaptive scrim fades into the page, so on a same-coloured page the text would
    // end up sitting directly on the page and become unreadable.
    val chromeScrim = readerBackground.copy(alpha = 0.9f)
    val readerGlassBackdrop = rememberReaderGlassBackdrop(
        pageBackground = readerBackground,
        enabled = !settings.controlsGradient,
    )
    val chromeContent = if (settings.controlsGradient) Color.White else pageContentColor
    // Mid-tone between background and content: a free-floating progress track in the
    // scrim colour would vanish on pages matching the reader background, this stays
    // visible on pages of either colour
    val chromeTrack = lerp(readerBackground, pageContentColor, 0.35f)

    // The book on screen: the route's book, replaced when the end page opens the next one (mirrors the
    // original currentBook, which the session keeps while the reader stays open). Saved across process
    // death so a restored reader continues in the book the session had opened, not the route's entry.
    var presentedBook by rememberSaveable(book.id, stateSaver = BookSaver) { mutableStateOf(book) }
    // DTO id paired with the book on screen. Saved alongside presentedBook so a reader continued
    // into a neighbouring book before process death can reload that exact server book; the pair's
    // book id guards against using the old book's mapping while a switch is still loading.
    var presentedDtoBookId by rememberSaveable { mutableIntStateOf(0) }
    var presentedBookDtoId by rememberSaveable { mutableStateOf<String?>(null) }
    val restoredDtoId = when {
        presentedDtoBookId == presentedBook.id -> presentedBookDtoId
        presentedBook.id == book.id -> entryBookDtoId
        else -> null
    }
    // Restored pair after process death: claim the saved stable id as soon as composition commits,
    // before the load asks the repository for a mapping. The host claims the entry book; a book the
    // session continued into only lives in the saved `presentedBook` slot, so it is claimed here.
    // A colliding mapping already registered for this id must lose to the saved one, not hide it.
    // Kept out of `remember`: mutating a global registry inside the calculation is a composition
    // side effect that speculative/abandoned compositions must not perform.
    SideEffect {
        if (restoredDtoId != null && DetailIdRegistry.bookDtoId(presentedBook.id) != restoredDtoId) {
            StableIds.claimBook(presentedBook.id, restoredDtoId)
            DetailIdRegistry.registerBook(presentedBook.id, restoredDtoId)
        }
    }

    // Mirrors the original shouldShowControls (initially false): the chrome stays hidden while
    // loading and reading; only a tap reveals it
    var chromeVisible by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var pageInitialized by remember { mutableStateOf(false) }
    // Which book the current page/layout state was restored for (the end page can open the next one)
    var initializedBookId by remember { mutableIntStateOf(-1) }
    // The initial scroll is a once-per-book operation. Cell lists change as dimensions and siblings
    // arrive, but those updates have their own anchors and must never run the entry scroll again.
    var positionedBookId by remember { mutableIntStateOf(-1) }
    // Progress-reporting gate: do not report until the restored page has scrolled into place
    // (mirrors iOS, where the first observed page is the restored page; otherwise jumping to the
    // restored page would look like a page turn)
    var progressArmed by remember { mutableStateOf(false) }
    // Every new input invalidates an older geometry/style anchor. Effects keyed on this generation
    // restart and rebase to the latest visible cell instead of scrolling a new user turn backwards.
    var navigationGeneration by remember(presentedBook.id) { mutableLongStateOf(0L) }
    var menuOpen by remember { mutableStateOf(false) }

    // Session-scoped reading preferences (mirroring the original @State initial values: seeded from
    // the defaults, never written back). The reading direction is the exception: a direction picked in
    // the menu is remembered for the series (or for one book), so reopening or continuing does not fall
    // back to the series metadata.
    var direction by remember { mutableStateOf<ReadingDirection?>(null) }
    /** The direction remembered for the current book or its series (null = the settings/metadata chain decides). */
    var directionOverride by remember { mutableStateOf<ReadingDirection?>(null) }
    /** True when [directionOverride] came from this book's own exception rather than the series value. */
    var directionIsBookOnly by remember { mutableStateOf(false) }
    /** The wide-page split remembered for the current book or its series (null = the reader defaults decide). */
    var splitWideOverride by remember { mutableStateOf<SplitWidePageMode?>(null) }
    /** True when [splitWideOverride] came from this book's own exception rather than the series value. */
    var splitWideIsBookOnly by remember { mutableStateOf(false) }
    var pageLayout by remember { mutableStateOf<PageLayout?>(null) }
    var splitWideMode by remember { mutableStateOf<SplitWidePageMode?>(null) }
    var soloCoverPage by remember { mutableStateOf<Boolean?>(null) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showPageJump by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showBookNavigation by remember { mutableStateOf(false) }
    var showDetailSheet by remember { mutableStateOf(false) }
    var contextMenuPage by remember { mutableStateOf<ReaderPage?>(null) }

    // A modal sheet dims the whole reader window, so the chrome must not stay painted behind it:
    // its scrim would show through the dim as a band above/below the sheet. chromeVisible itself is
    // left untouched — dismissing the sheet brings the chrome back, and the hidden-chrome page
    // number / progress indicators stay consistent (menuOpen is not a sheet: its popup is anchored
    // to the top bar and closes before any sheet opens).
    val sheetOpen = showSettings || showPageJump || showDetailSheet || contextMenuPage != null
    val readerPanelsOpen = chromeVisible || menuOpen || sheetOpen
    val chromeShown = chromeVisible && !sheetOpen

    // Zoom: double tap toggles between 1x and the configured scale, pinch zooms continuously
    // Session state per book: a neighbouring book opens at its own fit-to-page size, and every
    // explicit navigation (below) also resets it, so a zoomed page never leaks onto another page.
    var zoom by remember(presentedBook.id) { mutableFloatStateOf(1f) }
    var pan by remember(presentedBook.id) { mutableStateOf(Offset.Zero) }
    val zoomed = zoom > 1.01f
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    fun resetZoom() {
        zoom = 1f
        pan = Offset.Zero
    }

    val view = LocalView.current
    // Content band: with "draw under cutout" off the pages are letterboxed out of the notch /
    // punch-hole (the band shows the reader background), on they get the whole screen.
    val contentInset = readerCutoutPadding(settings.drawUnderCutout)

    // Immersive mode: hide system bars while the chrome is hidden, restore them when the chrome
    // appears (mirrors iOS .statusBarHidden(!shouldShowControls))
    DisposableEffect(view, chromeVisible) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chromeVisible) {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    val context = LocalContext.current
    val entryPoint = remember {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ImageLoaderEntryPoint::class.java,
        )
    }
    val sessionLoader by entryPoint.imageCacheStore().pageLoader.collectAsState()
    val imageLoader = sessionLoader ?: remember { SingletonImageLoader.get(context) }
    val imageEnhancer = remember { entryPoint.imageEnhancer() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bookNavigation by viewModel.bookNavigation.collectAsStateWithLifecycle()
    LaunchedEffect(presentedBook, incognito, startAtEnd) {
        viewModel.incognito = incognito
        // The next book starts on its own page instead of inheriting the previous book's
        initializedBookId = -1
        positionedBookId = -1
        // The pager states below are anchored on `page` whenever this is true, so a book switch would
        // otherwise seed the new list with the previous book's page number (and the settled-page watcher
        // would then keep reporting it). Clearing it makes the rebuild anchor on the new book's own
        // initialPage instead; progress reporting is re-armed once that page is actually on screen.
        pageInitialized = false
        progressArmed = false
        // The read list of the entry point only applies to the first load; continuing a list keeps the
        // context the view model already resolved (mirrors resolvedReadListContext living in the session)
        // startAtEnd only applies to the route's entry book: books opened inside this session carry their
        // own resume position (the backward seam passes startAtEnd to openBook instead)
        viewModel.load(
            presentedBook,
            readListStableId,
            startAtEnd = startAtEnd && presentedBook.id == book.id,
            knownDtoId = restoredDtoId,
        )
        val loaded = viewModel.uiState.value
        if (loaded.bookId == presentedBook.id && loaded.bookDtoId != null) {
            presentedDtoBookId = presentedBook.id
            presentedBookDtoId = loaded.bookDtoId
        }
    }
    // Flush unreported progress when leaving the reader (mirrors the original flushProgress)
    DisposableEffect(Unit) {
        onDispose { viewModel.flushProgress(page) }
    }
    DisposableEffect(presentedBook.id) {
        onDispose {
            // Book switch or reader exit: drop every queued enhancement of this reading session and
            // abort the page already inside nativeProcess.
            imageEnhancer.setPaused(false)
            imageEnhancer.nextGeneration()
        }
    }
    val readerPages = uiState.pages
    val soloPages by viewModel.soloPages.collectAsStateWithLifecycle()
    val pageCount = readerPages.size
    val ready = uiState.status == ReaderPagesStatus.Ready

    // After loading: restore the initial page and resolve session preferences. Runs once per book —
    // the reader options are already set when the end page opens the next book, so they are kept
    // (mirrors preserveReaderOptions of the original openAdjacentBook)
    LaunchedEffect(ready, presentedBook.id, uiState.bookId) {
        if (!ready || uiState.bookId != presentedBook.id) return@LaunchedEffect
        if (initializedBookId == presentedBook.id) return@LaunchedEffect
        page = uiState.initialPage ?: 1
        // A direction remembered for this book (an exception) or for its series wins over the session
        // value and the metadata; the session value only carries over when nothing is remembered, so
        // continuing into the next volume of the same series keeps the series choice and a read list
        // that crosses series still picks up each book's own memory.
        val remembered = settingsViewModel.rememberedDirection(uiState.bookDtoId, presentedBook.seriesDtoId)
        // The picker shows what this book actually remembers; a session value carried over from another
        // book is not a memory, so both are refreshed on every book change
        directionOverride = remembered?.value
        directionIsBookOnly = remembered?.perBook ?: false
        if (remembered != null) {
            direction = remembered.value
        } else if (direction == null) {
            direction = resolveReadingDirection(
                seriesDirection = readingDirectionFromSeriesToken(uiState.seriesDirection),
                forceDefault = settings.forceDefaultDirection,
                defaultDirection = defaultDirection,
            )
        }
        if (pageLayout == null) pageLayout = settings.defaultPageLayout
        // Wide-page split is remembered like the direction (series-wide, with per-book exceptions)
        val rememberedSplit = settingsViewModel.rememberedSplitWideMode(uiState.bookDtoId, presentedBook.seriesDtoId)
        splitWideOverride = rememberedSplit?.value
        splitWideIsBookOnly = rememberedSplit?.perBook ?: false
        if (rememberedSplit != null) {
            splitWideMode = rememberedSplit.value
        } else if (splitWideMode == null) {
            splitWideMode = settings.defaultSplitWideMode
        }
        if (soloCoverPage == null) soloCoverPage = settings.defaultSoloCoverPage
        initializedBookId = presentedBook.id
        pageInitialized = true
    }

    val directionNow = direction ?: defaultDirection
    val pageLayoutNow = pageLayout ?: settings.defaultPageLayout
    val splitWideNow = splitWideMode ?: settings.defaultSplitWideMode
    val soloCoverNow = soloCoverPage ?: settings.defaultSoloCoverPage

    val isWebtoon = directionNow == ReadingDirection.Webtoon
    val isVertical = directionNow == ReadingDirection.Vertical
    val isPaged = !isWebtoon && !isVertical
    // A direction change switches to another display surface fitted to the page; never carry a
    // zoom/pan from the previous surface into it.
    LaunchedEffect(presentedBook.id, directionNow) {
        zoom = 1f
        pan = Offset.Zero
    }

    // Dual-page gating (mirrors the original shouldUseDualPage: landscape only; no dual pages for webtoon/vertical)
    val configuration = LocalConfiguration.current
    val isLandscapeScreen = configuration.screenWidthDp > configuration.screenHeightDp
    val allowDualPairs = isLandscapeScreen && pageLayoutNow != PageLayout.Single && isPaged
    val forceDualPairs = allowDualPairs && pageLayoutNow == PageLayout.Dual
    val noCover = !(soloCoverNow && allowDualPairs)

    // Split wide pages only applies in portrait: a landscape screen already shows the spread at full
    // size, so cutting it in half there only squeezes the page. A 90°/270° page rotation turns a wide
    // page into a portrait one, which the original does not split either (its effectiveOrientation is
    // portrait, so the wide-page split eligibility check fails).
    val splitWideApplies = splitWideNow.isEnabled &&
        !isWebtoon &&
        !isLandscapeScreen &&
        rotationDegrees % 180 == 0
    // The first half is the left half of the spread, unless the split mode or the reading direction
    // reads right to left (mirrors isLeftSplitHalf)
    val firstHalfOnLeft = splitWideNow.effectiveReadingDirection(directionNow) != ReadingDirection.Rtl

    val pageItems = remember(
        readerPages,
        allowDualPairs,
        forceDualPairs,
        splitWideNow,
        soloPages,
        noCover,
        isLandscapeScreen,
        rotationDegrees,
        directionNow,
    ) {
        ReaderViewItemGenerator.generate(
            pages = readerPages,
            allowDualPairs = allowDualPairs,
            forceDualPairs = forceDualPairs,
            splitWidePages = splitWideApplies,
            soloPages = soloPages,
            noCover = noCover,
        )
    }
    // The previous book, once the sibling lookup has resolved: its end page becomes the seam in front of
    // the first page, the mirror image of the end page appended after the last one (the original appends
    // `.end` after every segment, so the item in front of a segment's first page is the previous segment's
    // end page)
    val previousBook = uiState.adjacent.let { if (it.loaded) it.previous else null }
    val generatedItems = remember(pageItems, previousBook?.id) {
        if (previousBook != null) {
            listOf(ReaderViewItem.PreviousEnd) + pageItems + ReaderViewItem.End
        } else {
            pageItems + ReaderViewItem.End
        }
    }
    // Keep the cell structure stable for the whole gesture. Measurements, orientation/layout changes
    // and sibling lookups all publish through the effect below, which captures the OLD cell before
    // replacing the list. Keying this remember on layout would bypass that capture and expose the new
    // list while Pager still holds the old numeric index.
    var renderedItems by remember(ready, presentedBook.id) { mutableStateOf(generatedItems) }
    val items = renderedItems
    // The resume page has to be the pager's initial page, not a scroll applied after the first frame:
    // the pager state is created while the list is still loading, so opening a book mid-way would
    // paint cell 0 for a frame and only then jump to the restored cell (the first-page flash). Both
    // scroll states are therefore rebuilt when the list becomes ready, so their first layout is
    // already the cell that holds the resume page.
    //
    // The states are rebuilt only when the list becomes ready or the book changes. A previous-book
    // seam arriving later is an item insertion, not a new reading session: stable cell keys preserve
    // the visible item without destroying an active gesture or animation.
    val scope = rememberCoroutineScope()
    // `isWebtoon` is a key too: switching between webtoon and paged/vertical rebuilds the active
    // scroll state at the current logical page (below), instead of keeping the inactive state at the
    // page the book was opened on. Rebuilding against the published list keeps the visible cell
    // stable for the frame before the new cell structure is published and anchored.
    val pagerState = key(ready, presentedBook.id, isWebtoon) {
        val anchor = if (pageInitialized) page else (uiState.initialPage ?: 1)
        val start = if (ready) {
            items.indexOfFirst { it.pages.contains(anchor) }.coerceAtLeast(0)
        } else {
            0
        }
        rememberPagerState(initialPage = start) { items.size.coerceAtLeast(1) }
    }
    val webtoonState = key(ready, presentedBook.id, isWebtoon) {
        val anchor = if (pageInitialized) page else (uiState.initialPage ?: 1)
        val start = if (ready) {
            items.indexOfFirst { it.pages.contains(anchor) }.coerceAtLeast(0)
        } else {
            0
        }
        rememberLazyListState(initialFirstVisibleItemIndex = start)
    }
    // Cover transition: a three-slot deck (the original NativeCoverDeckState) instead of the pager.
    // It follows the same book/ready rules as the scroll states above, and every effect below talks to
    // the shared ReaderTurnState surface so the style can change without touching them.
    val coverDeck = isPaged &&
        (settings.pageTransition == PageTransitionStyle.Cover ||
            settings.pageTransition == PageTransitionStyle.Refresh)
    val deckState = key(ready, presentedBook.id, isWebtoon) {
        val anchor = if (pageInitialized) page else (uiState.initialPage ?: 1)
        val start = if (ready) {
            items.indexOfFirst { it.pages.contains(anchor) }.coerceAtLeast(0)
        } else {
            0
        }
        remember { CoverDeckState(start, scope) }
    }
    DisposableEffect(deckState) { onDispose { deckState.release() } }
    val pagerTurnState = remember(pagerState) { PagerTurnState(pagerState) }
    val turnState: ReaderTurnState = if (coverDeck) deckState else pagerTurnState
    // Switching Scroll/Cover or Webtoon/paged activates a state that still holds its own old index.
    // Resolve the source page from the outgoing active surface's actual visible cell: Webtoon's
    // position lives in webtoonState, not in the inactive pager whose settled index stays frozen.
    val outgoingTurnState = remember(presentedBook.id) { mutableStateOf<OutgoingReaderState?>(null) }
    val turnStateAnchorCell = remember(turnState, isWebtoon) {
        outgoingTurnState.value?.let { outgoing ->
            val index = if (outgoing.webtoon != null) {
                outgoing.webtoon.firstVisibleItemIndex
            } else {
                outgoing.turn?.settledIndex ?: -1
            }
            outgoing.items.getOrNull(index)
        }
    }
    // Key every hand-off slot on (turnState, isWebtoon): switching between Scroll and Webtoon
    // must reset the same state as switching Cover/Scroll, even if the scroll states are ever
    // reused across surfaces.
    val turnStateAnchorPosition = remember(turnState, isWebtoon) {
        turnStateAnchorCell?.readerPosition(page) ?: ReaderPosition(page)
    }
    val turnStateAnchorGeneration = remember(turnState, isWebtoon) { navigationGeneration }
    var turnStateOverlayCell by remember(turnState, isWebtoon) { mutableStateOf(turnStateAnchorCell) }
    var turnStateAnchorReady by remember(turnState, isWebtoon) { mutableStateOf(false) }
    // Whether the first layout pass for this book has anchored the restored page. Style changes
    // after that pass perform the hand-off alignment; the first pass only arms it.
    var layoutAnchorInitialized by remember(presentedBook.id) { mutableStateOf(false) }
    // Only an unfinished style hand-off listens to new input generations. Once aligned, ordinary
    // page turns must not restart the layout effect and issue redundant scroll requests.
    val layoutAnchorGenerationKey = if (turnStateAnchorReady) turnStateAnchorGeneration else navigationGeneration
    // Geometry and style changes share a visibility gate. The new list/destination stays invisible
    // until its index has been aligned, with the outgoing cell kept painted above it.
    var geometryAnchorPending by remember(presentedBook.id) { mutableStateOf(false) }
    // Updated only after a real position commit, never when a new list is merely published. Geometry
    // compares against this generation to decide whether the visible cell belongs to a newer user turn.
    var positionedGeneration by remember(presentedBook.id) { mutableLongStateOf(0L) }
    var geometryAnchorCell by remember(presentedBook.id) { mutableStateOf<ReaderViewItem?>(null) }
    var geometrySourceGeneration by remember(presentedBook.id) { mutableLongStateOf(0L) }
    // Match renderedItems' lifecycle exactly. Loading's placeholder is just [End] while bookDtoId is
    // already set; retaining it into Ready makes geometry treat that fake cell as the old position and
    // deliberately scroll a previously unread book to its real End cell.
    var anchorCells by remember(ready, presentedBook.id) { mutableStateOf(items) }
    SideEffect {
        outgoingTurnState.value = OutgoingReaderState(
            items = items,
            webtoon = if (isWebtoon) webtoonState else null,
            turn = if (isWebtoon) null else turnState,
        )
    }

    // turnState is a key too: a style switch replaces the active surface while a geometry
    // publication is waiting for it to settle; the old surface is disposed with its transition
    // state (and may never report complete), so the wait must move to the new surface.
    LaunchedEffect(generatedItems, isWebtoon, turnState) {
        while (true) {
            val waitingGeneration = navigationGeneration
            if (isWebtoon) {
                snapshotFlow { webtoonState.isScrollInProgress }.first { scrolling -> !scrolling }
            } else {
                snapshotFlow { turnState.isNavigationComplete }.first { complete -> complete }
            }
            // Input may arrive between the scroll completing and this coroutine resuming. Never
            // publish a structure using an index captured for the superseded navigation generation.
            if (waitingGeneration != navigationGeneration) continue

            // A late previous-book lookup only prepends PreviousEnd. Stable cell keys make Pager
            // and Webtoon retain the visible item across that insertion; CoverDeck shifts its own
            // numeric indices in the same snapshot. No alpha gate or replacement ViewerPage is
            // needed, so the already-decoded current page cannot fall back to a loading painter.
            // An unfinished geometry/style hand-off still owns the pipeline and must not be bypassed.
            val previousEndInsertion = !geometryAnchorPending &&
                (!layoutAnchorInitialized || turnStateAnchorReady) &&
                isReaderPreviousEndInsertion(items, generatedItems)
            val needsGeometryAnchor = !previousEndInsertion &&
                generatedItems.cellKeys() != items.cellKeys()
            if (needsGeometryAnchor) {
                // An earlier structure publication may still be waiting for its destination to
                // settle. Its Pager index still belongs to the pre-anchor list, while `items` is
                // already the earlier new list: recapturing from it would overwrite the real old
                // cell with an unrelated one. Keep the already-captured cell until it is consumed.
                if (!geometryAnchorPending) {
                    // During a style hand-off the outgoing surface's captured cell is authoritative:
                    // the rebuilt surface's initial index can come from a lagging `page` counter,
                    // and using it here would overwrite the hand-off target when the new structure
                    // is anchored. Ordinary geometry updates keep reading the active settled index.
                    val styleAnchor = if (layoutAnchorInitialized && !turnStateAnchorReady) {
                        turnStateAnchorCell
                    } else {
                        null
                    }
                    geometryAnchorCell = styleAnchor ?: run {
                        val current = if (isWebtoon) webtoonState.firstVisibleItemIndex else turnState.settledIndex
                        items.getOrNull(current)
                    }
                    geometrySourceGeneration = navigationGeneration
                }
                geometryAnchorPending = true
            }
            if (previousEndInsertion && coverDeck) deckState.shiftForPrefixInsertion()
            renderedItems = generatedItems
            if (!needsGeometryAnchor) {
                geometryAnchorPending = false
                // A ratio-only update or pure prefix insertion has no structural hand-off. Do not
                // let an older source cell leak into a later structure merely because its
                // generation happens to match.
                geometryAnchorCell = null
            }
            return@LaunchedEffect
        }
    }

    // While a finger is on the page (or a programmed turn is animating), park the native tile loop
    // between tiles. Menus and panels gate only background work: a visible page may still finish,
    // but prefetch no longer competes with slider/chrome interaction. Closing a panel re-emits the
    // current preload window below, so skipped work is retried without requiring another page turn.
    LaunchedEffect(isWebtoon, turnState, webtoonState, imageEnhancer) {
        snapshotFlow {
            val navigating = if (isWebtoon) webtoonState.isScrollInProgress else turnState.isScrolling
            navigating to readerPanelsOpen
        }.distinctUntilChanged().collect { (navigating, panelsOpen) ->
            imageEnhancer.setBackgroundPaused(panelsOpen)
            imageEnhancer.setPaused(navigating)
        }
    }
    DisposableEffect(imageEnhancer) {
        onDispose {
            imageEnhancer.setPaused(false)
            imageEnhancer.setBackgroundPaused(false)
        }
    }

    // First entry (including restored progress): both scroll states are already constructed at the
    // resume cell. Do not issue a second scroll here: if dimensions regenerate the cells before this
    // effect runs, it moves to an index in the new list while the geometry anchor still holds the old
    // list, and the next geometry pass then resolves that mismatched index to an unrelated page.
    LaunchedEffect(pageInitialized, presentedBook.id) {
        if (!pageInitialized || positionedBookId == presentedBook.id) return@LaunchedEffect
        positionedBookId = presentedBook.id
        progressArmed = true
    }

    // Turn state → page number (paged/vertical modes). Observe only actual settled-index changes:
    // restarting this collector for every cell-list update creates a synthetic page event that can
    // feed back into navigation during initialization. The latest list is read without being a key.
    // Webtoon has its own collector below: the pager state is frozen while webtoon is active, so
    // letting this one run would publish its stale index as the current page.
    val observerItems = rememberUpdatedState(items)
    val observerGeneratedItems = rememberUpdatedState(generatedItems)
    LaunchedEffect(turnState, isWebtoon) {
        if (isWebtoon) return@LaunchedEffect
        var firstCommittedEvent = true
        snapshotFlow {
            Triple(
                turnState.settledIndex,
                turnStateAnchorReady && !geometryAnchorPending,
                observerItems.value === observerGeneratedItems.value,
            )
        }.collect { (index, anchored, stable) ->
            // Stability is part of the flow, not just a one-shot filter: when a list update settles,
            // the current index is emitted again instead of losing that page change permanently.
            if (!anchored || !stable) return@collect
            // The first stable value only confirms the restored/aligned position; it is not a user
            // turn and must never rewrite the resume page or manufacture progress.
            if (firstCommittedEvent) {
                firstCommittedEvent = false
                return@collect
            }
            // `pageKeeping` refuses to move off a page the cell already shows: resuming into a dual
            // pair whose spread size is not measured yet would otherwise hop to its neighbour.
            observerItems.value.getOrNull(index)?.pageKeeping(page)?.let { next ->
                if (next != page) page = next
            }
        }
    }
    // Webtoon has the same list-identity rule as Pager. Dimensions normally keep one page per cell,
    // but the asynchronous previous-book seam still shifts every index and must not rewrite page/progress.
    LaunchedEffect(webtoonState, isWebtoon) {
        if (!isWebtoon) return@LaunchedEffect
        var firstCommittedEvent = true
        snapshotFlow {
            Triple(
                webtoonState.firstVisibleItemIndex,
                turnStateAnchorReady && !geometryAnchorPending,
                observerItems.value === observerGeneratedItems.value,
            )
        }.collect { (index, anchored, stable) ->
            if (!anchored || !stable) return@collect
            if (firstCommittedEvent) {
                firstCommittedEvent = false
                return@collect
            }
            observerItems.value.getOrNull(index)?.pageKeeping(page)?.let { next ->
                if (next != page) page = next
            }
        }
    }
    // Geometry and seam changes share one structure pipeline. A new input generation cancels this
    // effect even inside scrollTo; the next pass rebases from the latest visible cell, so an old
    // anchor can never roll back a newer turn.
    LaunchedEffect(items, isWebtoon, navigationGeneration, turnStateAnchorReady) {
        if (items !== generatedItems || !turnStateAnchorReady) return@LaunchedEffect
        val before = anchorCells
        val regenerated = before.cellKeys() != items.cellKeys()
        if (!pageInitialized || !regenerated) {
            anchorCells = items
            geometryAnchorPending = false
            geometryAnchorCell = null
            return@LaunchedEffect
        }
        // The publication effect already kept the visible cell by stable key (or shifted the
        // CoverDeck indices). A second index-based scroll here would interpret the NEW index in
        // the OLD list and could turn a harmless seam insertion into a real page jump.
        if (!geometryAnchorPending && isReaderPreviousEndInsertion(before, items)) {
            anchorCells = items
            geometryAnchorCell = null
            return@LaunchedEffect
        }

        if (isWebtoon) {
            snapshotFlow { webtoonState.isScrollInProgress }.first { scrolling -> !scrolling }
        } else {
            snapshotFlow { turnState.isNavigationComplete }.first { complete -> complete }
        }
        // currentPage can cross to the incoming page before a backward turn has fully settled.
        // Rebase only from the confirmed destination, never from that intermediate currentPage.
        val current = if (isWebtoon) webtoonState.firstVisibleItemIndex else turnState.settledIndex
        val rebased = navigationGeneration != positionedGeneration
        val currentCell = items.getOrNull(current)
        // If input predates publication, the settled index belongs to the OLD list and the captured
        // cell is authoritative. If input came after publication, it navigated the NEW list instead;
        // explicit taps replace the source below, while a drag resolves its settled cell directly.
        val previous = when {
            navigationGeneration == geometrySourceGeneration && geometryAnchorCell != null -> geometryAnchorCell
            rebased || navigationGeneration != geometrySourceGeneration -> currentCell ?: before.getOrNull(current)
            else -> before.getOrNull(current)
        }
        val position = when {
            previous is ReaderViewItem.End || previous is ReaderViewItem.PreviousEnd -> null
            rebased -> previous?.readerPosition(page)
            previous?.pages?.contains(page) == true -> previous.readerPosition(page)
            else -> null
        } ?: ReaderPosition(page)
        val target = when (previous) {
            is ReaderViewItem.End, is ReaderViewItem.PreviousEnd ->
                ReaderViewItemAnchor.indexOf(items, previous)
            else -> items.indexOfPosition(position)
        }
        geometryAnchorCell = previous ?: currentCell ?: geometryAnchorCell
        if (target < 0) {
            anchorCells = items
            geometryAnchorPending = false
            geometryAnchorCell = null
            return@LaunchedEffect
        }
        if (isWebtoon) {
            if (target != webtoonState.firstVisibleItemIndex) webtoonState.scrollToItem(target)
        } else if (target != turnState.currentIndex) {
            turnState.scrollTo(target)
        }
        anchorCells = items
        page = position.page
        positionedGeneration = navigationGeneration
        geometryAnchorPending = false
        geometryAnchorCell = null
    }

    // There is deliberately no page-number → Pager effect here. `page` is also written by the
    // settled-index observer above; treating every write as a navigation request forms a feedback
    // loop that cancels first gestures during initialization. Explicit jumps call jumpToPage().

    // Only a Scroll/Cover hand-off is aligned here. Geometry settings and orientation publish through
    // generatedItems above; including them in this effect would create a second positioning authority
    // that reads the NEW list at the old index and can overwrite `page` with an adjacent page.
    // The first pass for a book is not a style change: the states were just constructed at the resume
    // index, and scrolling again here cancels the reader's very first tap.
    LaunchedEffect(
        pageInitialized,
        coverDeck,
        isWebtoon,
        layoutAnchorGenerationKey,
    ) {
        if (!pageInitialized) return@LaunchedEffect
        if (!layoutAnchorInitialized) {
            layoutAnchorInitialized = true
            turnStateAnchorReady = true
            positionedGeneration = navigationGeneration
            return@LaunchedEffect
        }
        if (isWebtoon) {
            // Align the rebuilt list to the outgoing surface's visible cell instead of trusting
            // the page counter: while a paged turn is settling `page` can lag behind its settled
            // cell, and seeding webtoon from that stale page would land one cell earlier. Once the
            // hand-off has completed (or the user already acted while it ran) the webtoon's own
            // visible cell is the live position: re-anchoring to the outgoing cell would undo the
            // user's scroll when the generation key switches from navigationGeneration to the
            // captured anchor generation.
            val rebased = navigationGeneration != turnStateAnchorGeneration
            val aligned = turnStateAnchorReady || rebased
            val currentIndex = webtoonState.firstVisibleItemIndex
            val currentCell = items.getOrNull(currentIndex)
            val sourceCell = if (aligned) currentCell else turnStateAnchorCell
            val position = sourceCell?.readerPosition(page)
                ?: if (aligned) ReaderPosition(page) else turnStateAnchorPosition
            val target = when (sourceCell) {
                is ReaderViewItem.End, is ReaderViewItem.PreviousEnd ->
                    ReaderViewItemAnchor.indexOf(items, sourceCell)
                else -> items.indexOfPosition(position)
            }
            if (target >= 0 && target != currentIndex) {
                webtoonState.scrollToItem(target)
            }
            if (target >= 0) page = position.page
            turnStateAnchorReady = true
            positionedGeneration = navigationGeneration
            return@LaunchedEffect
        }
        snapshotFlow { turnState.isNavigationComplete }.first { complete -> complete }
        val rebased = navigationGeneration != turnStateAnchorGeneration
        val currentCell = items.getOrNull(turnState.currentIndex)
        val sourceCell = if (turnStateAnchorReady || rebased) currentCell else turnStateAnchorCell
        val position = sourceCell?.readerPosition(page)
            ?: if (turnStateAnchorReady || rebased) ReaderPosition(page) else turnStateAnchorPosition
        turnStateOverlayCell = sourceCell ?: currentCell
        val target = when (sourceCell) {
            is ReaderViewItem.End, is ReaderViewItem.PreviousEnd ->
                ReaderViewItemAnchor.indexOf(items, sourceCell)
            else -> items.indexOfPosition(position)
        }
        if (target >= 0 && target != turnState.currentIndex) turnState.scrollTo(target)
        page = position.page
        positionedGeneration = navigationGeneration
        turnStateAnchorReady = true
    }

    // Preload window (mirrors ReaderPageLoadScheduler: 0.3s debounce + preloadProfile window + Wi-Fi-only gate).
    // With upscaling enabled the prefetch also warms the EnhancementCache through the enhancer queue;
    // otherwise it warms the disk cache only: a prefetched
    // full-size decode would be rejected by the sized display request (Precision.EXACT), so decoding
    // here just burns heap on bitmaps that can never be shown.
    LaunchedEffect(turnState, isWebtoon, items, uiState.bookDtoId, imageLoader, settings.preloadProfile, wifiOnlyPreload, settings.upscale, readerPanelsOpen) {
        if (isWebtoon) return@LaunchedEffect
        snapshotFlow {
            Triple(
                turnState.settledIndex,
                turnStateAnchorReady && !geometryAnchorPending,
                observerItems.value === observerGeneratedItems.value,
            )
        }
            .debounce(300)
            .collect { (index, anchored, stable) ->
                if (uiState.bookDtoId == null || !anchored || !stable) return@collect
                // Look-ahead geometry probe (the webui's `new Image()` window, but a local file header):
                // deriving a local page also measures its ratio, so a spread is known before the
                // cell that shows it is composed. Deliberately outside the Wi-Fi gate — no network.
                // The ViewModel de-duplicates extractions and bounds their concurrency.
                for (i in (index - ProbeWindowBefore)..(index + ProbeWindowAfter)) {
                    items.getOrNull(i)?.pages?.forEach(viewModel::probePage)
                }
                val upscale = settings.upscale.takeIf { it.mode != UpscaleMode.Off }
                val ahead = EnhancementSchedulingPolicy.preloadAhead(
                    configured = upscale?.preloadAhead ?: 0,
                    isSlow = imageEnhancer.isSlow,
                )
                val profile = settings.preloadProfile
                // The current item is already requested at PRIORITY_VISIBLE. Preprocessing is
                // forward-only and budgeted in pages, but a spread is taken as a whole: with 3 and a
                // dual-page layout the window is 2 spreads (4 pages) — never one spread plus half of
                // the next — because the queued work cannot cover "half a spread" in any useful way.
                val enhancedPages = HashSet<Int>()
                val windowRequests = LinkedHashMap<String, EnhancementWindowRequest>()
                val pagesByNumber = uiState.pages.associateBy { it.number }
                if (upscale != null) {
                    fun offerWindowItem(itemIndex: Int, priority: Int) {
                        items.getOrNull(itemIndex)?.pages?.forEach { number ->
                            viewModel.pageImageUrl(number)?.let { url ->
                                val key = EnhancementCache.cacheKey(url, upscale.denoise, upscale.precision)
                                val previous = windowRequests[key]?.priority
                                val page = pagesByNumber[number] ?: return@let
                                windowRequests[key] = EnhancementWindowRequest(
                                    url = url,
                                    priority = EnhancementSchedulingPolicy.mergePriority(previous, priority),
                                    srcWidth = page.width,
                                    srcHeight = page.height,
                                )
                            }
                        }
                    }
                    // The front page and its immediate neighbours may still be composed for the
                    // turn animation. Older off-window requests are cancelled below; their painters
                    // do not need to restart themselves because this window is actively reissued.
                    offerWindowItem(index, ImageEnhancer.PRIORITY_VISIBLE)
                    offerWindowItem(index - 1, ImageEnhancer.PRIORITY_ADJACENT)
                    offerWindowItem(index + 1, ImageEnhancer.PRIORITY_ADJACENT)
                    var remaining = ahead
                    var cursor = index + 1
                    while (remaining > 0 && cursor < items.size) {
                        val pages = items.getOrNull(cursor)?.pages.orEmpty()
                        for (number in pages) {
                            viewModel.pageImageUrl(number)?.let { url ->
                                val key = EnhancementCache.cacheKey(url, upscale.denoise, upscale.precision)
                                val page = pagesByNumber[number] ?: return@let
                                windowRequests[key] = EnhancementWindowRequest(
                                    url = url,
                                    priority = EnhancementSchedulingPolicy.mergePriority(
                                        windowRequests[key]?.priority,
                                        ImageEnhancer.PRIORITY_PRELOAD,
                                    ),
                                    srcWidth = page.width,
                                    srcHeight = page.height,
                                )
                                enhancedPages += number
                            }
                        }
                        // Charged by the item's page count, so a dual-page item spends two and the
                        // rounding-up happens naturally at the loop boundary.
                        remaining -= pages.size
                        cursor++
                    }
                }
                imageEnhancer.retainWindow(windowRequests.keys)
                val networkPreloadAllowed = !wifiOnlyPreload || isWifiConnected(context)
                if (upscale != null) {
                    windowRequests.values.forEach { request ->
                        val url = request.url
                        val priority = request.priority
                        if (priority > ImageEnhancer.PRIORITY_PRELOAD ||
                            (!readerPanelsOpen && networkPreloadAllowed)
                        ) {
                            val key = EnhancementCache.cacheKey(url, upscale.denoise, upscale.precision)
                            if (!imageEnhancer.boostIfScheduled(key, priority)) {
                                imageLoader.enhancedPreload(
                                    context = context,
                                    url = url,
                                    upscale = upscale,
                                    priority = priority,
                                    srcWidth = request.srcWidth,
                                    srcHeight = request.srcHeight,
                                )
                            }
                        }
                    }
                }
                if (!networkPreloadAllowed) return@collect
                // The original disk-prefetch window is intentionally unchanged. The enhancement
                // window above additionally reissues the front/neighbour pages so cancelled work
                // can recover when it becomes visible again.
                for (i in (index - profile.before)..(index + profile.after)) {
                    if (i == index) continue
                    items.getOrNull(i)?.pages?.forEach { number ->
                        // Do not decode the same future page twice; everything outside the
                        // configured forward enhancement window only warms the source disk cache.
                        if (number in enhancedPages) return@forEach
                        viewModel.pageImageUrl(number)?.let { url ->
                            imageLoader.enqueueDiskPreload(context, url)
                        }
                    }
                }
            }
    }
    // Warm the first page of the neighbours: the end page and the continuation gesture open one of them
    // straight away, so the image cache must not be cold at that point (the original preloads the next
    // segment for the same reason)
    LaunchedEffect(uiState.adjacent, imageLoader, wifiOnlyPreload) {
        if (wifiOnlyPreload && !isWifiConnected(context)) return@LaunchedEffect
        listOfNotNull(uiState.adjacent.next, uiState.adjacent.previous).forEach { book ->
            viewModel.firstPageUrl(book.id)?.let { url ->
                imageLoader.enqueueDiskPreload(context, url)
            }
        }
    }
    // Progress reporting (paged/vertical). Cell-list changes are not page turns: keep one collector
    // per turn state and read the latest list only after the rendered/generated structures agree.
    // Webtoon reports from its own active scroll state (below), never from the frozen pager index.
    LaunchedEffect(turnState, uiState.bookDtoId, progressArmed, turnStateAnchorReady, isWebtoon) {
        if (isWebtoon || !progressArmed || !turnStateAnchorReady) return@LaunchedEffect
        var firstCommittedEvent = true
        snapshotFlow {
            Triple(
                turnState.settledIndex,
                turnStateAnchorReady && !geometryAnchorPending,
                observerItems.value === observerGeneratedItems.value,
            )
        }.collect { (index, anchored, stable) ->
            if (uiState.bookDtoId == null) return@collect
            if (!anchored || !stable) return@collect
            if (firstCommittedEvent) {
                firstCommittedEvent = false
                return@collect
            }
            val item = observerItems.value.getOrNull(index)
            // A final spread cut in half must not be marked read on its first half (webui #307):
            // the second half is the one that finishes the book.
            if (item is ReaderViewItem.Half && !item.secondHalf &&
                item.page.number == uiState.pages.size
            ) return@collect
            // The end-of-book cell holds no pages (it must not be reported as a page). Same rule as
            // the capsule: a cell that already holds the current page keeps it, so resuming into a
            // temporarily paired spread does not report its neighbour.
            item?.pageKeeping(page)?.let(viewModel::reportProgress)
        }
    }
    // Webtoon progress: reported from the active scroll state, debounced so a scroll settles on one
    // page. The first stable value only confirms the restored/aligned position (mirrors the paged
    // collector): opening a book without turning must not record progress, even with the recording
    // gate disabled. Keyed without `items` so a list update does not reset the first-event guard.
    LaunchedEffect(webtoonState, uiState.bookDtoId, progressArmed, turnStateAnchorReady, isWebtoon) {
        if (!isWebtoon || !progressArmed || !turnStateAnchorReady) return@LaunchedEffect
        var firstCommittedEvent = true
        snapshotFlow {
            Triple(
                webtoonState.firstVisibleItemIndex,
                turnStateAnchorReady && !geometryAnchorPending,
                observerItems.value === observerGeneratedItems.value,
            )
        }
            // Consume the first stable value before the debounce: the restored position must not be
            // reported, but a fast user scroll inside the debounce window is a real turn and must
            // not be delayed into being dropped as that initial value.
            .filter { (_, anchored, stable) -> anchored && stable }
            .transform { value ->
                if (firstCommittedEvent) {
                    firstCommittedEvent = false
                    return@transform
                }
                emit(value)
            }
            .debounce(300)
            .collect { (index, _, _) ->
                if (uiState.bookDtoId == null) return@collect
                val item = observerItems.value.getOrNull(index)
                // A final spread cut in half must not be marked read on its first half (webui #307):
                // the second half is the one that finishes the book.
                if (item is ReaderViewItem.Half && !item.secondHalf &&
                    item.page.number == uiState.pages.size
                ) return@collect
                // A cell that already holds the current page keeps it, so resuming into a
                // temporarily paired spread does not report its neighbour.
                item?.pageKeeping(page)?.let(viewModel::reportProgress)
            }
    }
    // Webtoon preloading: the look-ahead window of the active scroll state.
    LaunchedEffect(webtoonState, uiState.bookDtoId, isWebtoon, items, imageLoader, settings.preloadProfile, wifiOnlyPreload, progressArmed, settings.upscale, readerPanelsOpen) {
        if (!isWebtoon || !progressArmed) return@LaunchedEffect
        snapshotFlow {
            Triple(
                webtoonState.firstVisibleItemIndex,
                turnStateAnchorReady && !geometryAnchorPending,
                observerItems.value === observerGeneratedItems.value,
            )
        }
            .debounce(300)
            .collect { (index, anchored, stable) ->
                if (uiState.bookDtoId == null || !anchored || !stable) return@collect
                // Same look-ahead geometry probe as the paged reader, on the webtoon window.
                for (i in (index - ProbeWindowBefore)..(index + ProbeWindowAfter)) {
                    items.getOrNull(i)?.pages?.forEach(viewModel::probePage)
                }
                val upscale = settings.upscale.takeIf { it.mode != UpscaleMode.Off }
                val ahead = EnhancementSchedulingPolicy.preloadAhead(
                    configured = upscale?.preloadAhead ?: 0,
                    isSlow = imageEnhancer.isSlow,
                )
                val profile = settings.preloadProfile
                // Same forward-only, page-budgeted split as the paged reader (webtoon items are
                // single pages, so no rounding is involved here).
                val enhancedPages = HashSet<Int>()
                val windowRequests = LinkedHashMap<String, EnhancementWindowRequest>()
                val pagesByNumber = uiState.pages.associateBy { it.number }
                if (upscale != null) {
                    fun offerWindowItem(itemIndex: Int, priority: Int) {
                        items.getOrNull(itemIndex)?.pages?.forEach { number ->
                            viewModel.pageImageUrl(number)?.let { url ->
                                val key = EnhancementCache.cacheKey(url, upscale.denoise, upscale.precision)
                                val previous = windowRequests[key]?.priority
                                val page = pagesByNumber[number] ?: return@let
                                windowRequests[key] = EnhancementWindowRequest(
                                    url = url,
                                    priority = EnhancementSchedulingPolicy.mergePriority(previous, priority),
                                    srcWidth = page.width,
                                    srcHeight = page.height,
                                )
                            }
                        }
                    }
                    // Webtoon can show several pages at once. Keep every visible cell plus one
                    // neighbour at each end, rather than treating only the first visible page as
                    // the display window.
                    val visibleIndices = webtoonState.layoutInfo.visibleItemsInfo.map { it.index }
                    visibleIndices.ifEmpty { listOf(index) }.forEach { visibleIndex ->
                        offerWindowItem(visibleIndex, ImageEnhancer.PRIORITY_VISIBLE)
                    }
                    offerWindowItem(
                        (visibleIndices.minOrNull() ?: index) - 1,
                        ImageEnhancer.PRIORITY_ADJACENT,
                    )
                    offerWindowItem(
                        (visibleIndices.maxOrNull() ?: index) + 1,
                        ImageEnhancer.PRIORITY_ADJACENT,
                    )
                    var remaining = ahead
                    var cursor = index + 1
                    while (remaining > 0 && cursor < items.size) {
                        val pages = items.getOrNull(cursor)?.pages.orEmpty()
                        for (number in pages) {
                            viewModel.pageImageUrl(number)?.let { url ->
                                val key = EnhancementCache.cacheKey(url, upscale.denoise, upscale.precision)
                                val page = pagesByNumber[number] ?: return@let
                                windowRequests[key] = EnhancementWindowRequest(
                                    url = url,
                                    priority = EnhancementSchedulingPolicy.mergePriority(
                                        windowRequests[key]?.priority,
                                        ImageEnhancer.PRIORITY_PRELOAD,
                                    ),
                                    srcWidth = page.width,
                                    srcHeight = page.height,
                                )
                                enhancedPages += number
                            }
                        }
                        remaining -= pages.size
                        cursor++
                    }
                }
                imageEnhancer.retainWindow(windowRequests.keys)
                val networkPreloadAllowed = !wifiOnlyPreload || isWifiConnected(context)
                if (upscale != null) {
                    windowRequests.values.forEach { request ->
                        val url = request.url
                        val priority = request.priority
                        if (priority > ImageEnhancer.PRIORITY_PRELOAD ||
                            (!readerPanelsOpen && networkPreloadAllowed)
                        ) {
                            val key = EnhancementCache.cacheKey(url, upscale.denoise, upscale.precision)
                            if (!imageEnhancer.boostIfScheduled(key, priority)) {
                                imageLoader.enhancedPreload(
                                    context = context,
                                    url = url,
                                    upscale = upscale,
                                    priority = priority,
                                    srcWidth = request.srcWidth,
                                    srcHeight = request.srcHeight,
                                )
                            }
                        }
                    }
                }
                if (!networkPreloadAllowed) return@collect
                // Same as the paged reader: keep the original disk window, forward-only for waifu2x.
                for (i in (index - profile.before)..(index + profile.after)) {
                    if (i == index) continue
                    items.getOrNull(i)?.pages?.forEach { number ->
                        if (number in enhancedPages) return@forEach
                        viewModel.pageImageUrl(number)?.let { url ->
                            imageLoader.enqueueDiskPreload(context, url)
                        }
                    }
                }
            }
    }

    // The first Ready frame already has a Pager/Cover constructed at the restored page. There is no
    // outgoing content to preserve, so an anchor overlay would only paint Loading's placeholder End.
    // Hide content only for a real style hand-off after initialization, or for an actual geometry commit.
    val contentHidden = geometryAnchorPending || (layoutAnchorInitialized && !turnStateAnchorReady)
    val anchorOverlayItem = if (contentHidden) {
        (if (geometryAnchorPending) geometryAnchorCell else turnStateOverlayCell)
            ?: items.firstOrNull { it.pages.contains(page) }
            ?: items.getOrNull(turnState.currentIndex)
    } else {
        null
    }

    // Stable holders for the long-lived pointer-input coroutine. Recomposition refreshes these values
    // without cancelling a finger already on the screen; keying pointerInput on items/adjacent did so.
    val latestItems = rememberUpdatedState(items)
    val latestAdjacent = rememberUpdatedState(uiState.adjacent)
    val latestTurnState = rememberUpdatedState(turnState)
    val latestReaderPages = rememberUpdatedState(readerPages)
    val latestPreviousBook = rememberUpdatedState(previousBook)
    val latestAnchorOverlayItem = rememberUpdatedState(anchorOverlayItem)
    val latestContentHidden = rememberUpdatedState(contentHidden)
    val latestIsWebtoon = rememberUpdatedState(isWebtoon)

    // Every action must inspect the same cell the user can actually see. During an anchor the raw
    // Pager index may already belong to a different list; using it for seams or page actions can
    // open a neighbour or edit a page that is not on screen.
    fun visibleItem(): ReaderViewItem? {
        latestAnchorOverlayItem.value?.let { return it }
        val currentItems = latestItems.value
        val index = if (latestIsWebtoon.value) {
            webtoonState.firstVisibleItemIndex
        } else {
            latestTurnState.value.currentIndex
        }
        return currentItems.getOrNull(index)
    }

    // Opens the next book from the end page. Progress is flushed first and the current reader options
    // are kept (mirrors the original openAdjacentBook); a book another reader handles (EPUB) is
    // handed back to the route so that reader takes over.
    fun openNext(next: Book) {
        viewModel.flushProgress(page)
        resetZoom()
        if (next.readerFormat == "EPUB") {
            onOpenBook(next, false)
            return
        }
        viewModel.openBook(next)
        presentedBook = next
    }
    // Opens the previous book from its end page (the mirror image of [openNext]). It resumes on that
    // book's own progress rather than its last page: landing on the last page and then leaving would
    // record the book as finished, and the seam card is a way back, not a way to finish it twice.
    fun openPrevious(previous: Book) {
        viewModel.flushProgress(page)
        resetZoom()
        if (previous.readerFormat == "EPUB") {
            // Another reader takes over and resumes its own progress (startAtEnd stays false)
            onOpenBook(previous, false)
            return
        }
        viewModel.openBook(previous)
        presentedBook = previous
    }
    // Book Navigation pick (mirrors iOS DivinaBookNavigationSheetView onSelect -> openAdjacentBook):
    // flushes current progress, keeps reader options, resumes the picked book's own progress and
    // hands EPUB volumes to the EPUB reader via the route.
    fun openSelectedBook(selected: Book) {
        viewModel.flushProgress(page)
        resetZoom()
        if (selected.readerFormat == "EPUB") {
            onOpenBook(selected, false)
            return
        }
        viewModel.openBook(selected)
        presentedBook = selected
    }
    // Explicit slider/thumbnail/page-number navigation. This is the ONLY page-number → scroll path;
    // ordinary page updates produced by turning must never be written back into the Pager.
    fun jumpToPage(number: Int) {
        if (pageCount <= 0) return
        navigationGeneration++
        resetZoom()
        val targetPage = number.coerceIn(1, pageCount)
        val currentItems = latestItems.value
        val target = currentItems.indexOfFirst { it.pages.contains(targetPage) }
        if (target < 0) return
        if (geometryAnchorPending) {
            geometryAnchorCell = currentItems.getOrNull(target)
            geometrySourceGeneration = navigationGeneration
        }
        page = targetPage
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (isWebtoon) {
                if (target != webtoonState.firstVisibleItemIndex) webtoonState.scrollToItem(target)
            } else if (target != latestTurnState.value.currentIndex) {
                latestTurnState.value.scrollTo(target)
            }
        }
    }

    // First page of the book on screen: the cell after the previous book's end page
    fun goToFirstPage() {
        val currentItems = latestItems.value
        val target = currentItems.indexOfFirst { it.pages.isNotEmpty() }
            .coerceIn(0, max(0, currentItems.lastIndex))
        navigationGeneration++
        resetZoom()
        if (geometryAnchorPending) {
            geometryAnchorCell = currentItems.getOrNull(target)
            geometrySourceGeneration = navigationGeneration
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (isWebtoon) webtoonState.animateScrollToItem(target)
            else latestTurnState.value.animateTo(target)
        }
    }
    // A hidden destination may still expose its pre-anchor navigation index. During either a geometry
    // or style hand-off, resolve from the outgoing cell the user can actually see instead. If that
    // cell has no logical destination in the current list, ignore this input rather than guessing.
    fun pageTurnTarget(direction: Int): Int? {
        val navigationIndex = if (latestIsWebtoon.value) {
            webtoonState.firstVisibleItemIndex
        } else {
            latestTurnState.value.navigationIndex
        }
        return resolveReaderPageTurnTarget(
            items = latestItems.value,
            navigationIndex = navigationIndex,
            direction = direction,
            anchorPending = latestContentHidden.value,
            visibleItem = latestAnchorOverlayItem.value,
            preferredPage = page,
        )
    }
    // Single-tap/double-tap/long-press/pinch gestures (run in parallel inside one pointerInput so
    // they do not fight the Pager drag)
    fun stepPage(target: Int) {
        navigationGeneration++
        resetZoom()
        val currentItems = latestItems.value
        val currentTurnState = latestTurnState.value
        val clamped = target.coerceIn(0, max(0, currentItems.lastIndex))
        if (geometryAnchorPending) {
            // The command's destination belongs to the list visible at request time. Preserve that
            // identity before a dimension update can reuse the same numeric index for another page.
            geometryAnchorCell = currentItems.getOrNull(clamped)
            geometrySourceGeneration = navigationGeneration
        }
        // Start in this dispatch so the target is visible before a generation-keyed geometry effect
        // can restart; otherwise it may commit the old index between the request and its animation.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (settings.animateTapTurns) currentTurnState.animateTo(clamped)
            else currentTurnState.scrollTo(clamped)
        }
    }
    // Webtoon's volume-key step: its active state is the LazyColumn, not the frozen pager.
    fun stepWebtoon(target: Int) {
        navigationGeneration++
        resetZoom()
        val currentItems = latestItems.value
        val clamped = target.coerceIn(0, max(0, currentItems.lastIndex))
        if (geometryAnchorPending) {
            geometryAnchorCell = currentItems.getOrNull(clamped)
            geometrySourceGeneration = navigationGeneration
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            webtoonState.animateScrollToItem(clamped)
        }
    }
    // True while the end-of-book cell owns the screen (the last cell of either pager)
    fun atEndPage(): Boolean = visibleItem() is ReaderViewItem.End
    // The end page has no page after it: turning past it opens the next book (the original pages
    // straight into the next segment, which a single-book pager cannot do)
    fun openNextIfAtEndPage(): Boolean {
        val adjacent = latestAdjacent.value
        val next = adjacent.next
        if (!adjacent.loaded || next == null || !atEndPage()) return false
        openNext(next)
        return true
    }
    // Tap-zone navigation: one page per tap
    fun tapNext() {
        if (openNextIfAtEndPage()) return
        val target = pageTurnTarget(direction = 1) ?: return
        if (isWebtoon) stepWebtoon(target) else stepPage(target)
    }
    // True while the previous book's end page owns the screen (the first cell of either pager)
    fun atPreviousEndPage(): Boolean = visibleItem() is ReaderViewItem.PreviousEnd
    // Nothing precedes the previous book's end page: turning back opens that book (the original pages
    // straight out of the prepended segment, which a single-book pager cannot do)
    fun openPreviousIfAtPreviousEndPage(): Boolean {
        val previous = latestPreviousBook.value ?: return false
        if (!atPreviousEndPage()) return false
        openPrevious(previous)
        return true
    }
    fun tapPrevious() {
        if (openPreviousIfAtPreviousEndPage()) return
        val target = pageTurnTarget(direction = -1) ?: return
        if (isWebtoon) stepWebtoon(target) else stepPage(target)
    }
    // Continuation gesture: the pager only holds this book's cells, so at the seam a drag has nowhere to
    // go — it turns into overscroll, and the part the pager could not consume reaches this connection as
    // nested-scroll leftover. Once that leftover passes a short threshold the adjacent book opens, which
    // is the extra page turn the original gets for free: its pager holds every segment's cells in one flat
    // list, so its last page is never a seam. Backwards the same gesture reopens the previous book on its
    // own progress.
    val continueThreshold = with(LocalDensity.current) { 72.dp.toPx() }
    val haptics = LocalHapticFeedback.current
    // One pull per book: the book the gesture continues into gets its own allowance
    val continuePull = remember(presentedBook.id, continueThreshold) {
        ReaderContinuationPull(continueThreshold)
    }
    val continueConnection = remember(
        presentedBook.id,
        isPaged,
        directionNow,
        uiState.adjacent,
        progressArmed,
    ) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // A scroll the reader could take means it is not pressed against a seam after all
                if (available == Offset.Zero) {
                    if (consumed != Offset.Zero) continuePull.reset()
                    return Offset.Zero
                }
                if (!progressArmed) return Offset.Zero
                val axial = if (isPaged) available.x else available.y
                if (axial == 0f) return Offset.Zero
                // Forward means the drag asks for the next page in this reading direction
                val forward = if (isPaged && directionNow == ReadingDirection.Rtl) axial > 0f else axial < 0f
                val next = uiState.adjacent.next
                val previous = uiState.adjacent.previous
                if (forward) {
                    if (next == null) return Offset.Zero
                    if (continuePull.add(abs(axial))) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        openNext(next)
                    }
                } else {
                    if (previous == null) return Offset.Zero
                    if (continuePull.add(abs(axial))) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        openPrevious(previous)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // The gesture ended without crossing the seam
                continuePull.reset()
                return Velocity.Zero
            }
        }
    }
    // The cover deck has no scrollable, so its seam cannot arrive as nested-scroll leftover: the
    // deck reports the rubber-banded drag itself, and it feeds the same continuation pull (one
    // allowance per book, threshold, haptic, open the neighbour) as the connection above.
    SideEffect {
        deckState.onBoundaryOverscroll = boundary@{ distancePx, forward ->
            if (!progressArmed) return@boundary
            if (forward) {
                val next = uiState.adjacent.next ?: return@boundary
                if (continuePull.add(distancePx)) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    openNext(next)
                }
            } else {
                val previous = uiState.adjacent.previous ?: return@boundary
                if (continuePull.add(distancePx)) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    openPrevious(previous)
                }
            }
        }
        deckState.onBoundaryRelease = { continuePull.reset() }
        // The original fires a light haptic when a boundary drag lifts off past a short distance
        deckState.onBoundaryHit = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    val gestureModifier = Modifier.pointerInput(
        settings.tapZoneMode,
        settings.tapZoneInversion,
        settings.doubleTapZoomMode,
        settings.doubleTapZoomScale,
        settings.longPressAction,
        settings.animateTapTurns,
        isWebtoon,
        directionNow,
        presentedBook.id,
    ) {
        coroutineScope {
        // Start both detectors inside the current dispatch. A normally scheduled child reaches
        // awaitFirstDown only after the first down has already passed, so the reader's first tap
        // is lost whenever pointerInput itself is started by that event.
        launch(start = CoroutineStart.UNDISPATCHED) {
            detectReaderTapGestures(
                allowConsumedDown = {
                    latestTurnState.value.isScrolling || (isWebtoon && webtoonState.isScrollInProgress)
                },
                onTap = { offset ->
                    // Read the size HERE, not when pointerInput starts: the cutout switch resizes
                    // the content box without restarting the gesture handler, so a captured size
                    // would keep normalising taps against the pre-toggle bounds.
                    val viewSize = size
                    val action = TapZoneHelper.action(
                        normalizedX = offset.x / viewSize.width,
                        normalizedY = offset.y / viewSize.height,
                        mode = settings.tapZoneMode,
                        inversion = settings.tapZoneInversion,
                        isRtl = directionNow == ReadingDirection.Rtl,
                    )
                    when (action) {
                        TapZoneAction.Previous -> scope.launch {
                            if (isWebtoon) {
                                // At the top of the scroll the previous book's end page opens that book
                                if (!openPreviousIfAtPreviousEndPage()) {
                                    navigationGeneration++
                                    resetZoom()
                                    webtoonState.animateScrollBy(-viewSize.height * settings.webtoonTapScrollPercentage / 100f)
                                }
                            } else {
                                tapPrevious()
                            }
                        }
                        TapZoneAction.Next -> scope.launch {
                            if (isWebtoon) {
                                if (!openNextIfAtEndPage()) {
                                    navigationGeneration++
                                    resetZoom()
                                    webtoonState.animateScrollBy(viewSize.height * settings.webtoonTapScrollPercentage / 100f)
                                }
                            } else {
                                tapNext()
                            }
                        }
                        TapZoneAction.ToggleControls -> {
                            chromeVisible = !chromeVisible
                        }
                    }
                },
                onDoubleTap = if (settings.doubleTapZoomMode == DoubleTapZoomMode.Enabled) {
                    {
                        if (zoom > 1.01f) {
                            resetZoom()
                        } else {
                            val next = settings.doubleTapZoomScale.coerceIn(1f, 8f)
                            zoom = next
                            pan = clampReaderPan(pan, next, viewportSize)
                        }
                    }
                } else {
                    null
                },
                onLongPress = { offset ->
                    if (settings.longPressAction == LongPressAction.ContextMenu) {
                        val number = visibleItem()?.pages?.firstOrNull()
                        contextMenuPage = number?.let { n -> latestReaderPages.value.firstOrNull { it.number == n } }
                    }
                },
            )
        }
        launch(start = CoroutineStart.UNDISPATCHED) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var multiTouch = false
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size >= 2) {
                        multiTouch = true
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (zoomChange != 1f || panChange != Offset.Zero) {
                            val nextZoom = (zoom * zoomChange).coerceIn(1f, 4f)
                            val nextPan = if (nextZoom > 1.01f) pan + panChange else Offset.Zero
                            zoom = nextZoom
                            pan = clampReaderPan(nextPan, nextZoom, viewportSize)
                            event.changes.forEach { if (it.pressed) it.consume() }
                        }
                    }
                    if (event.changes.none { it.pressed }) break
                }
                if (!multiTouch && zoom <= 1.01f) {
                    pan = Offset.Zero
                }
            }
        }
        }
    }

    val animatedZoom by animateFloatAsState(if (zoomed) zoom else 1f, label = "readerZoom")
    val zoomModifier = Modifier
        .onSizeChanged { size ->
            viewportSize = size
            pan = clampReaderPan(pan, zoom, size)
        }
        .graphicsLayer {
            scaleX = animatedZoom
            scaleY = animatedZoom
            val maxX = (size.width * (animatedZoom - 1f)).coerceAtLeast(0f) / 2f
            val maxY = (size.height * (animatedZoom - 1f)).coerceAtLeast(0f) / 2f
            translationX = pan.x.coerceIn(-maxX, maxX)
            translationY = pan.y.coerceIn(-maxY, maxY)
        }
    val contentVisibilityModifier = Modifier.alpha(if (contentHidden) 0f else 1f)

    // Solo action for the current page (mirrors the original ReaderPageSoloActions: a portrait page
    // inside a dual pair can be shown solo; an already-solo page can be restored)
    val currentReaderPage = readerPages.firstOrNull { it.number == page }
    val currentItem = anchorOverlayItem
        ?: items.getOrNull(turnState.currentIndex.coerceIn(0, max(0, items.lastIndex)))
    val soloAction: SoloMenuAction? = if (currentReaderPage != null) {
        val isSolo = currentReaderPage.number in soloPages
        val canSolo = allowDualPairs && !currentReaderPage.isLandscape && currentItem is ReaderViewItem.Dual
        if (isSolo || canSolo) {
            SoloMenuAction(
                isSolo = isSolo,
                displayPage = currentReaderPage.number,
                onToggle = { viewModel.toggleSoloPage(currentReaderPage.number) },
            )
        } else {
            null
        }
    } else {
        null
    }

    // End-of-book cell: the finished book as "Previous", then the next book or the caught-up state
    // (mirrors the original end page inserted after the last page of a segment)
    val endPage: @Composable (Modifier) -> Unit = { cellModifier ->
        ReaderEndPage(
            book = presentedBook,
            adjacent = uiState.adjacent,
            // A read list page reports list order, not series membership, so the series unread count
            // would read as a list statistic (mirrors the original unreadText suppression)
            unreadCount = if (uiState.readListId == null) uiState.unreadCount else null,
            relationTitle = uiState.readListName ?: presentedBook.seriesTitle,
            isRtl = directionNow == ReadingDirection.Rtl,
            contentColor = pageContentColor,
            onOpenNext = { next -> openNext(next) },
            onRetry = viewModel::retryAdjacent,
            onClose = onBack,
            modifier = cellModifier,
        )
    }
    // End page of the previous book: the same seam seen from the other side, with the previous book as
    // "Previous" and the book on screen as "Next" (mirrors the original, where the end page of a segment
    // is the item right before the next segment's first page)
    val previousEndPage: @Composable (Modifier) -> Unit = { cellModifier ->
        val previous = previousBook
        if (previous != null) {
            ReaderEndPage(
                book = previous,
                adjacent = ReaderAdjacentBooks(next = presentedBook, loaded = true),
                // The current series' unread count is only meaningful for this card when the
                // finished book belongs to the same series (a read list can cross series).
                unreadCount = if (
                    uiState.readListId == null &&
                    previous.seriesDtoId != null &&
                    previous.seriesDtoId == presentedBook.seriesDtoId
                ) {
                    uiState.unreadCount
                } else {
                    null
                },
                relationTitle = uiState.readListName ?: previous.seriesTitle,
                isRtl = directionNow == ReadingDirection.Rtl,
                contentColor = pageContentColor,
                // "Next" is the book already open: the tap goes back to its first page
                onOpenNext = { goToFirstPage() },
                onRetry = viewModel::retryAdjacent,
                onClose = onBack,
                // The card of the finished book reopens it: it resumes on its own progress instead of
                // its last page, so walking back does not record the book as finished
                onOpenPrevious = { openPrevious(previous) },
                modifier = cellModifier,
            )
        }
    }
    // The end page is the last cell: refresh the unread count once it is in view (a completing progress
    // write only moves the series count after the server has stored it). The settled cell is observed
    // rather than read in composition, which would recompose the screen while scrolling. A settled cell
    // also ends a continuation drag, so its accumulated pull starts over.
    LaunchedEffect(turnState, webtoonState, items, isWebtoon, uiState.bookDtoId) {
        val settled = if (isWebtoon) {
            snapshotFlow {
                webtoonState.firstVisibleItemIndex to
                    (!geometryAnchorPending && items === generatedItems)
            }
        } else {
            snapshotFlow {
                turnState.settledIndex to
                    (turnStateAnchorReady && !geometryAnchorPending && items === generatedItems)
            }
        }
        settled.collect { (index, stable) ->
            continuePull.reset()
            if (stable && items.getOrNull(index) is ReaderViewItem.End) viewModel.refreshUnreadCount()
        }
    }

    // Volume keys turn pages instead of changing the volume (mirrors the original
    // volumeButtonPageTurnEnabled): the root takes the focus while no sheet is up, and the preview
    // pass consumes the press before the window — and the system — can act on it.
    val volumeKeyModifier = rememberVolumeKeyPagingModifier(
        enabled = settings.volumeButtonPageTurnEnabled && !sheetOpen,
        rtl = directionNow == ReadingDirection.Rtl,
    ) { page ->
        if (page == VolumeKeyPage.Next) tapNext() else tapPrevious()
    }

    // A down alone is not navigation: it may open controls, long-press or start a zoom. Invalidate
    // pending geometry only after a real drag passes touch slop; taps are marked by stepPage instead.
    val inputStatus = rememberUpdatedState(uiState.status)
    val inputInitialized = rememberUpdatedState(pageInitialized)
    val rootInputModifier = Modifier.pointerInput(presentedBook.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dragDetected = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (!dragDetected && event.changes.count { it.pressed } == 1 &&
                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                ) {
                    dragDetected = true
                    if (inputStatus.value == ReaderPagesStatus.Ready && inputInitialized.value) {
                        navigationGeneration++
                    }
                }
            }
        }
    }

    // Manga translation: provide the reader-scoped flows to every page cell; null when the feature is
    // off so no overlay composes and no inference is ever triggered.
    val translationEnabled by viewModel.translationEnabled.collectAsStateWithLifecycle()
    val autoTranslationEnabled by viewModel.autoTranslationEnabled.collectAsStateWithLifecycle()
    val translationConfiguration by viewModel.translationConfiguration.collectAsStateWithLifecycle()
    // Auto-translate on page turn (iOS syncMangaTranslationPage): current page + a one-page prefetch,
    // so reading forward needs no per-page manual tap. Gated on initialization to avoid a spurious
    // run before the restored page settles.
    LaunchedEffect(page, autoTranslationEnabled, translationConfiguration, pageInitialized) {
        if (autoTranslationEnabled && pageInitialized) {
            // Translate the whole visible range (both pages of a dual spread), then prefetch the next.
            val visiblePages = items.firstOrNull { page in it.pages }?.pages ?: listOf(page)
            viewModel.syncTranslation(visiblePages)
        }
    }
    // Surface translation failures as a toast: the chrome icon alone (dimmed on error) was invisible
    // to users, so a failed translate looked like the button did nothing.
    val pageTranslationStates by viewModel.translations.collectAsStateWithLifecycle()
    val currentTranslationError = (pageTranslationStates[page] as? TranslationState.Error)?.reason
    LaunchedEffect(currentTranslationError) {
        currentTranslationError?.let { reason ->
            android.widget.Toast.makeText(context, reason, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    var translationPanelPage by remember { mutableStateOf<Int?>(null) }
    val translationAccess = remember(viewModel) {
        ReaderTranslationAccess(
            viewModel.translations,
            viewModel.translationVisible,
            viewModel::togglePageTranslation,
            { translationPanelPage = it },
            viewModel.regionColors,
        )
    }
    // Long-press on the page translate button opens a CENTERED dialog panel with the full translation
    // configuration (service / model / thinking / languages), adjustable without leaving the reader.
    if (translationPanelPage != null) {
        Dialog(onDismissRequest = { translationPanelPage = null }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                // Darker dialog backdrop so each SettingsSection card (colorScheme.surface) reads as a
                // distinct raised group; a surface-on-surface dialog would blur the group boundaries.
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    // Height wraps the content up to a cap, so a short list doesn't leave blank space
                    // at the bottom (the previous fixed 85% height did on portrait tablets).
                    .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.85f),
            ) {
                MangaTranslationSettingsContent(modifier = Modifier.wrapContentHeight())
            }
        }
    }
    CompositionLocalProvider(
        LocalReaderTranslation provides (if (translationEnabled) translationAccess else null),
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(readerBackground)
            .then(volumeKeyModifier)
            .then(rootInputModifier),
    ) {
        when (uiState.status) {
            ReaderPagesStatus.Loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    // No page gestures exist yet, but a tap should still toggle the chrome
                    .pointerInput(Unit) { detectTapGestures { chromeVisible = !chromeVisible } },
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = pageContentColor)
            }

            ReaderPagesStatus.Error -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.reader_pages_load_failed),
                    style = MaterialTheme.typography.titleSmall,
                    color = pageContentColor.copy(alpha = 0.85f),
                )
                TextButton(onClick = { viewModel.retry(presentedBook) }) {
                    Text(stringResource(R.string.common_retry), color = pageContentColor)
                }
            }

            ReaderPagesStatus.Ready -> {
                when {
                    isWebtoon -> WebtoonReader(
                        items = items,
                        pageWidthPercentage = settings.webtoonPageWidthPercentage,
                        imageLoader = imageLoader,
                        settings = settings,
                        rotationDegrees = rotationDegrees,
                        state = webtoonState,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(contentVisibilityModifier)
                            .readerGlassBackdrop(readerGlassBackdrop)
                            .padding(contentInset)
                            .then(gestureModifier)
                            .nestedScroll(continueConnection),
                        pageUrl = viewModel::pageImageUrl,
                        endPage = endPage,
                        previousEndPage = previousEndPage,
                        onMeasuredRatio = viewModel::reportDims,
                    )

                    isVertical -> VerticalPager(
                        state = pagerState,
                        key = { index -> items[index].cellKey.toString() },
                        modifier = Modifier
                            .fillMaxSize()
                            .then(contentVisibilityModifier)
                            .readerGlassBackdrop(readerGlassBackdrop)
                            .padding(contentInset)
                            .then(zoomModifier)
                            .then(gestureModifier)
                            .nestedScroll(continueConnection),
                        userScrollEnabled = !zoomed,
                        contentPadding = PaddingValues(0.dp),
                        // Pre-compose adjacent pages (mirroring the offscreen preload of the iOS
                        // native pager): no loading placeholder flash while turning pages
                        beyondViewportPageCount = 1,
                    ) { index ->
                        val item = items.getOrNull(index) ?: return@VerticalPager
                        when {
                            item is ReaderViewItem.End -> endPage(Modifier.fillMaxSize())
                            item is ReaderViewItem.PreviousEnd -> previousEndPage(Modifier.fillMaxSize())
                            else -> ViewerPage(
                                item = item,
                                imageLoader = imageLoader,
                                settings = settings,
                                rotationDegrees = rotationDegrees,
                                contentColor = pageContentColor,
                                pageUrl = viewModel::pageImageUrl,
                                readingDirection = directionNow,
                                firstHalfOnLeft = firstHalfOnLeft,
                                // The pre-composed neighbour is a preload cell, not the page being
                                // read: keep its waifu2x work behind the visible page (plan §7)
                                enhancementPriority = if (index == pagerState.currentPage) {
                                    ImageEnhancer.PRIORITY_VISIBLE
                                } else {
                                    ImageEnhancer.PRIORITY_ADJACENT
                                },
                                cellVisible = index == pagerState.currentPage,
                                onMeasuredRatio = viewModel::reportDims,
                            )
                        }
                    }

                    coverDeck -> CoverDeck(
                        state = deckState,
                        items = items,
                        rtl = directionNow == ReadingDirection.Rtl,
                        zoomed = zoomed,
                        backgroundColor = readerBackground,
                        refresh = settings.pageTransition == PageTransitionStyle.Refresh,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(contentVisibilityModifier)
                            .readerGlassBackdrop(readerGlassBackdrop)
                            .padding(contentInset)
                            .then(zoomModifier)
                            .then(gestureModifier),
                    ) { item, isActive ->
                        // The two idle neighbours are a preload window: their base image is already
                        // requested at display size by composition alone, so only their waifu2x work
                        // is demoted (ADJACENT, plan §7's "相邻页 2"). Keeping them at VISIBLE made
                        // the *visible* page queue behind them, because the deck composes back,
                        // middle, then front — the page on screen submitted last.
                        val priority = if (isActive) {
                            ImageEnhancer.PRIORITY_VISIBLE
                        } else {
                            ImageEnhancer.PRIORITY_ADJACENT
                        }
                        when {
                            item is ReaderViewItem.End -> endPage(Modifier.fillMaxSize())
                            item is ReaderViewItem.PreviousEnd -> previousEndPage(Modifier.fillMaxSize())
                            else -> ViewerPage(
                                item = item,
                                imageLoader = imageLoader,
                                settings = settings,
                                rotationDegrees = rotationDegrees,
                                contentColor = pageContentColor,
                                pageUrl = viewModel::pageImageUrl,
                                readingDirection = directionNow,
                                firstHalfOnLeft = firstHalfOnLeft,
                                enhancementPriority = priority,
                                cellVisible = isActive,
                                onMeasuredRatio = viewModel::reportDims,
                            )
                        }
                    }

                    else -> HorizontalPager(
                        state = pagerState,
                        key = { index -> items[index].cellKey.toString() },
                        modifier = Modifier
                            .fillMaxSize()
                            .then(contentVisibilityModifier)
                            .readerGlassBackdrop(readerGlassBackdrop)
                            .padding(contentInset)
                            .then(zoomModifier)
                            .then(gestureModifier)
                            .nestedScroll(continueConnection),
                        userScrollEnabled = !zoomed,
                        reverseLayout = directionNow == ReadingDirection.Rtl,
                        contentPadding = PaddingValues(0.dp),
                        // The iOS pager keeps minimumLineSpacing 0 in both transitions, so the two
                        // pages of a swipe touch instead of showing a gap
                        pageSpacing = 0.dp,
                        // Pre-compose adjacent pages (mirroring the offscreen preload of the iOS
                        // native pager): no loading placeholder flash while turning pages
                        beyondViewportPageCount = 1,
                    ) { index ->
                        // Scroll mode keeps the plain pager slide; the Cover transition lives in the
                        // deck branch above (a per-page translationX inside the pager used to pin
                        // every composed page at the same spot, so dragging moved nothing).
                        val item = items.getOrNull(index) ?: return@HorizontalPager
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(if (index == pagerState.currentPage) 1f else 0f),
                        ) {
                            when {
                                item is ReaderViewItem.End -> endPage(Modifier.fillMaxSize())
                                item is ReaderViewItem.PreviousEnd -> previousEndPage(Modifier.fillMaxSize())
                                else -> ViewerPage(
                                    item = item,
                                    imageLoader = imageLoader,
                                    settings = settings,
                                    rotationDegrees = rotationDegrees,
                                    contentColor = pageContentColor,
                                    pageUrl = viewModel::pageImageUrl,
                                    readingDirection = directionNow,
                                    firstHalfOnLeft = firstHalfOnLeft,
                                    enhancementPriority = if (index == pagerState.currentPage) {
                                        ImageEnhancer.PRIORITY_VISIBLE
                                    } else {
                                        ImageEnhancer.PRIORITY_ADJACENT
                                    },
                                    cellVisible = index == pagerState.currentPage,
                                    onMeasuredRatio = viewModel::reportDims,
                                )
                            }
                        }
                    }
                }

                // Do not expose a black alpha=0 frame while anchoring. Keep the outgoing cell painted
                // above the hidden Pager/Cover until the destination is aligned; its Single/Dual/Half
                // identity and crop are preserved, including repeated geometry waves during paging.
                anchorOverlayItem?.let { overlayItem ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(readerBackground)
                            .padding(contentInset)
                            .then(zoomModifier),
                    ) {
                        when (overlayItem) {
                            is ReaderViewItem.End -> endPage(Modifier.fillMaxSize())
                            is ReaderViewItem.PreviousEnd -> previousEndPage(Modifier.fillMaxSize())
                            else -> ViewerPage(
                                item = overlayItem,
                                imageLoader = imageLoader,
                                settings = settings,
                                rotationDegrees = rotationDegrees,
                                contentColor = pageContentColor,
                                pageUrl = viewModel::pageImageUrl,
                                readingDirection = directionNow,
                                firstHalfOnLeft = firstHalfOnLeft,
                                enhancementPriority = ImageEnhancer.PRIORITY_VISIBLE,
                                cellVisible = true,
                                onMeasuredRatio = viewModel::reportDims,
                            )
                        }
                    }
                }

                // Tap zone hints (mirrors the original triggerTapZoneOverlay: when the content is
                // ready or the tap zone mode changes, a help overlay shows for ~0.4s and then hides
                // itself; it does not follow the chrome visibility)
                var tapHintsVisible by remember { mutableStateOf(false) }
                LaunchedEffect(settings.showTapZoneHints, settings.tapZoneMode, settings.tapZoneInversion) {
                    if (settings.showTapZoneHints && !settings.tapZoneMode.isDisabled) {
                        delay(100)
                        tapHintsVisible = true
                        delay(400)
                        tapHintsVisible = false
                    } else {
                        tapHintsVisible = false
                    }
                }
                if (tapHintsVisible) {
                    TapZoneHints(
                        mode = settings.tapZoneMode,
                        isRtl = directionNow == ReadingDirection.Rtl,
                        inversion = settings.tapZoneInversion,
                    )
                }

                // Per-page translate action floated OVER the pager as a sibling overlay (like the
                // page-number capsule), NOT a child inside the page. Inside the pager its hit test lost
                // to the pager's scroll/tap gestures (tapping it turned the page); as a sibling overlay
                // its pointer input wins, exactly like iOS where the button outranks the pager gesture.
                // One button PER VISIBLE page: a dual spread shows two, so each page toggles its own
                // translation (the previous single button only controlled the spread's second page).
                if (translationEnabled && pageInitialized) {
                    val visiblePages = items.firstOrNull { page in it.pages }?.pages ?: listOf(page)
                    visiblePages.forEachIndexed { index, pageNum ->
                        MangaTranslationButton(
                            pageNumber = pageNum,
                            modifier = Modifier
                                // In a dual spread the first page's button hugs the left, the last hugs
                                // the right; a single page keeps the bottom-end corner.
                                .align(
                                    if (visiblePages.size > 1 && index == 0) Alignment.BottomStart
                                    else Alignment.BottomEnd
                                )
                                .padding(16.dp),
                        )
                    }
                }

                // Page number (shown while the chrome is hidden, avoiding duplication with the bottom bar)
                if (settings.showPageNumber && !chromeVisible && pageCount > 0) {
                    // Floated over arbitrary page art: put the text on a scrim capsule so it
                    // stays readable on same-coloured pages (mirrors the page-jump capsule)
                    Text(
                        text = "$page / $pageCount",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = pageContentColor,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 20.dp)
                            .readerGlassDepth(!settings.controlsGradient, RoundedCornerShape(50))
                            .clip(RoundedCornerShape(50))
                            .readerGlassBlur(
                                if (settings.controlsGradient) null else readerGlassBackdrop,
                                RoundedCornerShape(50),
                            )
                            .background(
                                readerGlassTint(
                                    chromeScrim,
                                    if (settings.controlsGradient) null else readerGlassBackdrop,
                                ),
                            )
                            // Faint edge keeps the capsule visible on pages matching the
                            // reader background colour
                            .border(
                                1.dp,
                                readerGlassBorderColor(readerBackground, pageContentColor, !settings.controlsGradient),
                                RoundedCornerShape(50),
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                // Reading progress bar (optional, while the chrome is hidden)
                if (settings.showProgressBar && !chromeVisible && pageCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                            // Solid mid-tone track: stays visible on pages of either colour,
                            // the fill contrasts it
                            .background(chromeTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((page.toFloat() / pageCount).coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .background(pageContentColor.copy(alpha = 0.85f)),
                        )
                    }
                }
            }
        }

        // Top bar
        AnimatedVisibility(
            visible = chromeShown,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            // Shared top-bar content pieces: gradient mode lays them out as one full-width
            // band; solid mode splits them into a left adaptive-length capsule (back + title)
            // and a right capsule (menu)
            val topBarBack: @Composable () -> Unit = {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.reader_exit_reading),
                        tint = chromeContent,
                    )
                }
                if (incognito) {
                    Icon(
                        Icons.Filled.VisibilityOff,
                        contentDescription = stringResource(R.string.reader_incognito),
                        tint = chromeContent.copy(alpha = 0.85f),
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            val topBarTitle: @Composable (Modifier) -> Unit = { titleModifier ->
                Column(
                    modifier = titleModifier
                        .padding(start = if (incognito) 8.dp else 0.dp)
                        // Mirrors the iOS top-bar title button: tapping the title opens the book detail sheet
                        .clickable { showDetailSheet = true },
                ) {
                    // Mirrors the iOS readerChapterTitle: oneshots show the book title and hide the
                    // volume-number subtitle
                    Text(
                        if (presentedBook.oneshot) presentedBook.title else presentedBook.seriesTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = chromeContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!presentedBook.oneshot) {
                        Text(
                            presentedBook.number,
                            style = MaterialTheme.typography.bodySmall,
                            color = chromeContent.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            val topBarMenu: @Composable () -> Unit = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.common_more), tint = chromeContent)
                    }
                    ReaderOptionsMenu(
                        expanded = menuOpen,
                        direction = directionNow,
                        pageLayout = pageLayoutNow,
                        splitWideMode = splitWideNow,
                        rotationDegrees = rotationDegrees,
                        translationEnabled = autoTranslationEnabled,
                        onTranslationToggle = { viewModel.setBookTranslationEnabled(it) },
                        soloAction = soloAction,
                        soloCoverPage = soloCoverNow,
                        directionOverride = directionOverride,
                        directionIsBookOnly = directionIsBookOnly,
                        onDirectionBookOnlyChange = { directionIsBookOnly = it },
                        onDirectionChange = { picked ->
                            // Applied for this session and remembered (null = "Follow default": forget the
                            // remembered choice and fall back to the reader defaults / series metadata chain).
                            // A pick writes the whole series unless "only for this book" is on; a series pick
                            // also drops this book's older exception, otherwise it would keep winning.
                            directionOverride = picked
                            direction = picked ?: resolveReadingDirection(
                                seriesDirection = readingDirectionFromSeriesToken(uiState.seriesDirection),
                                forceDefault = settings.forceDefaultDirection,
                                defaultDirection = defaultDirection,
                            )
                            val bookDtoId = uiState.bookDtoId
                            val seriesDtoId = presentedBook.seriesDtoId
                            when {
                                picked == null -> {
                                    // Following the defaults clears both levels for this book's series
                                    bookDtoId?.let { settingsViewModel.setBookDirection(it, null) }
                                    seriesDtoId?.let { settingsViewModel.setSeriesDirection(it, null) }
                                }
                                directionIsBookOnly || seriesDtoId == null -> {
                                    // No series identity to key by, so the book-level memory is all we have
                                    bookDtoId?.let { settingsViewModel.setBookDirection(it, picked) }
                                }
                                else -> {
                                    settingsViewModel.setSeriesDirection(seriesDtoId, picked)
                                    bookDtoId?.let { settingsViewModel.setBookDirection(it, null) }
                                }
                            }
                        },
                        onPageLayoutChange = { pageLayout = it },
                        onToggleSoloCover = { soloCoverPage = !soloCoverNow },
                        splitWideOverride = splitWideOverride,
                        splitWideIsBookOnly = splitWideIsBookOnly,
                        onSplitWideBookOnlyChange = { splitWideIsBookOnly = it },
                        onSplitWideModeChange = { picked ->
                            // Same memory rules as the direction (null = "Follow default": forget both levels)
                            splitWideOverride = picked
                            splitWideMode = picked ?: settings.defaultSplitWideMode
                            val bookDtoId = uiState.bookDtoId
                            val seriesDtoId = presentedBook.seriesDtoId
                            when {
                                picked == null -> {
                                    bookDtoId?.let { settingsViewModel.setBookSplitWideMode(it, null) }
                                    seriesDtoId?.let { settingsViewModel.setSeriesSplitWideMode(it, null) }
                                }
                                splitWideIsBookOnly || seriesDtoId == null -> {
                                    bookDtoId?.let { settingsViewModel.setBookSplitWideMode(it, picked) }
                                }
                                else -> {
                                    settingsViewModel.setSeriesSplitWideMode(seriesDtoId, picked)
                                    bookDtoId?.let { settingsViewModel.setBookSplitWideMode(it, null) }
                                }
                            }
                        },
                        onRotationChange = { rotationDegrees = it },
                        onOpenSettings = { showSettings = true },
                        onSharePage = {
                            viewModel.pageShareUrl(page)?.let { url -> sharePageUrl(context, url) }
                        },
                        onOpenPageJump = { showPageJump = true },
                        onOpenToc = if (uiState.tableOfContents.isNotEmpty()) {
                            { showToc = true }
                        } else {
                            null
                        },
                        onOpenBookNavigation = if (previousBook != null || uiState.adjacent.next != null) {
                            { showBookNavigation = true }
                        } else {
                            null
                        },
                        onOpenPreviousBook = previousBook?.let { prev -> { openPrevious(prev) } },
                        onOpenNextBook = uiState.adjacent.next?.let { next -> { openNext(next) } },
                        onDismiss = { menuOpen = false },
                    )
                }
            }
            if (settings.controlsGradient) {
                // Gradient mode: full-width band that fades into the page, extending under the
                // status bar (background is applied before the insets padding)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Swallow stray taps across the whole band (mirrors iOS
                        // .contentShape(Rectangle())) so they cannot fall through to the
                        // tap-to-turn gestures
                        .pointerInput(Unit) { detectTapGestures { } }
                        .background(
                            // Ease-out multi-stop fade: a raw two-stop linear ramp fades too
                            // steeply inside the short band and shows a visible edge; the
                            // extra bottom padding below lengthens the fade area
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.85f),
                                0.45f to Color.Black.copy(alpha = 0.5f),
                                0.75f to Color.Black.copy(alpha = 0.18f),
                                1f to Color.Transparent,
                            ),
                        )
                        // Avoid the status bar; ignoringVisibility keeps the layout stable
                        // while system bars show/hide
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        // Extra transparent strip at the bottom so the fade has room to
                        // dissolve into the page instead of ending at the buttons
                        .padding(bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    topBarBack()
                    topBarTitle(Modifier.weight(1f))
                    topBarMenu()
                }
            } else {
                // Solid mode: left adaptive-length capsule (back + title) and right capsule
                // (menu); the gap between the capsules stays clear so taps still turn pages
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Avoid the status bar; ignoringVisibility keeps the layout stable
                        // while system bars show/hide
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    // Push the menu capsule to the trailing edge while the title capsule
                    // keeps its adaptive, content-hugging length
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            // Hug the content, but shrink (title ellipsizes) when space is tight
                            .weight(1f, fill = false)
                            .readerGlassDepth(!settings.controlsGradient, RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp))
                            .readerGlassBlur(readerGlassBackdrop, RoundedCornerShape(24.dp))
                            .background(readerGlassTint(chromeScrim, readerGlassBackdrop))
                            // Faint edge: keeps the capsule visible on pages matching the
                            // reader background colour
                            .border(
                                1.dp,
                                readerGlassBorderColor(readerBackground, chromeContent, !settings.controlsGradient),
                                RoundedCornerShape(24.dp),
                            )
                            // Swallow stray taps inside the capsule; taps in the gap between the
                            // capsules still turn pages
                            .pointerInput(Unit) { detectTapGestures { } }
                            // Asymmetric padding: the back IconButton already contributes its
                            // own internal padding on the left, so the trailing side gets the
                            // matching 16dp for a visually equal margin
                            .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        topBarBack()
                        topBarTitle(Modifier)
                    }
                    Box(
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .readerGlassDepth(!settings.controlsGradient, RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp))
                            .readerGlassBlur(readerGlassBackdrop, RoundedCornerShape(24.dp))
                            .background(readerGlassTint(chromeScrim, readerGlassBackdrop))
                            .border(
                                1.dp,
                                readerGlassBorderColor(readerBackground, chromeContent, !settings.controlsGradient),
                                RoundedCornerShape(24.dp),
                            )
                            .pointerInput(Unit) { detectTapGestures { } },
                    ) {
                        topBarMenu()
                    }
                }
            }
        }

        // Bottom bar: page capsule + capsule progress bar (mirrors iOS DivinaControlsOverlayView bottomOverlayContent)
        AnimatedVisibility(
            visible = chromeShown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (settings.controlsGradient) {
                            // Gradient mode: full-width band that fades upward into the page,
                            // extending under the navigation bar
                            Modifier
                                // Swallow stray taps across the whole band so they cannot fall
                                // through to the tap-to-turn gestures
                                .pointerInput(Unit) { detectTapGestures { } }
                                .background(
                                    // Ease-out multi-stop fade (mirrors the top bar); the
                                    // extra top padding below lengthens the fade area
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.25f to Color.Black.copy(alpha = 0.18f),
                                        0.55f to Color.Black.copy(alpha = 0.5f),
                                        1f to Color.Black.copy(alpha = 0.9f),
                                    ),
                                )
                                // Avoid the navigation bar; ignoringVisibility keeps the layout
                                // stable while system bars show/hide
                                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                                // Extra transparent strip at the top so the fade has room to
                                // dissolve into the page
                                .padding(top = 14.dp)
                        } else {
                            // Solid mode: no wrapping card — the page-jump capsule and the
                            // progress bar float on their own, so taps between them turn pages
                            Modifier
                                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PageJumpCapsule(
                        page = page,
                        pageCount = pageCount,
                        onClick = { showPageJump = true },
                        contentColor = chromeContent,
                        // On the gradient band a translucent content-tinted capsule reads well;
                        // floating free it needs the scrim itself as its container
                        containerColor = if (settings.controlsGradient) chromeContent.copy(alpha = 0.14f) else chromeScrim,
                        blurBackdrop = if (settings.controlsGradient) null else readerGlassBackdrop,
                        elevated = !settings.controlsGradient,
                    )
                }
                // Capsule progress bar (mirrors iOS ReadingProgressBar: dim track, white fill, reversed in RTL)
                val fillFraction = if (pageCount > 0) (page.toFloat() / pageCount).coerceIn(0f, 1f) else 0f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp, bottom = 12.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (settings.controlsGradient) chromeContent.copy(alpha = 0.3f) else chromeTrack),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fillFraction)
                            .align(if (directionNow == ReadingDirection.Rtl) Alignment.CenterEnd else Alignment.CenterStart)
                            .background(chromeContent),
                    )
                }
            }
        }
    }
    }

    if (showSettings) {
        ReaderSettingsSheet(
            settings = settings,
            direction = directionNow,
            onUpdate = settingsViewModel::update,
            onDismiss = { showSettings = false },
        )
    }
    if (showPageJump) {
        ReaderPageJumpSheet(
            currentPage = page,
            pageCount = pageCount,
            imageLoader = imageLoader,
            isRtl = directionNow == ReadingDirection.Rtl,
            pageThumbnailModel = viewModel::pageThumbnailModel,
            cachedPageThumbnailModel = viewModel::cachedPageThumbnailModel,
            onJump = {
                jumpToPage(it)
                showPageJump = false
            },
            onShare = { p ->
                viewModel.pageShareUrl(p)?.let { url -> sharePageUrl(context, url) }
            },
            onDismiss = { showPageJump = false },
        )
    }
    if (showToc) {
        ReaderTocSheet(
            entries = uiState.tableOfContents,
            currentPage = page,
            onSelect = { entry ->
                showToc = false
                jumpToPage(entry.pageNumber)
            },
            onDismiss = { showToc = false },
        )
    }
    if (showBookNavigation) {
        LaunchedEffect(uiState.bookDtoId, uiState.readListId, showBookNavigation) {
            viewModel.loadBookNavigation(presentedBook.seriesDtoId)
        }
        ReaderBookNavigationSheet(
            books = bookNavigation.books,
            currentBookId = presentedBook.id,
            currentBookDtoId = uiState.bookDtoId,
            collectionTitle = if (uiState.readListId != null) {
                uiState.readListName
            } else {
                presentedBook.seriesTitle.ifBlank { null }
            },
            showsSeriesTitle = bookNavigation.showsSeriesTitle,
            loading = bookNavigation.loading,
            onSelect = { selected ->
                showBookNavigation = false
                val isCurrent = selected.id == presentedBook.id ||
                    (uiState.bookDtoId != null && DetailIdRegistry.bookDtoId(selected.id) == uiState.bookDtoId)
                if (!isCurrent) openSelectedBook(selected)
            },
            onDismiss = { showBookNavigation = false },
        )
    }
    if (showDetailSheet) {
        ReaderDetailSheet(
            book = presentedBook,
            onDismiss = { showDetailSheet = false },
            onVisitSeries = onVisitSeries,
            onOpenReadList = onOpenReadList,
            onBrowseFilter = onBrowseFilter,
            onBrowseSeriesFilter = onBrowseSeriesFilter,
        )
    }
    contextMenuPage?.let { current ->
        val isSolo = current.number in soloPages
        val canSolo = allowDualPairs && !current.isLandscape && !isSolo
        ReaderPageMenuSheet(
            page = current,
            pageUrl = viewModel.pageShareUrl(current.number),
            soloAction = if (isSolo || canSolo) {
                SoloMenuAction(
                    isSolo = isSolo,
                    displayPage = current.number,
                    onToggle = { viewModel.toggleSoloPage(current.number) },
                )
            } else {
                null
            },
            onDismiss = { contextMenuPage = null },
        )
    }
}

/** Whether the network is Wi-Fi (or Ethernet): used by the "preload on Wi-Fi only" gate (mirrors the original wifiOnlyPreload). */
private fun isWifiConnected(context: android.content.Context): Boolean {
    val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
        as? android.net.ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
}

/** Shares the current page link (mirrors the original menu share action). */
private fun sharePageUrl(context: android.content.Context, url: String) {
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, url)
    }
    context.startActivity(android.content.Intent.createChooser(intent, context.getString(R.string.reader_share_page)))
}

/** Webtoon: continuous vertical scroll without snapping; page width and tap-scroll height come from settings. */
@Composable
private fun WebtoonReader(
    items: List<ReaderViewItem>,
    pageWidthPercentage: Float,
    imageLoader: ImageLoader,
    settings: DivinaSettings,
    rotationDegrees: Int,
    state: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
    pageUrl: (Int) -> String?,
    endPage: @Composable (Modifier) -> Unit,
    previousEndPage: @Composable (Modifier) -> Unit,
    /** Decoded aspect ratio of a page whose server dimensions are unknown. */
    onMeasuredRatio: (Int, Float) -> Unit,
) {
    val widthFraction = (pageWidthPercentage / 100f).coerceIn(0.5f, 1f)
    // The strip is ONE long LazyColumn, so every cell is measured with an INFINITE max height. The
    // end-of-book cards are themselves scrollable (ReaderEndPage keeps its body in a verticalScroll),
    // and a scrollable measured with an infinite height throws "Vertically scrollable component was
    // measured with an infinity maximum height constraints" — that killed the reader as soon as a
    // card scrolled into view. Sizing the cards to the viewport keeps their scroll bounded, and makes
    // a card fill exactly one screen like the paged readers' cell instead of growing with its content.
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
        val endCellHeight = if (constraints.hasBoundedHeight) maxHeight else EndCellFallbackHeight
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(0.dp),
        ) {
            items(
                count = items.size,
                key = { index -> items[index].cellKey.toString() },
            ) { index ->
                val item = items.getOrNull(index) ?: return@items
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    when {
                        item is ReaderViewItem.End -> Box(modifier = Modifier.fillMaxWidth().height(endCellHeight)) {
                            endPage(Modifier.fillMaxSize())
                        }

                        item is ReaderViewItem.PreviousEnd -> Box(modifier = Modifier.fillMaxWidth().height(endCellHeight)) {
                            previousEndPage(Modifier.fillMaxSize())
                        }

                        else -> WebtoonItem(
                            item = item,
                            imageLoader = imageLoader,
                            settings = settings,
                            rotationDegrees = rotationDegrees,
                            contentColor = settings.background.contentColor(
                                androidx.compose.foundation.isSystemInDarkTheme(),
                            ),
                            pageUrl = pageUrl,
                            modifier = Modifier.fillMaxWidth(widthFraction),
                            onMeasuredRatio = onMeasuredRatio,
                        )
                    }
                }
            }
        }
    }
}

/** Height the end-of-book cards fall back to when a host measures them unbounded. */
private val EndCellFallbackHeight = 420.dp

/** A webtoon cell (same structure as the paged ViewerPage, but height is content-driven). */
@Composable
private fun WebtoonItem(
    item: ReaderViewItem,
    imageLoader: ImageLoader,
    settings: DivinaSettings,
    rotationDegrees: Int,
    contentColor: Color,
    pageUrl: (Int) -> String?,
    modifier: Modifier = Modifier,
    onMeasuredRatio: (Int, Float) -> Unit,
) {
    when (item) {
        is ReaderViewItem.Single -> PageImage(
            page = item.page,
            url = pageUrl(item.page.number),
            imageLoader = imageLoader,
            settings = settings,
            rotationDegrees = rotationDegrees,
            contentColor = contentColor,
            modifier = modifier,
            onMeasuredRatio = onMeasuredRatio,
        )

        // Dual-page pair (mirrors the original dual cell: no spacing; the two pages align
        // trailing/leading toward the gutter)
        is ReaderViewItem.Dual -> Row(modifier = modifier) {
            PageImage(
                page = item.first,
                url = pageUrl(item.first.number),
                imageLoader = imageLoader,
                settings = settings,
                rotationDegrees = rotationDegrees,
                contentColor = contentColor,
                modifier = Modifier.weight(1f),
                alignment = Alignment.CenterEnd,
                onMeasuredRatio = onMeasuredRatio,
            )
            PageImage(
                page = item.second,
                url = pageUrl(item.second.number),
                imageLoader = imageLoader,
                settings = settings,
                rotationDegrees = rotationDegrees,
                contentColor = contentColor,
                modifier = Modifier.weight(1f),
                alignment = Alignment.CenterStart,
                onMeasuredRatio = onMeasuredRatio,
            )
        }

        is ReaderViewItem.Half -> PageImage(
            page = item.page,
            url = pageUrl(item.page.number),
            imageLoader = imageLoader,
            settings = settings,
            rotationDegrees = rotationDegrees,
            contentColor = contentColor,
            modifier = modifier,
            half = if (item.secondHalf) 1 else 0,
            onMeasuredRatio = onMeasuredRatio,
        )

        // The end pages own no pages and are rendered by the caller
        is ReaderViewItem.End -> Unit
        is ReaderViewItem.PreviousEnd -> Unit
    }
}

/** A single display cell: single page / dual pair / spread half. */
@Composable
private fun ViewerPage(
    item: ReaderViewItem,
    imageLoader: ImageLoader,
    settings: DivinaSettings,
    rotationDegrees: Int,
    contentColor: Color,
    pageUrl: (Int) -> String?,
    /** Reading direction for dual-page order; independent of the device locale and split-wide mode. */
    readingDirection: ReadingDirection,
    firstHalfOnLeft: Boolean = true,
    /** waifu2x queue level for this cell's pages (plan §7). A pre-composed neighbour passes
     * [ImageEnhancer.PRIORITY_ADJACENT] so the page being read always keeps the queue. */
    enhancementPriority: Int = ImageEnhancer.PRIORITY_VISIBLE,
    /** True when this cell is the page on screen; null where the host has no such notion (a
     * plain composable call site), which keeps the badge rule conservative. */
    cellVisible: Boolean? = null,
    /** Decoded aspect ratio of a page whose server dimensions are unknown. */
    onMeasuredRatio: (Int, Float) -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        when (item) {
            is ReaderViewItem.Single -> PageImage(
                page = item.page,
                url = pageUrl(item.page.number),
                imageLoader = imageLoader,
                settings = settings,
                rotationDegrees = rotationDegrees,
                contentColor = contentColor,
                enhancementPriority = enhancementPriority,
                onMeasuredRatio = onMeasuredRatio,
            )

            // Dual-page pair (mirrors the original: no spacing; the two pages align toward the gutter).
            // iOS forces the content stack's semantic direction; scope the same rule to this Row so
            // RTL puts the earlier page on the right without changing the model or Half crop logic.
            is ReaderViewItem.Dual -> CompositionLocalProvider(
                LocalLayoutDirection provides if (readingDirection == ReadingDirection.Rtl) {
                    LayoutDirection.Rtl
                } else {
                    LayoutDirection.Ltr
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PageImage(
                        page = item.first,
                        url = pageUrl(item.first.number),
                        imageLoader = imageLoader,
                        settings = settings,
                        rotationDegrees = rotationDegrees,
                        contentColor = contentColor,
                        modifier = Modifier.weight(1f),
                        alignment = Alignment.CenterEnd,
                        enhancementPriority = enhancementPriority,
                        onMeasuredRatio = onMeasuredRatio,
                    )
                    PageImage(
                        page = item.second,
                        url = pageUrl(item.second.number),
                        imageLoader = imageLoader,
                        settings = settings,
                        rotationDegrees = rotationDegrees,
                        contentColor = contentColor,
                        modifier = Modifier.weight(1f),
                        alignment = Alignment.CenterStart,
                        enhancementPriority = enhancementPriority,
                        onMeasuredRatio = onMeasuredRatio,
                    )
                }
            }

            is ReaderViewItem.Half -> PageImage(
                page = item.page,
                url = pageUrl(item.page.number),
                imageLoader = imageLoader,
                settings = settings,
                rotationDegrees = rotationDegrees,
                contentColor = contentColor,
                half = if (item.secondHalf) 1 else 0,
                firstHalfOnLeft = firstHalfOnLeft,
                enhancementPriority = enhancementPriority,
                cellVisible = cellVisible,
                onMeasuredRatio = onMeasuredRatio,
            )

            // The end pages own no pages and are rendered by the caller
            is ReaderViewItem.End -> Unit
            is ReaderViewItem.PreviousEnd -> Unit
        }
    }
}

/**
 * Page image: ContentScale.Fit; background/shadow/rotation/cropping come from settings.
 * Shows a page-number placeholder while loading; failures can be retried.
 */
@Composable
private fun PageImage(
    page: ReaderPage,
    url: String?,
    imageLoader: ImageLoader,
    settings: DivinaSettings,
    rotationDegrees: Int,
    contentColor: Color,
    modifier: Modifier = Modifier,
    half: Int? = null,
    /** In half mode: the first half is the left side of the spread unless the reading direction is right-to-left. */
    firstHalfOnLeft: Boolean = true,
    /** Content alignment inside the cell (toward the gutter in dual pairs; mirrors the original trailing/leading). */
    alignment: Alignment = Alignment.Center,
    /** waifu2x queue level; see [ViewerPage]. */
    enhancementPriority: Int = ImageEnhancer.PRIORITY_VISIBLE,
    /** True when this cell is the page on screen; null where the host has no such notion. */
    cellVisible: Boolean? = null,
    /** Geometry fallback for a dimensionless page; the ViewModel keeps server dimensions authoritative. */
    onMeasuredRatio: (Int, Float) -> Unit,
) {
    // The box is sized from the decoded page once it is available, like iOS (which fits by the loaded
    // UIImage size): the server page.width/height is only the pre-load guess, so missing or stale
    // metadata cannot leave a band inside an otherwise width-hugging box.
    var imageState by remember(page.number, half) { mutableStateOf<AsyncImagePainter.State?>(null) }
    // Kept across a model swap (source → enhanced): while the sharp version decodes, the frame
    // keeps painting the bitmap the reader was already looking at instead of flashing a spinner.
    var lastPainter by remember(page.number, half) {
        mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null)
    }
    // Ratio this cell settled on once it decoded. Held across a model swap: while the enhanced
    // request sits in Loading there is no painter to measure, and re-deriving from page.width/height
    // (or the 0.7 fallback when metadata is stale) would resize the box mid-scroll — in a webtoon
    // strip that moves the LazyColumn's item height for a frame, which is what reads as "the scroll
    // position jumped when the 2x page replaced the source".
    var lastRatio by remember(page.number, half) { mutableStateOf<Float?>(null) }
    val needsMeasuredRatio = page.aspectRatio == null
    LaunchedEffect(imageState) {
        (imageState as? AsyncImagePainter.State.Success)?.let { state ->
            lastPainter = state.painter
            state.painter.intrinsicSize
                .takeIf { it.width > 0f && it.height > 0f }
                ?.let { it.width / it.height }
                ?.takeIf { it.isFinite() && it > 0f }
                ?.let { ratio ->
                    lastRatio = ratio
                    // Same source as the webui's onLoad -> recordMeasured: no extra request, just the
                    // already-decoded painter. Only the ratio is reported; border crop / 2x upscale
                    // change the bitmap's pixels, so this must never pose as PageDto.width/height.
                    if (needsMeasuredRatio) onMeasuredRatio(page.number, ratio)
                }
        }
    }
    val metadataRatio = page.aspectRatio ?: 0f
    val fullRatio = lastRatio
        ?: metadataRatio.takeIf { it.isFinite() && it > 0f }
        ?: 0.7f

    val rotationModifier = Modifier.graphicsLayer {
        if (rotationDegrees != 0) {
            rotationZ = rotationDegrees.toFloat()
            val base = if (fullRatio > 1f) 1f / fullRatio else fullRatio
            val scale = when (rotationDegrees % 180) {
                0 -> 1f
                else -> base.coerceIn(0.35f, 1f)
            }
            scaleX = scale
            scaleY = scale
        }
    }
    // Mirrors the iOS page shadow (black 0.25 / radius 2pt / offset y2): a light elevation, not a deep shadow
    val shadowModifier = if (settings.showPageShadow) {
        Modifier.shadow(elevation = 2.dp, shape = RoundedCornerShape(2.dp))
    } else {
        Modifier
    }
    val context = LocalContext.current
    val crop = settings.borderCrop
    val upscale = settings.upscale
    // Watched per page cell: each finished enhancement flips this page's request key, which swaps
    // the already-visible source bitmap for the cached 2x one (plan §5.4, item 3).
    val imageEnhancer = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, ImageLoaderEntryPoint::class.java)
            .imageEnhancer()
    }
    val enhancedKeys by imageEnhancer.readyKeys.collectAsState()
    val processingKeys by imageEnhancer.processingKeys.collectAsState()
    val upscaleConfig = remember(upscale) {
        UpscaleConfig(
            mode = upscale.mode,
            denoise = upscale.denoise,
            autoTriggerScale = upscale.autoTriggerScale,
            precision = upscale.precision,
            preprocessingMode = upscale.preprocessingMode,
        )
    }
    val pageCacheKey = remember(url, upscaleConfig) {
        url?.takeIf { upscaleConfig.mode != UpscaleMode.Off }?.let {
            EnhancementCache.cacheKey(it, upscaleConfig.denoise, upscaleConfig.precision)
        }
    }
    // Coil compares requests by value, so the completion flag must be part of this page's request
    // extras. Keying the request on the global ready set alone is a no-op: the rebuilt request is
    // equal to the old one and the painter never restarts.
    val enhancementReady = pageCacheKey != null && pageCacheKey in enhancedKeys
    val enhancementProcessing = pageCacheKey != null && pageCacheKey in processingKeys
    // Mirrors the original ReaderBackground.appliesImageMultiplyBlend: a sepia background multiplies
    // into the page image
    val blendFilter = if (settings.background.appliesImageMultiplyBlend) {
        ColorFilter.tint(ReaderBackground.SepiaPaper, BlendMode.Multiply)
    } else {
        null
    }
    val request = remember(context, url, crop, upscaleConfig, enhancementReady, half, page.width, page.height) {
        url?.let {
            ImageRequest.Builder(context).data(it).apply {
                if (crop != BorderCropMode.Disabled) {
                    transformations(BorderCropTransformation(crop))
                }
                if (upscaleConfig.mode != UpscaleMode.Off) {
                    EnhancementDecoder.applyTo(
                        builder = this,
                        config = upscaleConfig,
                        pageUrl = it,
                        // Priority is a typed extra: it is carried into the decoder but stays out of
                        // the request's identity (see the memoryCacheKeyExtra note below), so a slot
                        // changing role (neighbour → front) does not restart the decode it already
                        // has in flight. The enhancer boosts a queued key when the visible page asks
                        // for it again, so the demotion only ever applies while the page is a
                        // preload.
                        priority = enhancementPriority,
                        // A split half is a crop: the page is enlarged until it covers the cell, so
                        // the trigger has to compare against the painted scale (see UpscaleDecision).
                        cover = half != null,
                        srcWidth = page.width,
                        srcHeight = page.height,
                    )
                    // Coil's default compose equality compares memoryCacheKeyExtras but NOT typed
                    // extras. The ready flag and the upscale config must therefore live here, or a
                    // rebuilt request is considered equal and the current painter never restarts.
                    memoryCacheKeyExtra(
                        "waifu2x",
                        "${upscaleConfig.mode}:${upscaleConfig.denoise}:" +
                            "${upscaleConfig.precision}:${upscaleConfig.autoTriggerScale}:" +
                            "ready=$enhancementReady",
                    )
                    // Upscaled pages are ~4x the source pixels; they live in the EnhancementCache
                    // instead of Coil's memory cache.
                    memoryCachePolicy(CachePolicy.DISABLED)
                }
            }.build()
        }
    }

    // Display ratio: in half mode it is half of the full-page ratio (mirrors the original half-page crop)
    val displayRatio = if (half != null) fullRatio / 2f else fullRatio
    // Which side of the spread this cell shows (mirrors isLeftSplitHalf: the first half is the left
    // half of the page unless the reading direction runs right-to-left)
    val halfAnchorLeft = when (half) {
        null -> true
        0 -> firstHalfOnLeft
        else -> !firstHalfOnLeft
    }

    // The page container stays transparent (mirrors the original backgroundColor=.clear: the reader
    // background shows through while loading); the shadow is applied only after the image loads
    // (mirrors the original showPageShadow && image != nil)
    val pageLoaded = imageState is AsyncImagePainter.State.Success

    if (url == null || request == null) {
        PagePlaceholder(
            label = stringResource(R.string.common_page_number, page.number),
            ratio = displayRatio,
            modifier = modifier.then(rotationModifier),
            half = half,
            contentColor = contentColor,
        )
        return
    }

    // Fit the ratio inside the container (mirrors iOS scaleAspectFit: hugs the width in portrait,
    // the height in landscape, showing the whole page uncropped)
    val cellModifier = Modifier
        .fillMaxSize()
        .then(if (pageLoaded) shadowModifier else Modifier)
        // In half mode the cell is a crop of the spread: the clip belongs on the cell, outside the
        // (wider than the cell) page image it cuts apart
        .then(if (half != null) Modifier.clipToBounds() else Modifier)
        // A half cell rotates as a whole, so a 180° rotation keeps showing the same side of the page
        // instead of mirroring the crop
        .then(if (half != null) rotationModifier else Modifier)

    FitRatioBox(ratio = displayRatio, modifier = modifier, contentAlignment = alignment) {
        Box(modifier = cellModifier) {
            if (half != null) {
                // One half of the spread, cropped exactly like the original cropImageForSplitMode: the
                // cell keeps half the spread's ratio, the crop scale fits the page to the cell height
                // (twice the cell width) and the alignment chooses which side stays inside the clip
                SubcomposeAsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.common_page_number, page.number),
                    imageLoader = imageLoader,
                    alignment = if (halfAnchorLeft) Alignment.CenterStart else Alignment.CenterEnd,
                    contentScale = ContentScale.Crop,
                    colorFilter = blendFilter,
                    onState = { imageState = it },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    PageImageStates(
                        pageNumber = page.number,
                        contentColor = contentColor,
                        fallbackPainter = lastPainter,
                        fallbackScale = ContentScale.Crop,
                        fallbackAlignment = if (halfAnchorLeft) Alignment.CenterStart else Alignment.CenterEnd,
                    )
                }
            } else {
                SubcomposeAsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.common_page_number, page.number),
                    imageLoader = imageLoader,
                    contentScale = ContentScale.Fit,
                    colorFilter = blendFilter,
                    onState = { imageState = it },
                    modifier = Modifier.fillMaxSize().then(rotationModifier),
                ) {
                    PageImageStates(
                        pageNumber = page.number,
                        contentColor = contentColor,
                        fallbackPainter = lastPainter,
                        fallbackScale = ContentScale.Fit,
                    )
                }
            }
            // Mirrors the iOS in-page waifu2x badge: a split page is one enhancement but two
            // cells, so the two halves must not both show a badge (it would read as two runs).
            // The badge belongs to the half that is actually on screen instead of the first half
            // by definition: turning to the second half while the first has slid away used to
            // leave the page waiting with no indicator at all. Where the host cannot say which
            // cell is visible, the old rule (first half owns it) stays.
            val badgeAlignment = when {
                half == null -> Alignment.TopEnd
                halfAnchorLeft -> Alignment.TopStart
                else -> Alignment.TopEnd
            }
            val badgeVisible = enhancementProcessing && when {
                half == null -> true
                cellVisible == null -> half == 0
                else -> cellVisible
            }
            UpscaleProcessingBadge(
                visible = badgeVisible,
                modifier = Modifier
                    .align(badgeAlignment)
                    .padding(10.dp),
            )
            // Manga translation overlay sits above the page bitmap (and above the waifu2x badge),
            // matching iOS where the overlay is a sibling of the page image inside the cell.
            // Map original-page coordinates through the same Fit/Crop geometry as the painter. Half
            // cells keep the full image offset toward their selected side; full pages rotate with it.
            val overlayPainter = (imageState as? AsyncImagePainter.State.Success)?.painter ?: lastPainter
            val overlayImageSize = overlayPainter?.intrinsicSize
            PageTranslationOverlay(
                pageNumber = page.number,
                imageWidth = overlayImageSize?.width ?: 0f,
                imageHeight = overlayImageSize?.height ?: 0f,
                crop = half != null,
                horizontalBias = when {
                    half == null -> 0.5f
                    halfAnchorLeft -> 0f
                    else -> 1f
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (half == null) rotationModifier else Modifier),
            )
        }
    }
}

/** iOS-style orange "magnifier 2x" badge, shown only while waifu2x is working on the page. */
@Composable
private fun UpscaleProcessingBadge(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(240)) + scaleIn(initialScale = 0.96f),
        exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.96f),
    ) {
        val pulse = rememberInfiniteTransition(label = "upscaleBadge")
        val pulseAlpha by pulse.animateFloat(
            initialValue = 0.76f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(800),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "upscaleBadgeAlpha",
        )
        val pulseScale by pulse.animateFloat(
            initialValue = 1f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(800),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "upscaleBadgeScale",
        )
        Surface(
            color = Color(0xFFE89B3C).copy(alpha = 0.88f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.graphicsLayer {
                alpha = pulseAlpha
                scaleX = pulseScale
                scaleY = pulseScale
            },
        ) {
            Row(
                modifier = Modifier
                    .height(24.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.ZoomIn,
                    contentDescription = stringResource(R.string.reader_upscale_badge_description),
                    tint = Color.White,
                    modifier = Modifier.size(11.dp),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "2x",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Puts the largest box that keeps [ratio] into the available space (mirrors the fitting semantics
 * of iOS scaleAspectFit): hugs the height when the container is wider, the width when it is taller;
 * with unconstrained height (webtoon list) the height is derived from the width.
 */
@Composable
private fun FitRatioBox(
    ratio: Float,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier,
        contentAlignment = contentAlignment,
    ) {
        val safe = if (ratio.isFinite() && ratio > 0f) ratio else 0.7f
        val sizeModifier = if (
            constraints.maxHeight == androidx.compose.ui.unit.Constraints.Infinity ||
            constraints.maxWidth.toFloat() / constraints.maxHeight.toFloat() < safe
        ) {
            Modifier.fillMaxWidth().aspectRatio(safe)
        } else {
            Modifier.fillMaxHeight().aspectRatio(safe)
        }
        Box(modifier = sizeModifier, content = content)
    }
}

/** Loading/error/success states of SubcomposeAsyncImage (the coil3 state is a StateFlow and must be collected). */
@Composable
private fun coil3.compose.SubcomposeAsyncImageScope.PageImageStates(
    pageNumber: Int,
    contentColor: Color,
    fallbackPainter: androidx.compose.ui.graphics.painter.Painter? = null,
    fallbackScale: ContentScale = ContentScale.Fit,
    fallbackAlignment: Alignment = Alignment.Center,
) {
    val state by painter.state.collectAsState()
    when (state) {
        is AsyncImagePainter.State.Loading ->
            if (fallbackPainter != null) {
                // Model swapped (source → enhanced page): keep the previous bitmap on screen while
                // the new one decodes, so the page never blinks back to the placeholder.
                Image(
                    painter = fallbackPainter,
                    contentDescription = null,
                    contentScale = fallbackScale,
                    alignment = fallbackAlignment,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                PageLoadingIndicator(pageNumber = pageNumber, contentColor = contentColor)
            }
        is AsyncImagePainter.State.Error -> PageErrorIndicator(
            pageNumber = pageNumber,
            contentColor = contentColor,
            onRetry = { painter.restart() },
        )

        else -> SubcomposeAsyncImageContent()
    }
}

/** Mirrors the iOS NativePageItem loading indicator: in-page spinner + page-number placeholder. */
@Composable
private fun PageLoadingIndicator(pageNumber: Int, contentColor: Color) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.dp,
                color = contentColor.copy(alpha = 0.45f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.common_page_number, pageNumber),
                style = MaterialTheme.typography.titleSmall,
                color = contentColor.copy(alpha = 0.45f),
            )
        }
    }
}

/** Load failure placeholder with a retry action. */
@Composable
private fun PageErrorIndicator(pageNumber: Int, contentColor: Color, onRetry: () -> Unit) {
    // A covered cover-deck slot is a preload cell: its retry must not be tappable through the page
    // on screen (LocalCoverSlotInteractive is false there).
    val interactive = LocalCoverSlotInteractive.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.reader_page_load_failed, pageNumber),
                style = MaterialTheme.typography.titleSmall,
                color = contentColor.copy(alpha = 0.45f),
            )
            TextButton(onClick = onRetry, enabled = interactive) {
                Text(stringResource(R.string.common_retry), color = contentColor)
            }
        }
    }
}

@Composable
private fun PagePlaceholder(
    label: String,
    ratio: Float,
    modifier: Modifier = Modifier,
    half: Int? = null,
    contentColor: Color = Color.White,
) {
    val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 0.7f
    FitRatioBox(ratio = safeRatio, modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PageFill)
                .border(1.dp, PageLine),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = label, style = MaterialTheme.typography.titleSmall, color = contentColor.copy(alpha = 0.45f))
                if (half != null) {
                    Text(
                        text = if (half == 0) {
                            stringResource(R.string.reader_page_first_half)
                        } else {
                            stringResource(R.string.reader_page_second_half)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.35f),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

/** Tap-zone hints: the faint divider lines and the labels of the three main zones. */
@Composable
private fun TapZoneHints(mode: TapZoneMode, isRtl: Boolean, inversion: TapZoneInversion) {
    Box(modifier = Modifier.fillMaxSize()) {
        val line = Color.White.copy(alpha = 0.18f)
        // Horizontal thirds divider
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(line)
                .graphicsLayer { translationY = size.height * 0f },
        )
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.reader_tap_zone_hint_previous),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.35f),
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.reader_tap_zone_hint_menu),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.35f),
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.reader_tap_zone_hint_next),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.35f),
                )
            }
        }
    }
}

/**
 * Long-press image menu (aligned with the original Image Context Menu: share, plus showing a single
 * page on its own / cancelling that in dual-page display).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ReaderPageMenuSheet(
    page: ReaderPage,
    pageUrl: String?,
    soloAction: SoloMenuAction?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val pageLabel = stringResource(R.string.common_page_number, page.number)
    val shareLabel = stringResource(R.string.reader_share_page)
    AppModalDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Text(
                pageLabel,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            // A page link only exists on a server: On My Device has no /book/{id}/page/{n} to point at,
            // so the row would dismiss the sheet and do nothing.
            if (pageUrl != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, pageUrl)
                            }
                            context.startActivity(android.content.Intent.createChooser(intent, shareLabel))
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(shareLabel, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (soloAction != null) {
                val soloLabel = if (soloAction.isSolo) {
                    stringResource(R.string.reader_cancel_solo)
                } else {
                    stringResource(R.string.reader_show_page_solo, soloAction.displayPage)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            soloAction.onToggle()
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        soloLabel,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

/**
 * Disk-cache-only page preload: fetch and store the bytes, but skip the decode and never touch the
 * memory cache. A prefetched full-size bitmap would be rejected by the sized display request
 * ([coil3.request.Precision.EXACT] does not serve a larger cached bitmap to a smaller target), so
 * decoding at prefetch time only burns heap on images that can never be shown.
 */
@OptIn(ExperimentalCoilApi::class)
private fun coil3.ImageLoader.enqueueDiskPreload(context: Context, url: String) {
    enqueue(
        ImageRequest.Builder(context)
            .data(url)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .decoderFactory(BlackholeDecoder.Factory())
            .build(),
    )
}

/** One request in the active enhancement window, including any already-known source geometry. */
private data class EnhancementWindowRequest(
    val url: String,
    val priority: Int,
    val srcWidth: Int,
    val srcHeight: Int,
)

/**
 * Enhancement-aware page preload: runs the full decode path
 * so a page that passes the trigger is enhanced through [ImageEnhancer] at the requested priority
 * ([ImageEnhancer.PRIORITY_PRELOAD] by default) and lands in the EnhancementCache before it is displayed.
 * Pages below the trigger are decoded
 * tiny and discarded — their source bytes stay in Coil's disk cache, which is what the display
 * request will read.
 */
private suspend fun coil3.ImageLoader.enhancedPreload(
    context: Context,
    url: String,
    upscale: UpscaleSettings,
    priority: Int = ImageEnhancer.PRIORITY_PRELOAD,
    srcWidth: Int = 0,
    srcHeight: Int = 0,
) {
    execute(
        ImageRequest.Builder(context)
            .data(url)
            .apply {
                EnhancementDecoder.applyTo(
                    builder = this,
                    config = UpscaleConfig(
                        mode = upscale.mode,
                        denoise = upscale.denoise,
                        autoTriggerScale = upscale.autoTriggerScale,
                        precision = upscale.precision,
                        preprocessingMode = upscale.preprocessingMode,
                    ),
                    pageUrl = url,
                    priority = priority,
                    srcWidth = srcWidth,
                    srcHeight = srcHeight,
                )
            }
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build(),
    )
}
