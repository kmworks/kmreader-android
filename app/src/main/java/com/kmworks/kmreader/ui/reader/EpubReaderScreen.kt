package com.kmworks.kmreader.ui.reader

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.PixelCopy
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import com.kmworks.kmreader.core.settings.AppSettingsStore
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import com.kmworks.kmreader.ui.components.AppModalDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.AdjacentBooksResolver
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.ReaderAdjacentBooks
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.download.DownloadTaskUi
import com.kmworks.kmreader.core.epub.EpubBookPageProgress
import com.kmworks.kmreader.core.epub.EpubBookPages
import com.kmworks.kmreader.core.epub.EpubChapter
import com.kmworks.kmreader.core.epub.EpubFootnote
import com.kmworks.kmreader.core.epub.EpubFootnoteNote
import com.kmworks.kmreader.core.epub.EpubHref
import com.kmworks.kmreader.core.epub.EpubImagePress
import com.kmworks.kmreader.core.epub.EpubImageSaver
import com.kmworks.kmreader.core.epub.EpubImageTarget
import com.kmworks.kmreader.core.epub.EpubJs
import com.kmworks.kmreader.core.epub.EpubJsBridge
import com.kmworks.kmreader.core.epub.EpubLinkDto
import com.kmworks.kmreader.core.epub.LocalEpubContent
import com.kmworks.kmreader.core.epub.EpubPageCountStore
import com.kmworks.kmreader.core.epub.EpubPageInsets
import com.kmworks.kmreader.core.epub.EpubPositionIndex
import com.kmworks.kmreader.core.epub.EpubPositionIndexStore
import com.kmworks.kmreader.core.epub.EpubProgressionDto
import com.kmworks.kmreader.core.epub.EpubRemoteProgressAction
import com.kmworks.kmreader.core.epub.EpubRemoteProgressionResult
import com.kmworks.kmreader.core.epub.EpubRelayoutState
import com.kmworks.kmreader.core.epub.EpubRepository
import com.kmworks.kmreader.core.epub.EpubResource
import com.kmworks.kmreader.core.epub.EpubSearchResult
import com.kmworks.kmreader.core.epub.EpubSearchService
import com.kmworks.kmreader.core.epub.EpubScrollWebView
import com.kmworks.kmreader.core.epub.EpubTextLocation
import com.kmworks.kmreader.core.epub.EpubThemeConfig
import com.kmworks.kmreader.core.epub.EpubWeb
import com.kmworks.kmreader.core.epub.EpubWebViewClient
import com.kmworks.kmreader.core.epub.EpubZip
import com.kmworks.kmreader.core.epub.buildEpubPositionIndex
import com.kmworks.kmreader.core.epub.computeEpubPageInsets
import com.kmworks.kmreader.core.epub.createEpubWebView
import com.kmworks.kmreader.core.epub.epubBandMask
import com.kmworks.kmreader.core.epub.epubPageCountKey
import com.kmworks.kmreader.core.epub.epubPositionIndexKey
import com.kmworks.kmreader.core.epub.modifiedInstantMillisOrNull
import com.kmworks.kmreader.core.epub.resolveEpubBookPages
import com.kmworks.kmreader.core.epub.resolveEpubChapterTitles
import com.kmworks.kmreader.core.epub.resolveEpubRemoteProgressAction
import com.kmworks.kmreader.core.epub.snapEpubChapterFraction
import com.kmworks.kmreader.core.reader.EpubBookmark
import com.kmworks.kmreader.core.reader.EpubBookmarkRepository
import com.kmworks.kmreader.core.reader.EpubBookmarkSse
import com.kmworks.kmreader.core.reader.EpubOverlayItem
import com.kmworks.kmreader.core.download.OfflineLibrary
import com.kmworks.kmreader.core.fonts.FontRepository
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.reading.ProgressSyncService
import com.kmworks.kmreader.core.reading.ReadListReadingService
import com.kmworks.kmreader.core.sse.SseService
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.CustomFont
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/** Query, progressive results and partial-failure state of the EPUB full-book search sheet. */
data class EpubSearchUiState(
    val query: String = "",
    val results: List<EpubSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val hasUnavailableChapters: Boolean = false,
)

/** Cache gate for search. Dismissing it stops the automatic open, never the download itself. */
data class EpubSearchCacheUiState(
    val visible: Boolean = false,
    val awaitingCompletion: Boolean = false,
    val downloadRequested: Boolean = false,
    val task: DownloadTaskUi? = null,
)

/** A newer, restorable server locator waiting for the reader's explicit choice. */
data class EpubRemoteProgressOffer(
    val progression: EpubProgressionDto,
    val chapterIndex: Int,
    val chapterTitle: String,
    val deviceName: String?,
    val modifiedAtMs: Long,
    val totalProgression: Float?,
)

private enum class EpubResumeSyncState { Ready, Checking, Offered }

/** EPUB reader UI state. */
data class EpubUiState(
    val hasSession: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val bookDtoId: String? = null,
    val chapters: List<EpubChapter> = emptyList(),
    val toc: List<EpubLinkDto> = emptyList(),
    val currentChapterIndex: Int = 0,
    val totalProgression: Float = 0f,
    val scrollToFraction: Float? = null,
    /**
     * The reader's page in the whole book ("132 of 1,204"), from the measured chapter page counts
     * plus estimates for the chapters not laid out yet. Null until the first chapter reports pages.
     */
    val bookPageProgress: EpubBookPageProgress? = null,
    /** Books adjacent to this one (read list order, else series); resolved after the first page shows. */
    val adjacent: ReaderAdjacentBooks = ReaderAdjacentBooks(),
    /**
     * The publication's own reading progression from the manifest (`ltr` / `rtl` / `ttb` / `btt` /
     * `auto`), which Komga derives from the series reading direction. Null while loading or when the
     * manifest omits it, so the reader falls back to the global default.
     */
    val readingProgression: String? = null,
    /** Read list this session continues in (names the end page's relation row instead of the series). */
    val readListName: String? = null,
    /** Newer remote progress offered once per open; null while checking, ready or ignored. */
    val remoteProgressOffer: EpubRemoteProgressOffer? = null,
    /** Prevents duplicate accept/ignore actions while the chosen baseline is being persisted. */
    val remoteProgressActionPending: Boolean = false,
)

/**
 * EPUB reader state (mirrors the WebPub manifest route of EpubReaderView):
 * manifest → chapters; positions → chapter weights (cached, fetched off the first-render path);
 * device progression restores immediately, one remote GET offers a newer position, and PUTs are throttled.
 */
@HiltViewModel
class EpubReaderViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val reachability: ServerReachability,
    private val epubRepository: EpubRepository,
    private val progressSyncService: ProgressSyncService,
    private val positionIndexStore: EpubPositionIndexStore,
    private val pageCountStore: EpubPageCountStore,
    private val offlineLibrary: OfflineLibrary,
    /** On My Device's EPUB channel: manifest, resources and progression from the book's own file. */
    private val localEpub: LocalEpubContent,
    private val downloadRepository: DownloadRepository,
    private val fontRepository: FontRepository,
    private val bookmarkRepository: EpubBookmarkRepository,
    private val sseService: SseService,
    private val appSettings: AppSettingsStore,
    @ApplicationContext private val context: Context,
    private val actionRepository: ActionRepository,
    private val adjacentBooksResolver: AdjacentBooksResolver,
    private val readListReadingService: ReadListReadingService,
    /** Holds list refreshes while the reader is open, then posts one reload on close (mirrors iOS). */
    private val contentChangeBus: ContentChangeBus,
    /** Application scope: the exit flush must survive this view model being cleared with the page. */
    private val appScope: CoroutineScope,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        // Optimistic until load resolves the session: the startup activeSession placeholder is
        // SignedOut, which would flash the connection-required screen on every cold restore before
        // awaitContentSession answers. loading starts true so the first frame shows the loading
        // state instead of an empty reader shell; load() publishes hasSession=false when signed out.
        EpubUiState(hasSession = true, loading = true),
    )
    val uiState: StateFlow<EpubUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    // Local positions keep being saved while a remote check/offer holds only their upload.
    private var resumeSyncState = EpubResumeSyncState.Ready
    private var resumeBaseline: EpubProgressionDto? = null
    private var progressionCheckJob: Job? = null

    /** Font families downloaded locally (data source for the font picker in the settings sheet). */
    private val _downloadedFamilies = MutableStateFlow<Set<String>>(emptySet())
    val downloadedFamilies: StateFlow<Set<String>> = _downloadedFamilies.asStateFlow()

    /** Bookmarks of the open book, in reading order (the store is keyed by book DTO id). */
    private val _bookmarks = MutableStateFlow<List<EpubBookmark>>(emptyList())
    val bookmarks: StateFlow<List<EpubBookmark>> = _bookmarks.asStateFlow()
    private var bookmarkJob: Job? = null
    private var bookmarkSseJob: Job? = null
    private var bookmarkSyncJob: Job? = null
    private var bookmarkNamespace: String? = null

    private val _searchState = MutableStateFlow(EpubSearchUiState())
    val searchState: StateFlow<EpubSearchUiState> = _searchState.asStateFlow()

    private val _searchCacheState = MutableStateFlow(EpubSearchCacheUiState())
    val searchCacheState: StateFlow<EpubSearchCacheUiState> = _searchCacheState.asStateFlow()

    private val _showSearch = MutableStateFlow(false)
    val showSearch: StateFlow<Boolean> = _showSearch.asStateFlow()
    private var searchJob: Job? = null
    private val searchGeneration = AtomicLong(0)
    private val searchMutex = Mutex()
    private var searchService: EpubSearchService? = null
    private var searchServiceBookId: String? = null

    /**
     * Return stack of explicit jumps (progress slider, table of contents, bookmark, in-book link);
     * ordinary page turns never enter it and three of them expire it. See [EpubPositionHistory].
     */
    private val _positionStack = MutableStateFlow<List<EpubReaderPosition>>(emptyList())
    val positionStack: StateFlow<List<EpubReaderPosition>> = _positionStack.asStateFlow()
    private var pageTurnsSinceJump = 0

    /** App-wide theme mode ("system"/"light"/"dark"): the reader theme follows the APP theme,
     *  not the raw system dark flag (mirrors MainActivity's theme resolution). */
    val themeMode: StateFlow<String> = appSettings.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettingsStore.THEME_SYSTEM)

    private var bookDtoId: String? = null
    private var loadedBookId: Int = -1
    /** Owning instance of the open book and all of its cached/queued reading state. */
    private var readingProgressNamespace: String? = null

    /** Read list the current book was opened from; kept so the end page can retry the sibling lookup. */
    private var sessionReadListStableId: Int? = null
    /**
     * Positions of the open book, compacted to per-chapter weights + sorted progressions. Fetched off
     * the first-render path and cached: a long novel's list is megabytes (2.5 MB / 15,865 entries for
     * an 8,431-page book), so it must neither block the first chapter nor be re-downloaded per open.
     */
    private var positionIndex: EpubPositionIndex? = null
    private var equalWeight: Float = 1f
    private var currentChapterFraction: Float = 0f
    private var reportJob: Job? = null
    private val reportDeduplicator = EpubProgressReportDeduplicator()

    /**
     * Measured page counts of the chapters this device has laid out (href → pages). The rest of the
     * book contributes estimates, so the whole-book page number exists before the reader has visited
     * every chapter; [resolvedBookPages] is the memoized mix of the two.
     */
    private var measuredPageCounts: Map<String, Int> = emptyMap()
    private var resolvedBookPages: EpubBookPages? = null
    /**
     * Layout signature the counts were measured under (font size, margins, viewport…). Page counts
     * belong to a layout: a cached count from a different one would print a wrong "page X of Y", so
     * the cache key includes this and a change simply re-measures.
     */
    private var pageCountLayout: String? = null
    /** 0-based page inside the current chapter, and whether the current flow style reports pages. */
    private var currentChapterPage: Int = 0
    private var pagedFlow: Boolean = true
    private var pageCountJob: Job? = null

    // Progress reporting gate (mirrors ReaderProgressRecordingGate in the original
    // EpubReaderViewModel): an unread book reports only after moving more than 3 pages, a book
    // already in progress reports after 1 page; completion / already recorded always passes.
    private var sessionStartTotalProgression: Float? = null
    private var estimatedTotalPages: Int = 0
    private var wasInProgress: Boolean = false
    private var hasRecorded: Boolean = false

    /** Threshold for "record progress only after turning N pages" (setting; mirrors the original AppConfig.progressRecordingThreshold). */
    @Volatile
    private var progressThreshold: Int = ReaderProgressRecordingGate.THRESHOLD

    init {
        // An EPUB reader is a reading session too: hold list refreshes while it is open and release them on
        // close, the same deferral the comic reader applies (see ContentChangeBus.readerOpened).
        contentChangeBus.readerOpened()
        viewModelScope.coroutineContext[Job]?.invokeOnCompletion {
            contentChangeBus.readerClosed()
            // A local book's file is resolved once per open; drop it so the next open re-resolves the
            // source (a linked document can have been rescanned or forgotten in between).
            bookDtoId?.takeIf { LocalIds.isBook(it) }?.let(localEpub::release)
        }
        viewModelScope.launch {
            appSettings.progressRecordingThreshold.collect { progressThreshold = it }
        }
        viewModelScope.launch {
            downloadRepository.downloads.collect { tasks ->
                val dtoId = bookDtoId
                val task = tasks.firstOrNull { it.bookDtoId == dtoId }
                val requestSettled = task?.status == DownloadTaskUi.Status.Paused ||
                    task?.status == DownloadTaskUi.Status.Failed
                _searchCacheState.value = _searchCacheState.value.copy(
                    task = task,
                    downloadRequested = if (requestSettled) false else _searchCacheState.value.downloadRequested,
                )
                val awaiting = _searchCacheState.value.awaitingCompletion
                if (dtoId != null && awaiting) {
                    // A successful WorkInfo leaves the queue, so completion is confirmed from the
                    // actual archive + metadata rather than from the disappearance of its row.
                    val cached = withContext(Dispatchers.IO) { offlineLibrary.epubFile(dtoId) != null }
                    if (cached && bookDtoId == dtoId && _searchCacheState.value.awaitingCompletion) {
                        openSearchPanel()
                    }
                }
            }
        }
    }

    /** Incognito reading: skips progress reporting. */
    var incognito: Boolean = false

    private val deviceId: String = "kmreader-android"
    private val deviceName: String = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

    /** Opens search only when the whole EPUB is cached; otherwise offers the existing download flow. */
    fun requestSearch() {
        viewModelScope.launch {
            val dtoId = bookDtoId ?: return@launch
            val cached = withContext(Dispatchers.IO) { epubFileFor(dtoId) != null }
            if (cached) {
                openSearchPanel()
                return@launch
            }
            searchService = null
            searchServiceBookId = null
            val task = downloadRepository.downloads.first().firstOrNull { it.bookDtoId == dtoId }
            _searchCacheState.value = EpubSearchCacheUiState(
                visible = true,
                awaitingCompletion = true,
                task = task,
            )
            // An already-running task still satisfies the request: it will open the panel when done.
        }
    }

    private fun openSearchPanel() {
        _searchCacheState.value = _searchCacheState.value.copy(
            visible = false,
            awaitingCompletion = false,
            downloadRequested = false,
        )
        _showSearch.value = true
        restartSearch()
    }

    fun dismissSearch() {
        searchJob?.cancel()
        searchJob = null
        searchGeneration.incrementAndGet()
        _searchState.value = _searchState.value.copy(isSearching = false)
        _showSearch.value = false
    }

    /** Hides the prompt and opts out of auto-open; an enqueued download deliberately continues. */
    fun dismissSearchCachePrompt() {
        _searchCacheState.value = _searchCacheState.value.copy(
            visible = false,
            awaitingCompletion = false,
            downloadRequested = false,
        )
    }

    /** Enqueue once, or continue/retry the existing task without replacing an active download. */
    fun cacheBookForSearch(book: Book) {
        val dtoId = bookDtoId ?: return
        val task = _searchCacheState.value.task
        _searchCacheState.value = _searchCacheState.value.copy(
            visible = true,
            awaitingCompletion = true,
            downloadRequested = true,
        )
        when (task?.status) {
            DownloadTaskUi.Status.Downloading, DownloadTaskUi.Status.Queued -> Unit
            DownloadTaskUi.Status.Paused -> viewModelScope.launch { downloadRepository.resumeBook(dtoId) }
            DownloadTaskUi.Status.Failed -> downloadRepository.retryBook(dtoId)
            null -> downloadRepository.enqueueBook(
                bookDtoId = dtoId,
                title = book.title,
                pageCount = book.pageCount,
                mediaType = book.mediaType,
                epubDivinaCompatible = book.epubDivinaCompatible,
                seriesDtoId = book.seriesDtoId,
            )
        }
    }

    fun onSearchQueryChange(value: String) {
        searchJob?.cancel()
        searchJob = null
        val generation = searchGeneration.incrementAndGet()
        _searchState.value = EpubSearchUiState(
            query = value,
            isSearching = value.isNotBlank(),
        )
        if (value.isBlank()) return
        searchJob = viewModelScope.launch {
            delay(250)
            performSearch(value, generation)
        }
    }

    private fun restartSearch() {
        val query = _searchState.value.query
        if (query.isNotBlank()) onSearchQueryChange(query)
    }

    /**
     * The EPUB file this reader can open: the local book's own file, or the downloaded copy of a
     * server book. Null means the book is not on the device, which is the search/download gate.
     */
    private suspend fun epubFileFor(dtoId: String): File? =
        if (LocalIds.isBook(dtoId)) {
            localEpub.prepare(dtoId)
        } else {
            offlineLibrary.epubFile(dtoId)
        }

    /** True when this book's owning instance is the one the current API client talks to. */
    private fun canUseActiveServer(dtoId: String): Boolean =
        LocalIds.isBook(dtoId) || sessionManager.clients.value?.cacheNamespace == readingProgressNamespace

    /** Background refreshes pause during a known outage; visible/user-requested loads may still retry. */
    private fun canAttemptBackgroundRequest(dtoId: String): Boolean =
        canUseActiveServer(dtoId) && !reachability.offline.value

    /** Derived EPUB caches are instance-scoped too; a raw DTO id is not globally unique. */
    private fun derivedCacheBookId(dtoId: String): String = "${readingProgressNamespace.orEmpty()}:$dtoId"

    private suspend fun performSearch(query: String, generation: Long) {
        val dtoId = bookDtoId ?: return
        val chapters = _uiState.value.chapters
        val epub = withContext(Dispatchers.IO) { epubFileFor(dtoId) }
        if (epub == null) {
            // The download can be removed while the panel is open; restore the same cache gate and
            // drop text from the old archive before a replacement download arrives.
            searchService = null
            searchServiceBookId = null
            _showSearch.value = false
            _searchState.value = _searchState.value.copy(isSearching = false)
            _searchCacheState.value = _searchCacheState.value.copy(
                visible = true,
                awaitingCompletion = false,
                downloadRequested = false,
            )
            return
        }
        val service = searchService?.takeIf { searchServiceBookId == dtoId }
            ?: EpubSearchService { href -> EpubZip.resource(epub, href)?.data }.also {
                searchService = it
                searchServiceBookId = dtoId
            }
        val pending = mutableListOf<EpubSearchResult>()
        var lastUpdate = System.currentTimeMillis()
        try {
            for (chapter in chapters) {
                coroutineContext.ensureActive()
                try {
                    pending += withContext(Dispatchers.IO) {
                        // A cancelled ZIP parse can finish after the next query has started. Serialize
                        // access to the memoized chapter texts without blocking the main thread.
                        searchMutex.withLock {
                            service.search(chapter, query) { generation != searchGeneration.get() }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (generation != searchGeneration.get()) return
                    _searchState.value = _searchState.value.copy(hasUnavailableChapters = true)
                    AppLog.e("EpubSearch", "chapter ${chapter.index} failed: ${chapter.href}", error)
                }
                if (generation != searchGeneration.get()) return
                if (pending.isNotEmpty() && System.currentTimeMillis() - lastUpdate >= 100) {
                    _searchState.value = _searchState.value.copy(results = _searchState.value.results + pending)
                    pending.clear()
                    lastUpdate = System.currentTimeMillis()
                }
            }
            if (generation == searchGeneration.get() && pending.isNotEmpty()) {
                _searchState.value = _searchState.value.copy(results = _searchState.value.results + pending)
            }
        } finally {
            if (generation == searchGeneration.get()) {
                _searchState.value = _searchState.value.copy(isSearching = false)
                searchJob = null
            }
        }
    }

    /**
     * Loads the manifest, positions and the saved progression.
     *
     * [readListStableId] is the read list the book was opened from, so the session continues in its
     * order; [startAtEnd] opens the last chapter at its bottom (explicit end-of-book entries — the
     * backward seam resumes the previous book's own progress instead).
     */
    fun load(
        book: Book,
        readListStableId: Int? = null,
        startAtEnd: Boolean = false,
        knownDtoId: String? = null,
    ) {
        if (loadedBookId == book.id) return
        loadedBookId = book.id
        progressionCheckJob?.cancel()
        progressionCheckJob = null
        resumeSyncState = EpubResumeSyncState.Ready
        resumeBaseline = null
        readingProgressNamespace = null
        sessionReadListStableId = readListStableId
        _uiState.value = _uiState.value.copy(
            loading = true,
            error = null,
            remoteProgressOffer = null,
            remoteProgressActionPending = false,
        )
        viewModelScope.launch {
            // Restored route after process death: the in-memory stable-id registry is gone, so
            // claim the saved stable id (evicting any colliding DTO) and register the mapping the
            // route carried. The saved id wins over a mapping some other DTO may have taken.
            val dtoId = knownDtoId?.also { dto ->
                if (DetailIdRegistry.bookDtoId(book.id) != dto) {
                    StableIds.claimBook(book.id, dto)
                    DetailIdRegistry.registerBook(book.id, dto)
                }
            } ?: DetailIdRegistry.bookDtoId(book.id)
            if (dtoId == null) {
                _uiState.value = _uiState.value.copy(
                    hasSession = true,
                    loading = false,
                    error = context.getString(R.string.epub_error_locate_book),
                )
                return@launch
            }
            bookDtoId = dtoId
            // Cold restore: wait for a signed-in session whose client exists (Local at once) before
            // reading the manifest, otherwise an empty repository answer is shown as a load error.
            // No early activeSession snapshot: it can still be SignedOut while the saved config is
            // loading, and hasSession must be published only once this wait resolves. A persisted
            // SignedOut or the other instance kind terminates the wait with the connection-required
            // exit instead of hanging forever.
            if (!sessionManager.awaitContentSession(forLocalBook = LocalIds.isBook(dtoId))) {
                _uiState.value = _uiState.value.copy(hasSession = false, loading = false)
                return@launch
            }
            _uiState.value = _uiState.value.copy(hasSession = true)
            refreshFonts()
            // Search text, query jobs and pending auto-open all belong to the previously open book.
            searchJob?.cancel()
            searchJob = null
            searchGeneration.incrementAndGet()
            searchService = null
            searchServiceBookId = null
            _searchState.value = EpubSearchUiState()
            _searchCacheState.value = EpubSearchCacheUiState()
            _showSearch.value = false
            // Page counts and the return stack belong to one book: a sibling opened in the same
            // reader session must inherit neither.
            measuredPageCounts = emptyMap()
            resolvedBookPages = null
            currentChapterPage = 0
            _positionStack.value = emptyList()
            pageTurnsSinceJump = 0
            // Bookmarks follow the book DTO id and the server account: the same DTO id can exist on
            // two instances, and kmrs stores bookmarks per user. Local rows remain the immediate
            // source; the remote list replaces them only after queued writes have been replayed.
            bookmarkJob?.cancel()
            bookmarkSseJob?.cancel()
            bookmarkSyncJob?.cancel()
            val activeNamespace = sessionManager.activeSession.value.cacheNamespace
            val ownerNamespace = offlineLibrary.ownerNamespace(dtoId)
            // Offline first in execution order, not merely as a fallback: a downloaded EPUB already
            // carries its manifest, so waiting for the network to fail before reading it kept the
            // reader on loading for the full timeout. A local book has no server at all and its
            // repository manifest is likewise rebuilt directly from the file.
            val cachedManifest = offlineLibrary.epubManifest(dtoId)
            val manifest = cachedManifest ?: runCatching { epubRepository.manifest(dtoId) }.getOrNull()
            val order = manifest?.readingOrder.orEmpty()
                .filter { !it.href.isNullOrBlank() }
            if (order.isEmpty()) {
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = context.getString(R.string.epub_error_load_toc),
                )
                return@launch
            }
            // Only a readable EPUB manifest proves that this download backs the open book. Applying
            // an owner from another format or a partial directory could otherwise redirect an online
            // book with the same DTO id to the wrong account's progress and bookmarks.
            val namespace = if (cachedManifest != null && ownerNamespace.isNotBlank()) {
                ownerNamespace
            } else {
                activeNamespace
            }
            readingProgressNamespace = namespace
            bookmarkNamespace = namespace
            if (namespace == null) {
                _bookmarks.value = emptyList()
            } else {
                bookmarkJob = viewModelScope.launch {
                    bookmarkRepository.bookmarks(namespace, dtoId).collect { _bookmarks.value = it }
                }
            }
            val titles = resolveEpubChapterTitles(
                order = order,
                toc = manifest?.toc.orEmpty(),
                fallback = { index -> context.getString(R.string.epub_chapter_fallback, index + 1) },
            )
            val chapters = order.mapIndexed { index, link ->
                EpubChapter(
                    index = index,
                    // Canonical path; resource URLs and progression hrefs are compared through it.
                    href = EpubHref.normalize(link.href.orEmpty()),
                    title = titles[index],
                )
            }
            equalWeight = 1f / chapters.size
            // Positions only refine the whole-book percentage and the reported locator — they never
            // affect the layout, so the first chapter must not wait for them. A cache hit answers
            // off the main thread in microseconds; a miss is fetched below, after the page is up.
            val positionKey = epubPositionIndexKey(chapters, book.pageCount)
            positionIndex = positionIndexStore.cached(derivedCacheBookId(dtoId), positionKey)
            estimatedTotalPages = positionIndex?.total ?: 0

            // Paint the device position first. The server is checked separately and can never replace
            // this baseline before its modified stamp and chapter mapping have been evaluated.
            val saved = epubRepository.localProgression(dtoId, readingProgressNamespace)
            resumeBaseline = saved
            wasInProgress = saved != null
            sessionStartTotalProgression = null
            hasRecorded = false
            reportDeduplicator.reset()
            var startIndex = 0
            var startFraction: Float? = null
            if (saved != null) {
                val index = chapters.indexOfFirst { EpubHref.matches(it.href, saved.locator.href) }
                if (index >= 0) {
                    startIndex = index
                    startFraction = saved.locator.locations?.progression
                }
            }
            // Explicit end-of-book entry: open the book on its last page instead of its saved position
            if (startAtEnd) {
                startIndex = chapters.lastIndex
                startFraction = 1f
            }
            currentChapterFraction = startFraction ?: 0f
            _uiState.value = _uiState.value.copy(
                loading = false,
                bookDtoId = dtoId,
                chapters = chapters,
                toc = manifest?.toc.orEmpty(),
                currentChapterIndex = startIndex,
                scrollToFraction = startFraction,
                totalProgression = totalFor(chapters, startIndex, startFraction ?: 0f),
                // The previous book's page number must not survive into this one
                bookPageProgress = null,
                readingProgression = manifest?.metadata?.readingProgression,
                remoteProgressOffer = null,
                remoteProgressActionPending = false,
            )

            if (!LocalIds.isBook(dtoId) && !startAtEnd && canAttemptBackgroundRequest(dtoId)) {
                resumeSyncState = EpubResumeSyncState.Checking
                checkRemoteProgression(dtoId, chapters, startIndex, startFraction ?: 0f)
            }
            resolveAdjacent(dtoId, readListStableId)
            startBookmarkSync(dtoId, chapters)
            // Cached page counts first: they feed the whole-book page total for chapters this
            // session has not laid out yet, which is the only way that number is right from the
            // first page rather than after walking the book.
            loadPageCounts(dtoId, chapters)
            if (positionIndex == null) {
                loadPositionIndex(dtoId, positionKey)
            }
        }
    }

    /** One remote check per open, matching the post-PR-1406 iOS resume rule. */
    private fun checkRemoteProgression(
        dtoId: String,
        chapters: List<EpubChapter>,
        initialIndex: Int,
        initialFraction: Float,
    ) {
        progressionCheckJob?.cancel()
        progressionCheckJob = viewModelScope.launch {
            val result = epubRepository.fetchRemoteProgression(dtoId, readingProgressNamespace)
            val state = _uiState.value
            if (state.bookDtoId != dtoId || state.chapters != chapters || !canUseActiveServer(dtoId)) {
                return@launch
            }
            when (result) {
                is EpubRemoteProgressionResult.Available -> {
                    val remote = result.progression
                    when (resolveEpubRemoteProgressAction(resumeBaseline, remote, chapters)) {
                        EpubRemoteProgressAction.RESTORE -> {
                            // Automatic restoration is only safe while the reader is still at the
                            // initial, previously empty position; a late answer never pulls a page back.
                            if (!isAtInitialPosition(dtoId, initialIndex, initialFraction)) {
                                finishRemoteProgressCheck(dtoId)
                                return@launch
                            }
                            epubRepository.mirrorRemoteProgression(
                                dtoId,
                                remote,
                                readingProgressNamespace,
                                discardPending = false,
                            )
                            if (!isAtInitialPosition(dtoId, initialIndex, initialFraction)) {
                                finishRemoteProgressCheck(dtoId)
                                return@launch
                            }
                            applyRemotePosition(dtoId, remote)
                        }

                        EpubRemoteProgressAction.OFFER -> {
                            val chapterIndex = chapters.indexOfFirst {
                                EpubHref.matches(it.href, remote.locator.href)
                            }
                            val modifiedAt = remote.modifiedInstantMillisOrNull()
                            if (chapterIndex >= 0 && modifiedAt != null) {
                                val chapterFraction = remote.locator.locations?.progression
                                resumeSyncState = EpubResumeSyncState.Offered
                                _uiState.value = state.copy(
                                    remoteProgressOffer = EpubRemoteProgressOffer(
                                        progression = remote,
                                        chapterIndex = chapterIndex,
                                        chapterTitle = chapters[chapterIndex].title,
                                        deviceName = remote.device.name.trim().ifEmpty { null },
                                        modifiedAtMs = modifiedAt,
                                        totalProgression = remote.locator.locations?.totalProgression
                                            ?: if (positionIndex != null) {
                                                totalFor(chapters, chapterIndex, chapterFraction ?: 0f)
                                            } else {
                                                null
                                            },
                                    ),
                                    remoteProgressActionPending = false,
                                )
                                return@launch
                            }
                        }

                        EpubRemoteProgressAction.IGNORE -> Unit
                    }
                }

                EpubRemoteProgressionResult.Failed -> {
                    // Automatic offline mode already exposes its own global indicator.
                    if (!reachability.offline.value) {
                        _messages.tryEmit(R.string.epub_remote_progress_check_failed)
                    }
                }

                EpubRemoteProgressionResult.Missing -> Unit
            }
            finishRemoteProgressCheck(dtoId)
        }
    }

    private fun isAtInitialPosition(dtoId: String, index: Int, fraction: Float): Boolean {
        val state = _uiState.value
        return state.bookDtoId == dtoId && state.currentChapterIndex == index &&
            abs(currentChapterFraction - fraction) < 0.000_001f
    }

    private suspend fun finishRemoteProgressCheck(dtoId: String) {
        if (_uiState.value.bookDtoId != dtoId) return
        resumeSyncState = EpubResumeSyncState.Ready
        val namespace = readingProgressNamespace ?: return
        progressSyncService.syncPendingBook(namespace, dtoId)
    }

    private fun applyRemotePosition(dtoId: String, progression: EpubProgressionDto) {
        val state = _uiState.value
        if (state.bookDtoId != dtoId) return
        val index = state.chapters.indexOfFirst { EpubHref.matches(it.href, progression.locator.href) }
        if (index < 0) return
        val fraction = progression.locator.locations?.progression ?: 0f
        resumeBaseline = progression
        currentChapterFraction = fraction
        currentChapterPage = 0
        sessionStartTotalProgression = null
        wasInProgress = true
        hasRecorded = false
        reportDeduplicator.reset()
        _uiState.value = state.copy(
            currentChapterIndex = index,
            scrollToFraction = fraction,
            totalProgression = totalFor(state.chapters, index, fraction),
            bookPageProgress = null,
            remoteProgressOffer = null,
            remoteProgressActionPending = false,
        )
    }

    fun acceptRemoteProgression() {
        val offer = _uiState.value.remoteProgressOffer ?: return
        val dtoId = bookDtoId ?: return
        if (resumeSyncState != EpubResumeSyncState.Offered) return
        resumeSyncState = EpubResumeSyncState.Checking
        _uiState.value = _uiState.value.copy(remoteProgressActionPending = true)
        viewModelScope.launch {
            // The accepted server locator replaces any held device upload; otherwise the ignored local
            // intent would be replayed later and undo the user's explicit choice.
            epubRepository.mirrorRemoteProgression(
                dtoId,
                offer.progression,
                readingProgressNamespace,
                discardPending = true,
            )
            if (_uiState.value.bookDtoId != dtoId) return@launch
            resumeSyncState = EpubResumeSyncState.Ready
            applyRemotePosition(dtoId, offer.progression)
        }
    }

    fun ignoreRemoteProgression() {
        if (_uiState.value.remoteProgressOffer == null ||
            resumeSyncState != EpubResumeSyncState.Offered
        ) {
            return
        }
        resumeSyncState = EpubResumeSyncState.Ready
        _uiState.value = _uiState.value.copy(
            remoteProgressOffer = null,
            remoteProgressActionPending = false,
        )
        // Ignoring a newer server locator is an explicit choice of the current device position. Give
        // that choice a fresh modified stamp so the server does not reject it as a stale write.
        reportDeduplicator.reset()
        doReport(force = true)
    }

    /**
     * Reads the cached page counts of [chapters] for the current layout. A miss (first open, new
     * layout, re-imported book) is silent — the estimates stand in until the chapters are measured.
     */
    private fun loadPageCounts(dtoId: String, chapters: List<EpubChapter>) {
        val layout = pageCountLayout ?: return
        val key = epubPageCountKey(chapters, layout)
        pageCountJob?.cancel()
        pageCountJob = viewModelScope.launch {
            val cached = pageCountStore.cached(derivedCacheBookId(dtoId), key) ?: return@launch
            if (_uiState.value.bookDtoId != dtoId || _uiState.value.chapters.isEmpty()) return@launch
            val known = cached.filterKeys { href -> chapters.any { it.href == href } }
            if (known.isEmpty()) return@launch
            // Merge, cache first: a chapter measured while the read was in flight must win over the
            // count cached for the same layout.
            measuredPageCounts = known + measuredPageCounts
            resolvedBookPages = null
            refreshBookProgress()
        }
    }

    /**
     * Tells the view model which layout the reader is paginating with, so the page-count cache can
     * be keyed to it: the same chapter has a different page count at a different font size, and a
     * stale total would simply be a wrong number on screen. The UI computes the signature from the
     * injected theme config, which the view model never sees.
     */
    fun attachPageCountLayout(layout: String) {
        if (layout == pageCountLayout) return
        pageCountLayout = layout
        // Counts measured under the previous layout stay in memory for nothing; drop them and let
        // the chapters re-measure (the JS re-runs its measure pass when the theme is applied).
        measuredPageCounts = emptyMap()
        resolvedBookPages = null
        val state = _uiState.value
        val dtoId = state.bookDtoId
        if (dtoId != null && state.chapters.isNotEmpty()) loadPageCounts(dtoId, state.chapters)
        refreshBookProgress()
    }

    /**
     * Fetches the positions list after the first page is already on screen, then applies it: weights
     * for the whole-book percentage, progressions for snapping the reported locator. A failure is
     * silent — the reader keeps the equal-weight approximation and an unsnapped report.
     */
    private fun loadPositionIndex(dtoId: String, key: String) {
        if (!canAttemptBackgroundRequest(dtoId)) return
        viewModelScope.launch {
            if (!canAttemptBackgroundRequest(dtoId)) return@launch
            val positions = epubRepository.positions(dtoId) ?: return@launch
            if (!canAttemptBackgroundRequest(dtoId)) return@launch
            if (_uiState.value.bookDtoId != dtoId || _uiState.value.chapters.isEmpty()) return@launch
            val index = buildEpubPositionIndex(positions)
            if (index.total <= 0) return@launch
            positionIndexStore.remember(derivedCacheBookId(dtoId), key, index)
            positionIndex = index
            estimatedTotalPages = index.total
            // The per-chapter estimates are derived from these counts, so the memoized mix is stale.
            resolvedBookPages = null
            // Weights change the whole-book percentage without the reader moving, so the recording
            // gate's baseline has to move with them: otherwise refitting from equal weights to the
            // real ones looks like a large jump and records a book that was only just opened.
            val state = _uiState.value
            val rebased = totalFor(state.chapters, state.currentChapterIndex, currentChapterFraction)
            if (sessionStartTotalProgression != null) sessionStartTotalProgression = rebased
            _uiState.value = state.copy(totalProgression = rebased)
            refreshBookProgress()
        }
    }

    /**
     * Resolves the read list the book belongs to (recording it, so the next open lands in the same
     * continuation junction) and then the neighbouring books, without delaying the first page.
     */
    private suspend fun resolveAdjacent(dtoId: String, readListStableId: Int?) {
        if (!canUseActiveServer(dtoId)) {
            if (_uiState.value.bookDtoId == dtoId) {
                _uiState.value = _uiState.value.copy(adjacent = ReaderAdjacentBooks(loaded = true))
            }
            return
        }
        if (!canAttemptBackgroundRequest(dtoId)) {
            if (_uiState.value.bookDtoId == dtoId) {
                _uiState.value = _uiState.value.copy(adjacent = ReaderAdjacentBooks(failed = true))
            }
            return
        }
        val context = runCatching {
            adjacentBooksResolver.readListContext(dtoId, readListStableId)
        }.getOrNull()
        if (context != null) {
            runCatching { readListReadingService.record(context.readListId, dtoId) }
        }
        val adjacent = adjacentBooksResolver.resolve(dtoId, context?.readListId)
        // A different book was opened while the lookup was in flight
        if (_uiState.value.bookDtoId != dtoId) return
        _uiState.value = _uiState.value.copy(adjacent = adjacent, readListName = context?.name)
    }

    /** Retries the sibling lookup after it failed (the end page offers this when the device was offline). */
    fun retryAdjacent() {
        val dtoId = _uiState.value.bookDtoId ?: return
        _uiState.value = _uiState.value.copy(adjacent = ReaderAdjacentBooks())
        viewModelScope.launch { resolveAdjacent(dtoId, sessionReadListStableId) }
    }

    /**
     * Scroll-metrics callback from the JS bridge: updates the in-chapter and whole-book fractions,
     * then reports throttled (mirrors the original updateThrottleInterval=2s).
     *
     * [paged] is the flow style of the layout that reported: scrolled chapters have no page of
     * their own, so the whole-book page number is derived from the fraction instead.
     */
    fun onMetrics(chapterFraction: Float, paged: Boolean = true) {
        val state = _uiState.value
        if (state.chapters.isEmpty()) return
        pagedFlow = paged
        currentChapterFraction = chapterFraction.coerceIn(0f, 1f)
        val total = totalFor(state.chapters, state.currentChapterIndex, currentChapterFraction)
        if (sessionStartTotalProgression == null) {
            sessionStartTotalProgression = total
        }
        _uiState.value = state.copy(totalProgression = total)
        refreshBookProgress()
        scheduleReport()
    }

    /**
     * Page-measure callback from the JS bridge: the chapter's page count and the page on screen.
     *
     * The count is remembered per chapter (and cached) so the whole-book total stays exact for
     * every chapter this device has laid out; the page feeds the whole-book page number. Scrolled
     * mode reports 1/0 for every chapter and is ignored — a "page count" of 1 there would claim a
     * 400-page book has 80 pages.
     */
    fun onChapterPagination(chapterIndex: Int, pageCount: Int, currentPage: Int, paged: Boolean) {
        val state = _uiState.value
        val chapter = state.chapters.getOrNull(chapterIndex) ?: return
        pagedFlow = paged
        currentChapterPage = currentPage
        if (paged && pageCount > 0 && measuredPageCounts[chapter.href] != pageCount) {
            measuredPageCounts = measuredPageCounts + (chapter.href to pageCount)
            resolvedBookPages = null
            persistPageCounts()
        }
        refreshBookProgress()
    }

    /** Writes the measured counts for the current book/layout (fire and forget; cache only). */
    private fun persistPageCounts() {
        val dtoId = bookDtoId ?: return
        val layout = pageCountLayout ?: return
        val chapters = _uiState.value.chapters
        if (chapters.isEmpty() || measuredPageCounts.isEmpty()) return
        val key = epubPageCountKey(chapters, layout)
        val counts = measuredPageCounts
        viewModelScope.launch { pageCountStore.remember(derivedCacheBookId(dtoId), key, counts) }
    }

    /**
     * Recomputes the whole-book page position from the memoized page counts and the reader's place
     * in the current chapter. No-op while the book has no chapters; the page number needs both ends.
     */
    private fun refreshBookProgress() {
        val state = _uiState.value
        if (state.chapters.isEmpty()) return
        val pages = resolvedBookPages
            ?: resolveEpubBookPages(state.chapters, measuredPageCounts, positionIndex)
                .also { resolvedBookPages = it }
        val current = if (pagedFlow) {
            pages.pageAt(state.currentChapterIndex, currentChapterPage)
        } else {
            pages.pageAt(state.currentChapterIndex, currentChapterFraction)
        }
        val progress = current?.let { EpubBookPageProgress(it, pages.totalPages) }
        if (progress != null && progress != state.bookPageProgress) {
            _uiState.value = state.copy(bookPageProgress = progress)
        }
    }

    /**
     * Remembers the current position as the place an explicit jump started from, so the reader can
     * come back to it (see [EpubPositionHistory]). Callers are the jump affordances only: page
     * turns and chapter seams must never push, or "return" would just undo a page turn.
     */
    fun recordPositionForReturn() {
        val state = _uiState.value
        val chapter = state.chapters.getOrNull(state.currentChapterIndex) ?: return
        _positionStack.value = EpubPositionHistory.push(
            _positionStack.value,
            EpubReaderPosition(
                chapterIndex = state.currentChapterIndex,
                chapterFraction = currentChapterFraction,
                chapterTitle = chapter.title,
            ),
        )
        pageTurnsSinceJump = 0
    }

    /**
     * Counts an ordinary page step or chapter seam after a jump. Explicit-jump restoration and
     * relayout callbacks never call this, so only the reader's own page turns expire the return.
     */
    fun onPageTurn() {
        val (stack, pageTurns) = EpubPositionHistory.afterPageTurn(
            _positionStack.value,
            pageTurnsSinceJump,
        )
        _positionStack.value = stack
        pageTurnsSinceJump = pageTurns
    }

    /**
     * Returns to where the most recent explicit jump started: pops the stack and moves there. The
     * target is handed back because a jump inside the CURRENT chapter cannot go through
     * [selectChapter] (that never reloads a chapter); the caller scrolls the live page instead.
     * Null when the stack is empty or its entry no longer resolves.
     */
    fun returnToPreviousPosition(): EpubReaderPosition? {
        val (stack, target) = EpubPositionHistory.pop(_positionStack.value)
        _positionStack.value = stack
        pageTurnsSinceJump = 0
        if (target == null) return null
        val state = _uiState.value
        if (target.chapterIndex !in state.chapters.indices) return null
        flushReport()
        if (target.chapterIndex != state.currentChapterIndex) {
            selectChapter(target.chapterIndex, target.chapterFraction)
        }
        return target
    }

    /** Jump to a chapter (table of contents, bookmark, in-book link); the origin is recorded. */
    fun goToChapter(index: Int) {
        val state = _uiState.value
        if (index !in state.chapters.indices) return
        // Nothing moves when the target chapter is already on screen (selectChapter never reloads
        // it), so there is no origin to come back to — the UI records the in-chapter anchor jumps
        // itself, where the page really does travel.
        if (index != state.currentChapterIndex) recordPositionForReturn()
        flushReport()
        selectChapter(index, null)
    }

    /**
     * Advance one chapter, landing on its start. False when already on the last chapter — the
     * caller then opens the end page instead (mirrors the iOS goToNextPage chapter seam).
     */
    fun nextChapter(): Boolean {
        val state = _uiState.value
        if (state.currentChapterIndex >= state.chapters.lastIndex) return false
        flushReport()
        selectChapter(state.currentChapterIndex + 1, 0f)
        onPageTurn()
        return true
    }

    /**
     * Back one chapter, landing on its last page: fraction 1 is the sentinel for "the target
     * chapter's end" (mirrors the iOS targetPageIndex = -1), in both flow styles.
     */
    fun previousChapter(): Boolean {
        val state = _uiState.value
        if (state.currentChapterIndex <= 0) return false
        flushReport()
        selectChapter(state.currentChapterIndex - 1, 1f)
        onPageTurn()
        return true
    }

    /**
     * Whole-book fraction seek (the quick-actions slider): derives the chapter and in-chapter
     * fraction from the chapter weights. An explicit jump, so the origin is recorded for the
     * return affordance.
     *
     * Returns the in-chapter fraction to scroll the LIVE page to when the seek stays inside the
     * chapter already on screen; null when it switches chapters (the queued state restore applies
     * that after the reload). Without this split a same-chapter seek queued a scroll that only a
     * page load consumes — the slider moved the numbers while the page stood still.
     */
    fun seekTo(totalFraction: Float): Float? {
        val state = _uiState.value
        if (state.chapters.isEmpty()) return null
        val target = totalFraction.coerceIn(0f, 1f)
        var acc = 0f
        state.chapters.forEachIndexed { index, chapter ->
            val weight = weightOf(chapter)
            if (target <= acc + weight || index == state.chapters.lastIndex) {
                val fraction = if (weight > 0f) {
                    ((target - acc) / weight).coerceIn(0f, 1f)
                } else {
                    0f
                }
                recordPositionForReturn()
                flushReport()
                if (index == state.currentChapterIndex) {
                    // selectChapter would set scrollToFraction, which ALSO hides the WebView until
                    // a reload reveals it — and nothing reloads the chapter already on screen.
                    currentChapterFraction = fraction
                    _uiState.value = _uiState.value.copy(
                        totalProgression = totalFor(state.chapters, index, fraction),
                    )
                    refreshBookProgress()
                    return fraction
                }
                selectChapter(index, fraction)
                return null
            }
            acc += weight
        }
        return null
    }

    /**
     * Starts the bookmark invalidation channels for one book. SSE and reconnect gaps only schedule
     * a full reconciliation; the events carry no location values and are never applied as patches.
     * Events the cache already reflects are dropped so a local write does not cost a redundant fetch.
     */
    private fun startBookmarkSync(dtoId: String, chapters: List<EpubChapter>) {
        if (incognito || !canAttemptBackgroundRequest(dtoId)) return
        bookmarkSseJob?.cancel()
        bookmarkSseJob = viewModelScope.launch {
            launch {
                sseService.events.collect { event ->
                    val update = EpubBookmarkSse.parse(event) ?: return@collect
                    if (update.bookId != dtoId) return@collect
                    if (EpubBookmarkSse.alreadyApplied(update, _bookmarks.value)) return@collect
                    scheduleBookmarkSync(dtoId, chapters)
                }
            }
            launch {
                sseService.streamGaps.collect { scheduleBookmarkSync(dtoId, chapters) }
            }
        }
        scheduleBookmarkSync(dtoId, chapters)
    }

    private fun scheduleBookmarkSync(dtoId: String, chapters: List<EpubChapter>) {
        if (incognito) return
        val namespace = bookmarkNamespace ?: return
        if (!bookmarkRepository.supportsRemote(namespace)) return
        bookmarkSyncJob?.cancel()
        bookmarkSyncJob = viewModelScope.launch {
            // A burst of added/changed events should cost one list request, not one per frame.
            delay(250)
            bookmarkRepository.sync(namespace, dtoId, chapters)
        }
    }

    /**
     * Resolves a bookmark to the current reading order. The stored index is trusted only when its
     * href still matches; otherwise the portable href is looked up. Legacy local rows have no href
     * and therefore keep their index.
     */
    fun bookmarkChapterIndex(bookmark: EpubBookmark): Int? {
        val chapters = _uiState.value.chapters
        val indexed = chapters.getOrNull(bookmark.chapterIndex)
        if (indexed != null &&
            (bookmark.chapterHref.isBlank() || EpubHref.matches(indexed.href, bookmark.chapterHref))
        ) {
            return bookmark.chapterIndex
        }
        if (bookmark.chapterHref.isBlank()) return null
        return chapters.indexOfFirst { EpubHref.matches(it.href, bookmark.chapterHref) }
            .takeIf { it >= 0 }
    }

    /**
     * Bookmark at the current position, or drop the one already there (the chrome capsule is a
     * toggle, mirroring Koharia's toggleBookmarkAtCurrentLocator).
     *
     * The position is matched to a page, not to the pixel: [currentChapterFraction] moves with
     * every scroll tick, so an exact comparison would never find the bookmark the user just made.
     * Incognito reading never reads or writes a list — nothing about that session may survive.
     */
    fun toggleBookmark() {
        if (incognito) return
        val dtoId = bookDtoId ?: return
        val namespace = bookmarkNamespace ?: return
        val state = _uiState.value
        val chapter = state.chapters.getOrNull(state.currentChapterIndex) ?: return
        val fraction = currentChapterFraction
        val existing = _bookmarks.value.firstOrNull { bookmark ->
            bookmarkChapterIndex(bookmark) == state.currentChapterIndex &&
                abs(bookmark.chapterFraction - fraction) <= BOOKMARK_MATCH_TOLERANCE
        }
        viewModelScope.launch {
            if (existing != null) {
                bookmarkRepository.delete(namespace, dtoId, existing.id)
            } else {
                bookmarkRepository.save(
                    namespace,
                    dtoId,
                    EpubBookmark(
                        id = java.util.UUID.randomUUID().toString(),
                        chapterIndex = state.currentChapterIndex,
                        chapterFraction = fraction,
                        totalProgression = state.totalProgression,
                        chapterTitle = chapter.title,
                        createdAtMs = System.currentTimeMillis(),
                        chapterHref = chapter.href,
                        modifiedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        if (incognito) return
        val dtoId = bookDtoId ?: return
        val namespace = bookmarkNamespace ?: return
        viewModelScope.launch { bookmarkRepository.delete(namespace, dtoId, bookmarkId) }
    }

    /** Consumes the one-shot scroll-restore command. */
    fun consumeScroll() {
        if (_uiState.value.scrollToFraction != null) {
            _uiState.value = _uiState.value.copy(scrollToFraction = null)
        }
    }

    /** Reports the current progress immediately (called before exiting or switching chapters). */
    fun flushReport() {
        reportJob?.cancel()
        reportJob = null
        doReport(flush = true)
    }

    /** Forwards resource interception (called synchronously on the WebViewClient thread). */
    fun fetchResource(href: String): EpubResource? {
        val dtoId = bookDtoId ?: return null
        // A local book's resources come from its own file. There is no server to fall back to, and
        // asking one would fetch a book this device never uploaded.
        if (LocalIds.isBook(dtoId)) {
            val local = localEpub.resourceBlocking(dtoId, href) ?: return null
            return if (local.mimeType == "application/octet-stream") {
                EpubResource(local.data, EpubWeb.mediaTypeFor(href), local.encoding)
            } else {
                local
            }
        }
        // Downloaded EPUB first: no network round trip and the reader works offline. The zip
        // stores resources as plain paths, which is exactly the normalized href.
        offlineLibrary.epubResourceBlocking(dtoId, href)?.let {
            return if (it.mimeType == "application/octet-stream") {
                EpubResource(it.data, EpubWeb.mediaTypeFor(href), it.encoding)
            } else {
                it
            }
        }
        if (!canUseActiveServer(dtoId)) return null
        val base = epubRepository.baseUrl ?: return null
        // Path-style URL first (the documented resource route), then the legacy query form for
        // servers that only accept the href as a query parameter.
        val resource = epubRepository.fetchResourceBlocking(
            EpubWeb.resourcePathUrl(base, dtoId, href),
        ) ?: epubRepository.fetchResourceBlocking(
            EpubWeb.resourceRequestUrl(base, dtoId, href),
        ) ?: return null
        return if (resource.mimeType == "application/octet-stream") {
            EpubResource(resource.data, EpubWeb.mediaTypeFor(href), resource.encoding)
        } else {
            resource
        }
    }

    /**
     * Saves an in-archive image into the device gallery (`Pictures/KMReader`).
     *
     * The bytes come from [fetchResource] — the exact resolver the WebView paints from — so a
     * downloaded book saves offline and no second URL scheme is needed. The blocking read is on IO.
     */
    suspend fun saveImage(href: String): Boolean = withContext(Dispatchers.IO) {
        val resource = fetchResource(href) ?: return@withContext false
        EpubImageSaver.save(
            context = context,
            bytes = resource.data,
            mimeType = resource.mimeType,
            fileName = href.substringAfterLast('/'),
        )
    }

    /** Canonical href of the chapter matching [href] (null when it points outside the spine). */
    private fun state0ChapterHrefFor(href: String): String? =
        _uiState.value.chapters.firstOrNull { EpubHref.matches(it.href, href) }?.href

    /** Reads a local font for the fake-domain fonts route (called synchronously on the WebViewClient thread). */
    fun fetchLocalFont(path: String): EpubResource? = fontRepository.localFontResource(path)

    /** @font-face css for the downloaded font families (urls already rewritten to the fake-domain route). */
    fun fontCssFor(family: String): String? = fontRepository.localCss(family)

    /** Refreshes the set of downloaded font families. */
    fun refreshFonts() {
        _downloadedFamilies.value = fontRepository.downloadedFamilies()
    }

    private fun selectChapter(index: Int, scrollFraction: Float?) {
        // The page index belongs to the chapter it was measured in: carrying it into the next one
        // would print a book page from the chapter the reader just left.
        if (index != _uiState.value.currentChapterIndex) currentChapterPage = 0
        currentChapterFraction = scrollFraction ?: 0f
        _uiState.value = _uiState.value.copy(
            currentChapterIndex = index,
            scrollToFraction = scrollFraction,
            totalProgression = totalFor(_uiState.value.chapters, index, currentChapterFraction),
        )
        refreshBookProgress()
    }

    private fun scheduleReport() {
        if (reportJob?.isActive == true) return
        reportJob = viewModelScope.launch {
            delay(2_000)
            doReport()
        }
    }

    /**
     * Reports the current position. Every report goes through the recording gate (mirrors the original
     * flushProgress guard), so an unread or finished book only records after the reader moves the configured number
     * of pages. [flush] is the leaving-the-reader path: it survives this view model being cleared and announces the
     * new progress so the screens showing this book do not wait for SSE. [force] is reserved for an
     * explicit Ignore choice: even an unmoved local baseline must be re-stamped so it can beat the
     * newer remote locator the user just rejected.
     */
    private fun doReport(flush: Boolean = false, force: Boolean = false) {
        // Incognito: skip progress reporting (restoring is still kept)
        if (incognito) return
        val state = _uiState.value
        val dtoId = bookDtoId ?: return
        val chapter = state.chapters.getOrNull(state.currentChapterIndex) ?: return
        val fraction = currentChapterFraction
        // Derive the percentage from the position that will be uploaded, but persist the raw
        // fraction for local resume. The repository repeats this snap on the outgoing copy, including
        // during replay, so the two locators stay consistent without moving the device position.
        val snapped = snapToPosition(chapter.href, fraction)
        val total = totalFor(state.chapters, state.currentChapterIndex, snapped)
        // Completed = last chapter scrolled to its end (approximates the original reachedLastPage:
        // Android only knows the in-chapter fraction)
        val completed = state.currentChapterIndex >= state.chapters.lastIndex && fraction >= 0.99f
        if (!force && !admitsRecording(total, completed)) return
        val checkpoint = reportDeduplicator.claim(chapter.href, snapped, completed)
        if (checkpoint == null) {
            // The throttled report already owns this exact locator (possibly still in flight). Exit
            // only publishes its local value; another durable write and PUT would be a duplicate.
            if (flush) actionRepository.announceBookProgress(dtoId, completed, total)
            return
        }
        val launchScope = if (flush) appScope else viewModelScope
        val uploadProgress = resumeSyncState == EpubResumeSyncState.Ready
        launchScope.launch {
            val ok = epubRepository.reportProgression(
                bookDtoId = dtoId,
                href = chapter.href,
                chapterFraction = fraction,
                totalProgression = total,
                deviceId = deviceId,
                deviceName = deviceName,
                completed = completed,
                positionIndex = positionIndex,
                cacheNamespace = readingProgressNamespace,
                // Checking and an unresolved offer hold delivery only; reportProgression has already
                // made this locator durable before taking the upload path.
                upload = uploadProgress,
            )
            if (ok) {
                hasRecorded = true
                if (flush) actionRepository.announceBookProgress(dtoId, completed, total)
            } else {
                reportDeduplicator.releaseIfCurrent(checkpoint)
            }
        }
    }

    /**
     * Mirrors the original ReaderProgressRecordingGate: 0 disables the gate, completion or an earlier recording
     * always passes, the threshold is clamped to the estimated page count, and a book already in progress only
     * needs one page.
     */
    private fun admitsRecording(currentTotal: Float, completed: Boolean): Boolean {
        if (completed || hasRecorded) return true
        val start = sessionStartTotalProgression ?: return false
        val pageCount = estimatedTotalPages
        val requiredDistance = ReaderProgressRecordingGate
            .requiredDistance(progressThreshold, pageCount, wasInProgress)
        if (requiredDistance <= 0) return true
        // Without positions the whole-book percentage stands in for pages (a 100-page book) so these books still
        // follow the reader instead of never recording.
        val scale = if (pageCount > 0) pageCount.toFloat() else 100f
        return (abs(currentTotal - start) * scale).toInt() >= requiredDistance
    }

    private fun weightOf(chapter: EpubChapter): Float =
        positionIndex?.weightOf(chapter.href) ?: equalWeight

    /** Uses the same forward-snapping rule as the repository's live/replay upload boundary. */
    private fun snapToPosition(href: String, fraction: Float): Float =
        snapEpubChapterFraction(positionIndex, href, fraction)

    private fun totalFor(chapters: List<EpubChapter>, index: Int, fraction: Float): Float {
        var acc = 0f
        chapters.take(index).forEach { acc += weightOf(it) }
        return (acc + fraction * (chapters.getOrNull(index)?.let { weightOf(it) } ?: 0f))
            .coerceIn(0f, 1f)
    }

    private companion object {
        /**
         * How close two in-chapter fractions must be to count as the same bookmark (1% of a
         * chapter). Wide enough that the scroll tick under a page still matches the bookmark made
         * on it, narrow enough that a bookmark on the neighbouring page stays a separate entry.
         */
        const val BOOKMARK_MATCH_TOLERANCE = 0.01f
    }
}

/** EPUB reader (mirrors EpubReaderView): WebView WebPub pipeline + DIVINA-style chrome. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EpubReaderScreen(
    book: Book,
    onBack: () -> Unit,
    incognito: Boolean = false,
    viewModel: EpubReaderViewModel = hiltViewModel(),
    settingsViewModel: DivinaSettingsViewModel = hiltViewModel(),
    /** The read list the book was opened from (null from everywhere else), kept across neighbouring books. */
    readListStableId: Int? = null,
    /** Open the book on its last page (explicit end-of-book entry; the backward seam resumes progress). */
    startAtEnd: Boolean = false,
    /** DTO id saved with the restored route: resolves the book after process death, before the stable-id registry rebuilds. */
    entryBookDtoId: String? = null,
    /** Opens a neighbouring book with the reader for its format; [startAtEnd] travels on the route. */
    onOpenBook: (Book, Boolean) -> Unit = { _, _ -> },
    onVisitSeries: (Book) -> Unit = {},
    onOpenReadList: (Int) -> Unit = {},
    onBrowseFilter: (String) -> Unit = {},
    onBrowseSeriesFilter: (String) -> Unit = onBrowseFilter,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(book.id, incognito, startAtEnd) {
        viewModel.incognito = incognito
        viewModel.load(book, readListStableId, startAtEnd, entryBookDtoId)
    }
    if (state.hasSession) {
        RealEpubReader(
            book = book,
            state = state,
            viewModel = viewModel,
            settingsViewModel = settingsViewModel,
            onBack = onBack,
            incognito = incognito,
            onOpenBook = onOpenBook,
            onVisitSeries = onVisitSeries,
            onOpenReadList = onOpenReadList,
            onBrowseFilter = onBrowseFilter,
            onBrowseSeriesFilter = onBrowseSeriesFilter,
        )
    } else {
        // No session: no demo skeleton, just an error-state exit
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.reader_connection_required),
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White.copy(alpha = 0.85f),
                )
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.reader_back), color = Color.White)
                }
            }
        }
    }
}

/** Real WebView EPUB body. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RealEpubReader(
    book: Book,
    state: EpubUiState,
    viewModel: EpubReaderViewModel,
    settingsViewModel: DivinaSettingsViewModel,
    onBack: () -> Unit,
    incognito: Boolean,
    onOpenBook: (Book, Boolean) -> Unit,
    onVisitSeries: (Book) -> Unit = {},
    onOpenReadList: (Int) -> Unit = {},
    onBrowseFilter: (String) -> Unit = {},
    onBrowseSeriesFilter: (String) -> Unit = onBrowseFilter,
) {
    // EPUB preferences are persisted globally (mirrors the original @AppStorage epubPreferences), so
    // the reader and the defaults page share the same copy
    val epubSettings by settingsViewModel.epubSettings.collectAsStateWithLifecycle()
    // Volume-key page turning is the shared DIVINA setting (the original AppStorage key lives on the
    // reader settings sheet, not on the EPUB preferences), so read the global copy here.
    val readerSettings by settingsViewModel.settings.collectAsStateWithLifecycle()
    // Margin-note ("info overlay") preferences, persisted globally like the theme settings
    val epubOverlay by settingsViewModel.epubOverlay.collectAsStateWithLifecycle()
    // The reader theme follows the APP theme setting, not the raw system dark flag (the user
    // may run the app dark on a light system, or vice versa); "system" still defers to the OS.
    val appThemeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val dark = when (appThemeMode) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    // Reading direction: ONLY the publication's own reading progression (mirrors the iOS
    // tapReadingDirection — ltr/auto/missing all resolve to LTR). The global comic default
    // direction must not leak into EPUB: a manga RTL default would mirror a Chinese novel's
    // tap zones and page order (left tap turned pages "forward", right tap went backwards).
    val rtl = state.readingProgression?.trim()?.lowercase() == "rtl"
    val downloadedFamilies by viewModel.downloadedFamilies.collectAsStateWithLifecycle()
    val hostContext = LocalContext.current
    LaunchedEffect(viewModel, hostContext) {
        viewModel.messages.collect { message ->
            Toast.makeText(hostContext, message, Toast.LENGTH_SHORT).show()
        }
    }
    val fontCss = remember(epubSettings.typeface, downloadedFamilies) {
        if (epubSettings.typeface in downloadedFamilies) {
            viewModel.fontCssFor(epubSettings.typeface)
        } else {
            null
        }
    }
    val viewportWidthDp = LocalConfiguration.current.screenWidthDp
    // Reserve vertical room for the header/footer info overlay in the page layout itself, so
    // text never slides under the overlay (mirrors the iOS containerInsets top/bottom +24pt,
    // applied only when at least one slot can show content). The chrome-visible slots count too:
    // with every reading slot set to "none" the page would otherwise reserve nothing at all, and
    // the progress note that appears above the chrome landed straight on the first line.
    // Each edge is tracked on its own: the page reserves the band as soon as ANY slot prints, but
    // a scrolled page only paints over the edges that actually carry a note (a footer-only
    // overlay must not hide a strip of text at the top for nobody).
    val headerHasContent = epubOverlay.readerHeaderLeading != EpubOverlayItem.NONE ||
        epubOverlay.readerHeaderCenter != EpubOverlayItem.NONE ||
        epubOverlay.readerHeaderTrailing != EpubOverlayItem.NONE ||
        epubOverlay.controlsHeaderCenter != EpubOverlayItem.NONE
    val footerHasContent = epubOverlay.readerFooterLeading != EpubOverlayItem.NONE ||
        epubOverlay.readerFooterCenter != EpubOverlayItem.NONE ||
        epubOverlay.readerFooterTrailing != EpubOverlayItem.NONE ||
        epubOverlay.controlsFooterCenter != EpubOverlayItem.NONE
    val overlayHasContent = headerHasContent || footerHasContent
    // Page insets: the header/footer overlay band plus, when content must not draw under it, the
    // display-cutout band. The two reservations are resolved together in computeEpubPageInsets
    // (CSS px, NOT physical px — the injected page CSS consumes these as padding in CSS px, and
    // handing it density-scaled values once ate four lines per page). The overlay keeps the old
    // "both edges take the larger system bar" rule (the footer label sits on top of the
    // navigation bar); the cutout, its horizontal edges and the overlay-off case are what is new.
    // *IgnoringVisibility keeps the page layout from reflowing while the chrome toggles the
    // immersive bars on and off.
    val windowInsetsCss = rememberReaderWindowInsetsCss()
    val pageInsets = computeEpubPageInsets(
        cutoutTopVPx = windowInsetsCss.cutoutTop,
        cutoutBottomVPx = windowInsetsCss.cutoutBottom,
        cutoutLeftVPx = windowInsetsCss.cutoutLeft,
        cutoutRightVPx = windowInsetsCss.cutoutRight,
        statusBarTopVPx = windowInsetsCss.statusBarTop,
        navigationBarBottomVPx = windowInsetsCss.navigationBarBottom,
        overlayHasContent = overlayHasContent,
        drawUnderCutout = readerSettings.drawUnderCutout,
    )
    val themeConfig = remember(
        epubSettings, dark, fontCss, rtl, viewportWidthDp, state.readingProgression, pageInsets,
        headerHasContent, footerHasContent,
    ) {
        val mapped = mapEpubThemeConfig(
            epubSettings, dark, fontCss, rtl, viewportWidthDp, state.readingProgression, pageInsets,
        )
        // Scrolled flow keeps the bands empty by painting over them, not by padding: the page
        // padding holds the band only at the top/bottom of the document, so past the first swipe
        // the text slid under the header/footer notes and the two printed on top of each other.
        // The page derives the strip height from its own padding (horizontal: 24 + inset,
        // vertical: marginH + inset), so the strip and the layout cannot drift apart.
        val bandMask = epubBandMask(
            headerHasContent = headerHasContent,
            footerHasContent = footerHasContent,
            paged = mapped.paged,
        )
        mapped.copy(maskTopBand = bandMask.maskTop, maskBottomBand = bandMask.maskBottom)
    }
    var latestConfig by remember { mutableStateOf(themeConfig) }
    SideEffect { latestConfig = themeConfig }

    // Layout signature for the page-count cache: a page count belongs to the layout that produced
    // it, so a font-size or margin change must invalidate the cached ones instead of printing a
    // wrong "page 421 of 8,431". The view model never sees the theme config, hence the push.
    val pageCountLayout = remember(themeConfig, viewportWidthDp) {
        listOf(
            if (themeConfig.paged) "paged" else "scrolled",
            "f${themeConfig.fontSizePx}",
            "lh${themeConfig.lineHeight}",
            "m${themeConfig.marginHPx}",
            "c${themeConfig.colCount}",
            "w$viewportWidthDp",
            "i${themeConfig.insetVPx}/${themeConfig.insetBottomVPx}",
        ).joinToString("|")
    }
    LaunchedEffect(pageCountLayout) { viewModel.attachPageCountLayout(pageCountLayout) }

    var chromeVisible by remember { mutableStateOf(false) }
    // Quick-actions panel of the floating chrome (mirrors the iOS showingQuickActions): lives
    // under the bottom-end menu button and folds whenever the chrome hides
    var quickActionsExpanded by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showDetailSheet by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showCustomFonts by remember { mutableStateOf(false) }
    val showSearch by viewModel.showSearch.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val searchCacheState by viewModel.searchCacheState.collectAsStateWithLifecycle()
    // Long-press image actions. Presentation-only, like the note bubble below: the target is a
    // resource of the chapter on screen, so it dies with the next chapter load.
    var imageMenuTarget by remember { mutableStateOf<EpubImageTarget?>(null) }
    var viewingImage by remember { mutableStateOf<EpubImageTarget?>(null) }
    // Save waiting on the legacy storage grant (API 28 only; 29+ writes need no permission)
    var pendingImageSave by remember { mutableStateOf<EpubImageTarget?>(null) }
    // A modal sheet (or the full-page fonts screen) covers the reader, so the floating chrome must
    // hide too: left visible it would bleed through the dialog dim. chromeVisible itself is kept —
    // dismissing the sheet restores the chrome as it was, and the reading overlay stays consistent.
    // The image dialogs count as sheets for the same reason, plus they hold the volume-key paging
    // gate shut: turning a page behind a full-screen image would be invisible.
    val sheetOpen = showSettings || showDetailSheet || showToc || showCustomFonts ||
        showSearch || searchCacheState.visible || imageMenuTarget != null || viewingImage != null
    val chromeShown = chromeVisible && !sheetOpen
    var scrub by remember { mutableStateOf<Float?>(null) }
    var pendingScroll by remember { mutableStateOf<Float?>(null) }
    // Bumped for every chapter load and stamped into the page's JS after injection: measure
    // passes carry it back, so stale callbacks from the previous chapter can be dropped
    var loadToken by remember { mutableIntStateOf(0) }
    // A viewport resize is a relayout transaction, not a page gesture. Until the renderer restores
    // the captured text anchor, native page turns and chapter seams remain locked.
    var relayoutState by remember { mutableStateOf(EpubRelayoutState()) }
    // onPageReady fires on BOTH onPageCommitVisible and onPageFinished for the same load (the
    // finished callback is only the fallback for loads where commit never fires). Injecting the
    // script twice re-runs __kmApplyTheme mid-load, which re-measures and re-imposes whatever
    // fraction the half-laid-out strip happens to sit at — destroying a queued end-of-chapter
    // restore (the "back-seam lands at the chapter start" bug).
    var injectedForToken by remember { mutableIntStateOf(-1) }
    var webView by remember { mutableStateOf<EpubScrollWebView?>(null) }
    // The WebView stays invisible until the restored progression has been applied: the chapter is
    // loaded from its top, so without this the first paint shows the chapter start and the injected
    // scroll only lands one or more frames later (same first-frame jump as the pager's cell 0)
    var restorePositioned by remember { mutableStateOf(false) }
    // The measure callback is followed by a native-draw wait for the same load; repeated late
    // measurements must not restart that wait indefinitely.
    var revealDrawToken by remember { mutableIntStateOf(-1) }
    // Bitmap of the page being left, shown over the WebView while the next chapter loads (see
    // the chapter-change effect); fades out once the new page has been positioned.
    var chapterSnapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    // Whether the WebView has ever revealed a positioned page in this session. The chapter
    // effect cannot gate the leaving-page snapshot on restorePositioned: the scrollToFraction
    // effect clears that flag first on a backward seam (fraction 1.0 > 0), so the snapshot
    // silently never happened and the load window showed a blank panel instead of the old page.
    var webViewEverRevealed by remember { mutableStateOf(false) }
    // The scroll-restore and chapter-load effects can both request the leaving-page snapshot.
    // Serialize them and attempt it only once per outgoing token: the second caller waits for the
    // first PixelCopy instead of starting another copy or hiding the WebView while it is pending.
    val chapterSnapshotMutex = remember { Mutex() }
    var snapshotAttemptedForToken by remember { mutableIntStateOf(-1) }
    suspend fun captureChapterSnapshot() {
        chapterSnapshotMutex.withLock {
            if (!webViewEverRevealed || snapshotAttemptedForToken == loadToken) return@withLock
            snapshotAttemptedForToken = loadToken
            chapterSnapshot = webView?.takeSnapshot()
        }
    }
    var showingEndPage by remember { mutableStateOf(false) }
    // Mirror image of the end page: swiping past the START of chapter 0 shows the previous
    // book's card (mirrors the DIVINA PreviousEnd pager cell)
    var showingPreviousPage by remember { mutableStateOf(false) }
    // Paged-mode measure results (scrolled mode always reports 1/0)
    var pageCount by remember { mutableIntStateOf(1) }
    var currentPage by remember { mutableIntStateOf(0) }
    // Actual reading direction reported by the page JS: 0 = ltr, 1 = rtl, 2 = vertical.
    // Vertical books paginate downward but pages stack right-to-left, so the tap zones mirror.
    var jsDirection by remember { mutableIntStateOf(0) }
    // Last reported in-chapter fraction: the scrolled-mode edge test for page stepping
    var lastFraction by remember { mutableFloatStateOf(0f) }
    // Bookmarks of the open book (the store is keyed by the book DTO id) and whether the position
    // on screen is one of them — the capsule is a toggle, so the icon reflects that state
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val bookmarkedHere = bookmarks.any { bookmark ->
        viewModel.bookmarkChapterIndex(bookmark) == state.currentChapterIndex &&
            abs(bookmark.chapterFraction - lastFraction) <= 0.01f
    }
    // Anchor of a jump (in-book link or toc entry), applied once the target chapter's measure
    // pass reports. Chapter-scoped: a failed load must not let a stale anchor fire on whatever
    // chapter the reader lands on next.
    var pendingAnchor by remember { mutableStateOf<String?>(null) }
    var pendingAnchorChapter by remember { mutableStateOf<Int?>(null) }
    // Search anchors carry text + context rather than a page number, so they survive repagination.
    var pendingTextAnchor by remember { mutableStateOf<EpubTextLocation?>(null) }
    var pendingTextAnchorChapter by remember { mutableStateOf<Int?>(null) }
    // Note bubble shown after tapping a footnote reference. Kept out of the ViewModel on purpose:
    // it is pure presentation of the page's own DOM, and it must die with the chapter load (a
    // bubble floating over the next chapter would be showing text that is no longer on screen).
    var footnoteNote by remember { mutableStateOf<EpubFootnoteNote?>(null) }
    // Return stack of explicit jumps (table of contents, bookmark, progress slider, in-book link).
    // Owned by the view model; the floating chip pops it. Page turns never push, so "return"
    // always means "back to where I jumped from" (mirrors the iOS positionBackStack).
    val positionStack by viewModel.positionStack.collectAsStateWithLifecycle()
    // Scrolled-mode cooldown so one overscroll drag cannot skip several chapters. Paged taps and
    // swipes are discrete gestures; applying the cooldown there swallowed the first tap on a
    // quickly loaded one-page image chapter. The restorePositioned gate handles load-time input.
    var lastSeamAt by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()
    val pageBackground = remember(themeConfig) {
        Color(themeConfig.background.toColorInt())
    }
    val pageContent = if (pageBackground.luminance() > 0.5f) Color.Black else Color.White
    val readerGlassBackdrop = rememberReaderGlassBackdrop(pageBackground)
    var readerGlassSnapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    var readerGlassSnapshotGeneration by remember { mutableIntStateOf(0) }
    val activeReaderGlassBackdrop = if (readerGlassSnapshot == null) null else readerGlassBackdrop
    LaunchedEffect(loadToken, currentPage, lastFraction, chromeVisible, restorePositioned, pageBackground) {
        val generation = ++readerGlassSnapshotGeneration
        if (!chromeVisible || !restorePositioned) {
            readerGlassSnapshot = null
            return@LaunchedEffect
        }
        // Keep the previous frame during the short refresh window. The new frame replaces it directly
        // after the page settles, avoiding a solid-colour flash on every page turn.
        delay(200)
        val target = webView
        if (target == null) {
            if (generation == readerGlassSnapshotGeneration) readerGlassSnapshot = null
            return@LaunchedEffect
        }
        val snapshot = withTimeoutOrNull(750) {
            suspendCancellableCoroutine<ImageBitmap?> { continuation ->
                target.runAfterDraws(2) {
                    if (!continuation.isActive) return@runAfterDraws
                    val next = if (generation == readerGlassSnapshotGeneration && chromeVisible) {
                        target.takeBlurSnapshot()
                    } else {
                        null
                    }
                    continuation.resume(next)
                }
            }
        }
        if (generation == readerGlassSnapshotGeneration && chromeVisible) {
            readerGlassSnapshot = snapshot
        }
    }

    // Chapter seams (mirrors the iOS goToNextPage/goToPreviousPage): past the last page of the
    // book the end page opens, otherwise the neighbouring chapter loads. The paged WebView drives
    // the position itself, so "beyond the edge" here always means a chapter switch.
    // Centre-tap chrome toggle (mirrors the iOS toggleControls): hiding the chrome always folds
    // the quick-actions panel with it
    fun toggleChrome() {
        chromeVisible = !chromeVisible
        if (!chromeVisible) quickActionsExpanded = false
    }

    /** Resolves a search locator in the current document; stale callbacks are tied to the page load. */
    fun locateSearchText(location: EpubTextLocation, onComplete: () -> Unit) {
        val view = webView
        val token = loadToken
        val payload = JSONObject().apply {
            put("quote", location.quote)
            put("prefix", location.prefix)
            put("suffix", location.suffix)
            put("offset", location.offset)
        }.toString()
        if (view == null) {
            Toast.makeText(hostContext, R.string.epub_search_location_failed, Toast.LENGTH_SHORT).show()
            onComplete()
            return
        }
        view.evaluateJavascript("window.__kmGoToTextAnchor && window.__kmGoToTextAnchor($payload)") { value ->
            if (token != loadToken) return@evaluateJavascript
            if (value != "true") {
                Toast.makeText(hostContext, R.string.epub_search_location_failed, Toast.LENGTH_SHORT).show()
            }
            onComplete()
        }
    }

    fun jumpToSearchResult(result: EpubSearchResult) {
        if (result.chapterIndex !in state.chapters.indices) return
        viewModel.dismissSearch()
        chromeVisible = false
        quickActionsExpanded = false
        pendingAnchor = null
        pendingAnchorChapter = null
        if (result.chapterIndex == state.currentChapterIndex) {
            // selectChapter is intentionally a no-op inside the live chapter, so record the origin
            // here just as bookmark and in-document anchor jumps do.
            viewModel.recordPositionForReturn()
            locateSearchText(result.location) {}
        } else {
            pendingTextAnchor = result.location
            pendingTextAnchorChapter = result.chapterIndex
            restorePositioned = false
            viewModel.goToChapter(result.chapterIndex)
        }
    }

    /**
     * Jump to a bookmark: a different chapter loads and is positioned through [pendingScroll],
     * the same slot the toc and the return chip use; the current chapter just scrolls,
     * because selecting the chapter that is already on screen never reloads it. The origin is
     * recorded so the jump is reversible like every other explicit one.
     */
    fun jumpToBookmark(bookmark: EpubBookmark) {
        val chapterIndex = viewModel.bookmarkChapterIndex(bookmark) ?: return
        pendingTextAnchor = null
        pendingTextAnchorChapter = null
        showToc = false
        chromeVisible = false
        quickActionsExpanded = false
        if (chapterIndex != state.currentChapterIndex) {
            pendingScroll = bookmark.chapterFraction
            restorePositioned = false
            viewModel.goToChapter(chapterIndex)
        } else {
            viewModel.recordPositionForReturn()
            webView?.evaluateJavascript(
                "window.__kmScrollToFraction(${bookmark.chapterFraction})",
                null,
            )
        }
    }

    fun seamNext() {
        if (!relayoutState.navigationAllowed) return
        val now = System.currentTimeMillis()
        if (!themeConfig.paged && now - lastSeamAt < 900L) {
            return
        }
        lastSeamAt = now
        if (EpubEndPageTrigger.shouldShow(state.currentChapterIndex, state.chapters.size)) {
            if (!showingEndPage) {
                showingEndPage = true
                chromeVisible = false
                quickActionsExpanded = false
            }
        } else {
            viewModel.nextChapter()
        }
    }

    fun seamPrevious() {
        if (!relayoutState.navigationAllowed) return
        val now = System.currentTimeMillis()
        if (!themeConfig.paged && now - lastSeamAt < 900L) {
            return
        }
        lastSeamAt = now
        if (!viewModel.previousChapter() && state.adjacent.previous != null && !showingPreviousPage) {
            // Chapter 0's leading edge: surface the previous book instead of swallowing the gesture
            showingPreviousPage = true
            chromeVisible = false
            quickActionsExpanded = false
        }
    }

    // One page step in either flow style: paged jumps a page, scrolled scrolls a screenful, and
    // crossing the chapter edge falls through to the seam.
    fun turnPage(forward: Boolean) {
        // While a chapter is loading, its predecessor's page count is not a valid navigation grid.
        // Ignoring the input also stops rapid taps from walking across several unloaded chapters.
        if (!restorePositioned || !relayoutState.navigationAllowed) return
        if (themeConfig.paged) {
            val target = currentPage + (if (forward) 1 else -1)
            when {
                target < 0 -> seamPrevious()
                target >= pageCount -> seamNext()
                else -> webView?.let { view ->
                    view.evaluateJavascript("window.__kmGoToPage($target, true)", null)
                    viewModel.onPageTurn()
                }
            }
        } else if (forward && lastFraction >= 0.999f) {
            seamNext()
        } else if (!forward && lastFraction <= 0.001f) {
            seamPrevious()
        } else {
            webView?.let { view ->
                view.evaluateJavascript(
                    "window.__kmScrollByViewport(${if (forward) 1 else -1}, true)",
                    null,
                )
                viewModel.onPageTurn()
            }
        }
    }

    // Callback holders: the bridge and the WebView outlive recompositions, so they invoke through
    // rememberUpdatedState to always act on the current state.
    // Image actions sit on the WebView's touch path, but the feedback they give the user (haptic,
    // Toast) belongs to the screen: take both from the composition, not from the WebView, which
    // may not have been created yet when the bridge is built.
    val hostView = LocalView.current

    /** Saves [target] and reports the outcome; the write itself is the view model's (it owns the
     *  resource resolver), so only the user-facing result lives here. */
    fun saveImageToGallery(target: EpubImageTarget) {
        scope.launch {
            val saved = viewModel.saveImage(target.href)
            Toast.makeText(
                hostContext,
                if (saved) R.string.epub_image_saved else R.string.epub_image_save_failed,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // API 28 has no scoped MediaStore write, so the legacy grant is asked for at the moment of
    // saving — and only when it is actually missing (29+ never asks).
    val storagePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingImageSave
        pendingImageSave = null
        when {
            target == null -> Unit
            granted -> saveImageToGallery(target)
            else -> Toast.makeText(
                hostContext,
                R.string.epub_image_save_permission,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val tapHandler = rememberUpdatedState<(Float) -> Unit> { x ->
        if (themeConfig.paged) {
            // Tap zones (mirrors the iOS TapZoneHelper): the outer quarters turn a page, the
            // centre toggles the chrome; RTL and vertical writing mirror the zones.
            val mirror = themeConfig.rtl || jsDirection == 2
            val zone = when {
                x < 0.25f -> if (mirror) 1 else -1
                x > 0.75f -> if (mirror) -1 else 1
                else -> 0
            }
            when (zone) {
                -1 -> turnPage(false)
                1 -> turnPage(true)
                else -> toggleChrome()
            }
        } else {
            toggleChrome()
        }
    }
    val paginationHandler = rememberUpdatedState<(Int, Int, Int, Int) -> Unit> { total, page, token, dir ->
        // Stale measure pass from the previous chapter (its backstop timers and late image
        // loads outlive the loadUrl call): ignore it, or the reveal fires before the new
        // chapter is positioned and the old page flashes (mirrors the iOS generation token).
        if (token != loadToken) return@rememberUpdatedState
        pageCount = total
        currentPage = page
        jsDirection = dir
        // Feeds the whole-book page number: the chapter's measured count (cached for the next open)
        // and the page on screen. Scrolled mode reports 1/0 and is ignored by the view model.
        viewModel.onChapterPagination(state.currentChapterIndex, total, page, themeConfig.paged)
        // Resolve a search target before the first reveal, then keep the old snapshot through two
        // real WebView draws. The native draw gate is shared with ordinary chapter restores so a
        // search jump cannot reintroduce the chapter-start raster fixed in #107.
        if (restorePositioned) webViewEverRevealed = true
        val searchTarget = if (pendingTextAnchorChapter == state.currentChapterIndex) {
            pendingTextAnchor
        } else {
            null
        }
        if (pendingTextAnchorChapter == state.currentChapterIndex) {
            pendingTextAnchor = null
            pendingTextAnchorChapter = null
        }
        if (searchTarget != null) {
            // Claim this load's reveal before the asynchronous JS lookup. A late second measure
            // must not fall through to the ordinary branch and reveal the unresolved chapter.
            revealDrawToken = token
            locateSearchText(searchTarget) {
                val target = webView
                if (target == null) {
                    restorePositioned = true
                    webViewEverRevealed = true
                } else {
                    target.runAfterDraws(2) {
                        if (token == loadToken) {
                            restorePositioned = true
                            webViewEverRevealed = true
                        }
                    }
                }
            }
        } else if (!restorePositioned && revealDrawToken != token) {
            revealDrawToken = token
            val target = webView
            if (target == null) {
                restorePositioned = true
                webViewEverRevealed = true
            } else {
                target.runAfterDraws(2) {
                    if (token == loadToken) {
                        restorePositioned = true
                        webViewEverRevealed = true
                    }
                }
            }
        }
        // Only the measure pass of the chapter the anchor belongs to consumes it: a toc entry or
        // in-book link can target a file that fails to load, and the anchor would otherwise be
        // applied to the following chapter (mirrors the pendingAnchor guard in readest).
        if (pendingAnchorChapter == state.currentChapterIndex) {
            pendingAnchorChapter = null
            pendingAnchor?.let { anchor ->
                pendingAnchor = null
                webView?.evaluateJavascript("window.__kmGoToAnchor(${JSONObject.quote(anchor)})", null)
            }
        }
    }
    val swipeHandler = rememberUpdatedState<(Float, Float) -> Unit> { dx, vx ->
        if (!relayoutState.navigationAllowed) return@rememberUpdatedState
        val width = webView?.width?.toFloat() ?: 0f
        // Comic-pager feel: the page follows the finger live (onDrag), so a modest fling or a
        // quarter-page drag already turns; anything weaker animates back to the current page.
        val strong = abs(vx) > 300f || (width > 0f && abs(dx) > width * 0.25f)
        // Vertical books page along scrollTop but keep horizontal swipes: in vertical-rl the
        // page progression is right-to-left, so a leftward swipe goes forward (mirrors foliate).
        val forward = when {
            jsDirection == 2 -> dx < 0f
            themeConfig.rtl -> dx > 0f
            else -> dx < 0f
        }
        if (strong) {
            turnPage(forward)
        } else {
            webView?.evaluateJavascript("window.__kmGoToPage($currentPage, true)", null)
        }
    }
    // In-book links (chapter xrefs, footnotes, TOC anchors inside the text): resolve them against
    // the reading order instead of letting the WebView navigate, which would desync the chapter
    // index and the progress reporting.
    val navigateHandler = rememberUpdatedState<(String, String?) -> Boolean>(
        { href, anchor ->
            fun navigateFallback() {
                val index = state.chapters.indexOfFirst { EpubHref.matches(it.href, href) }
                if (index >= 0) {
                    pendingTextAnchor = null
                    pendingTextAnchorChapter = null
                    if (index != state.currentChapterIndex) {
                        // Remember where the jump started so the return chip can bring the
                        // reader back (goToChapter pushes only when the chapter changes, so this
                        // is the single entry for the jump).
                        pendingAnchor = anchor
                        pendingAnchorChapter = index
                        viewModel.goToChapter(index)
                    } else if (anchor != null) {
                        viewModel.recordPositionForReturn()
                        webView?.evaluateJavascript(
                            "window.__kmGoToAnchor(${JSONObject.quote(anchor)})",
                            null,
                        )
                    }
                }
            }
            // Notes and footnote references that could not be extracted in place (cross-file
            // targets, empty bodies) navigate like every other in-book link: jump to the anchor,
            // record the origin for the return chip. The extractable ones never reach here — the
            // page JS intercepts the tap and reports through footnoteHandler instead.
            navigateFallback()
            // Unknown in-book targets are still swallowed: loading them raw would leave the book
            true
        },
    )

    // A note reference tap: the page JS already extracted and flattened the note body, so this
    // only has to show the bubble — no navigation, no chapter change. A payload that cannot be
    // used (token from the previous chapter, an empty body) falls back to the plain jump so the
    // tap is never silently swallowed.
    val footnoteHandler = rememberUpdatedState<(String) -> Unit> { json ->
        val note = EpubFootnote.parse(json, loadToken)
        when {
            note == null -> Unit
            !note.isRenderable -> navigateHandler.value(EpubWeb.hrefFromUrl(note.href) ?: note.href, note.fragment)
            else -> {
                // The floating chrome would sit under the bubble and fight it for taps
                chromeVisible = false
                footnoteNote = note
            }
        }
    }

    // Long-press on a page image: the page JS reports the resolved src of the <img> under the
    // finger. Parsing drops anything that is not an in-archive resource (a data: URL could be
    // neither re-fetched nor saved), so the menu only ever offers actions that can work.
    val imagePressHandler = rememberUpdatedState<(String) -> Unit> { json ->
        val target = EpubImagePress.parse(json) ?: return@rememberUpdatedState
        // The menu stands in for the WebView's own long-press affordance, haptic included.
        hostView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        chromeVisible = false
        quickActionsExpanded = false
        imageMenuTarget = target
    }

    // Metrics carry the page's load token (like the pagination callback): a throttled report
    // still in flight from the previous chapter in the loadUrl window must not be attributed
    // to the new chapter index, or the whole-book progression (and the persisted progression
    // it feeds) jumps to a wrong value.
    val metricsHandler = rememberUpdatedState<(Float, Int) -> Unit>(
        { fraction, token ->
            if (token != loadToken) return@rememberUpdatedState
            lastFraction = fraction
            viewModel.onMetrics(fraction, themeConfig.paged)
        },
    )

    val relayoutHandler = rememberUpdatedState<(Boolean, Int, Int) -> Unit> { active, token, generation ->
        if (token != loadToken) return@rememberUpdatedState
        relayoutState = if (active) {
            relayoutState.begin(generation)
        } else {
            relayoutState.finish(generation)
        }
    }

    val bridge = remember {
        EpubJsBridge(
            metricsCallback = { fraction, token -> metricsHandler.value(fraction, token) },
            tapCallback = { x -> tapHandler.value(x) },
            paginationCallback = { total, page, token, dir -> paginationHandler.value(total, page, token, dir) },
            relayoutCallback = { active, token, generation -> relayoutHandler.value(active, token, generation) },
            linkCallback = { url ->
                // In-book link click reported by the page JS (it preventDefaults because a
                // same-document hash hop never reaches shouldOverrideUrlLoading)
                val uri = url.toUri()
                if (uri.host == EpubWeb.FAKE_HOST) {
                    val href = EpubWeb.hrefFromUrl(url)
                    if (href != null) navigateHandler.value(href, uri.fragment)
                }
            },
            footnoteCallback = { json -> footnoteHandler.value(json) },
            imagePressCallback = { json -> imagePressHandler.value(json) },
        )
    }

    LaunchedEffect(state.scrollToFraction) {
        state.scrollToFraction?.let {
            pendingScroll = it
            // The edge tests must not use the outgoing chapter's fraction while this one loads.
            lastFraction = it
            // A mid-book jump (saved progression, previous-chapter seam landing on the last page)
            // is applied after the measure pass. PixelCopy must run BEFORE the alpha gate hides
            // the old page: unlike draw(), it copies the real window, so an already-hidden WebView
            // would be captured at 0.01 alpha. The chapter effect reuses this snapshot.
            if (it > 0f) {
                captureChapterSnapshot()
                restorePositioned = false
            }
            // A remote-progress jump can stay in the chapter already on screen, in which case no
            // chapter-load effect consumes pendingScroll. The JS guard keeps this a no-op before injection.
            webView?.evaluateJavascript(
                "window.__kmScrollToFraction && window.__kmScrollToFraction($it)",
                null,
            )
            viewModel.consumeScroll()
        }
    }
    // Never leave the WebView hidden if the position never arrives (load error, dead JS). This
    // backstop must outlast the JS measurement chain (stylesReady 2s cap + imagesReady 3s cap +
    // the 10s hard backstop in kickMeasure, mirroring the iOS 10s global one): a shorter timer
    // reveals the UNRESTORED page 0 mid-wait, which then jumps to the last page once the real
    // restore lands — the "backward turn flashes the chapter start on image chapters" bug
    // (image loads push the chain past 3.6s; a pure-text book never comes close).
    LaunchedEffect(restorePositioned) {
        if (!restorePositioned) {
            delay(12_000)
            restorePositioned = true
        }
    }
    LaunchedEffect(state.error) {
        if (state.error != null) restorePositioned = true
    }
    LaunchedEffect(themeConfig) {
        webView?.evaluateJavascript(
            "window.__kmApplyTheme && window.__kmApplyTheme(${themeConfig.toJs()})",
            null,
        )
    }
    LaunchedEffect(state.bookDtoId, state.currentChapterIndex, webView) {
        val dtoId = state.bookDtoId ?: return@LaunchedEffect
        val chapter = state.chapters.getOrNull(state.currentChapterIndex) ?: return@LaunchedEffect
        // Leaving a failed/pending target through an ordinary chapter seam must not let its text
        // anchor fire when that chapter is visited again later in the same session.
        if (pendingTextAnchorChapter != null && pendingTextAnchorChapter != state.currentChapterIndex) {
            pendingTextAnchor = null
            pendingTextAnchorChapter = null
        }
        // Hide the old chapter while the new one loads and measures: the container's themed
        // background shows through instead of a white flash, and the pagination callback (or
        // the safety timer) reveals the positioned page. A live page leaves a bitmap snapshot
        // of itself first (Koharia's PixelCopy approach adapted to a single WebView — the iOS
        // three-slot deck keeps the old page alive, we cannot), so the user sees the old page
        // until the new one is ready, then an instant swap.
        // A positioned jump may already have captured it in the scroll effect above; never copy
        // the WebView again after that effect has lowered its alpha.
        footnoteNote = null
        // The image dialogs point at resources of the chapter being left: a viewer left open would
        // show the previous chapter's plate over the new one, so both close with the load.
        imageMenuTarget = null
        viewingImage = null
        captureChapterSnapshot()
        webView?.cancelDrawWait()
        revealDrawToken = -1
        restorePositioned = false
        // Page indices belong to the outgoing chapter. Keeping a multi-page text chapter's count
        // on a one-page image chapter sends the first tap to __kmGoToPage, which clamps it back to
        // the same image; only the second tap crosses the seam. Start from a neutral one-page grid
        // and keep turnPage gated until the incoming chapter reports its real measurement.
        pageCount = 1
        currentPage = 0
        lastFraction = pendingScroll ?: 0f
        // The outgoing document may still finish a resize callback; its old load token cannot
        // unlock or lock navigation for the chapter about to load.
        relayoutState = EpubRelayoutState()
        loadToken += 1
        webView?.loadUrl(EpubWeb.pageUrl(dtoId, chapter.href))
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.flushReport() }
    }

    // Immersive mode: hide the system bars while the chrome is hidden and restore them when it is
    // shown (mirrors iOS EpubReaderView .statusBarHidden)
    val view = LocalView.current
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
    // The effect body runs after the composition apply phase, so by then the AndroidView factory
    // has already assigned `webView`: any key derived from it (or any value captured in the body)
    // already sees the NEW instance, and the null -> instance key change then destroys the WebView
    // that was just created (the reader loads into a dead WebView: black screen, no taps). A
    // constant key keeps this effect alive for the whole composition and only destroys the WebView
    // when the reader actually leaves the screen.
    DisposableEffect(Unit) {
        onDispose { webView?.destroy() }
    }

    // Chrome follows the page theme (mirrors the iOS material-adaptive bars): its text and icons
    // are the page's foreground, and on a light page its fill stays the page background (a grey
    // disc on white paper reads heavier than this reader wants). Dark pages cannot keep that fill
    // — a black disc over black text is bare glyphs — so there the fill steps toward the page's
    // foreground and the hairline goes with it. See [readerChromeSurface].
    val chromeSurface = remember(pageBackground, pageContent) {
        readerChromeSurface(pageBackground, pageContent)
    }

    // Overscroll past an edge is a chapter seam in scrolled mode (mirrors the iOS overscroll
    // chapter switch, reached here by dragging beyond the edge instead of panning past the last
    // page). The paged WebView never overscrolls — its seams come from swipes and tap zones.
    val onBottomOverscroll = rememberUpdatedState {
        if (!themeConfig.paged) seamNext()
    }
    val onTopOverscroll = rememberUpdatedState {
        if (!themeConfig.paged) seamPrevious()
    }

    // Volume keys turn pages instead of changing the volume. The WebView takes the window focus on
    // touch, so a Compose preview-key handler would never see the press: the reader registers a
    // window-level handler that MainActivity offers before the view hierarchy (see
    // MainActivity.dispatchKeyEvent) and consumes, leaving the system volume untouched.
    VolumeKeyPagingEffect(
        enabled = readerSettings.volumeButtonPageTurnEnabled &&
            !sheetOpen && !showingEndPage && !showingPreviousPage,
        rtl = rtl,
    ) { page ->
        turnPage(page == VolumeKeyPage.Next)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground),
    ) {
        readerGlassSnapshot?.let { snapshot ->
            Image(
                bitmap = snapshot,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().readerGlassBackdrop(readerGlassBackdrop),
            )
        }
        AndroidView(
            factory = { context ->
                val client = EpubWebViewClient(
                    resolveResource = viewModel::fetchResource,
                    onPageReady = { view ->
                        if (injectedForToken != loadToken) {
                            injectedForToken = loadToken
                            view.evaluateJavascript(EpubJs.injectScript(latestConfig), null)
                            view.evaluateJavascript("window.__kmLoadToken = $loadToken", null)
                            val fraction = pendingScroll
                            pendingScroll = null
                            if (fraction != null && fraction > 0f) {
                                // Queued inside the JS until the measure pass has sized the pages;
                                // the reveal then comes from the pagination callback (safety timer in
                                // the restorePositioned effect covers a dead page)
                                view.evaluateJavascript("window.__kmScrollToFraction($fraction)", null)
                            }
                        }
                    },
                    onNavigate = { href, anchor -> navigateHandler.value(href, anchor) },
                    resolveFont = viewModel::fetchLocalFont,
                )
                createEpubWebView(
                    context,
                    bridge,
                    client,
                    onBottomOverscroll = { onBottomOverscroll.value() },
                    onTopOverscroll = { onTopOverscroll.value() },
                ).also { webView = it }
            },
            update = { view ->
                view.pagedMode = themeConfig.paged
                view.onSwipe = { dx, vx -> swipeHandler.value(dx, vx) }
                view.onWheelTurn = { forward -> turnPage(forward) }
                // Finger-following page drag (the comic pager's feel). MotionEvent deltas are
                // physical px but the paged strip lives in CSS px: with the viewport pinned to
                // the device width at scale 1 the ratio is exactly the screen density.
                val cssDensity = view.resources.displayMetrics.density
                view.onDrag = { dx ->
                    if (themeConfig.paged && relayoutState.navigationAllowed) {
                        view.evaluateJavascript(
                            "window.__kmDragTo && window.__kmDragTo(${dx / cssDensity})",
                            null,
                        )
                    }
                }
                // The WebView's own background paints before the chapter CSS does: without this
                // it flashes white in dark mode on every chapter load
                view.setBackgroundColor(themeConfig.background.toColorInt())
            },
            modifier =
                Modifier
                    .fillMaxSize()
                    // Hidden until the restored page position has been applied (see onPageReady).
                    // 0.01 instead of 0 (the iOS reader does the same): HWUI skips drawing a
                    // zero-alpha view, the WebView's draw functor then never runs, Chromium gets
                    // no BeginFrames and the surface stays FROZEN on the last pre-hide frame —
                    // revealing it flashes that stale frame (the chapter start you turned away
                    // from) for a frame or two. 0.01 is invisible but keeps frames flowing, so
                    // the reveal shows the live, already-restored page.
                    .alpha(if (restorePositioned) 1f else 0.01f),
        )

        // Frozen copy of the previous page: covers the blank WebView window between loadUrl and
        // the positioned reveal, then swaps out INSTANTLY (no crossfade — iOS/readest reveal the
        // new page with a hard cut; a fade makes a backward turn flash the old chapter's first
        // page over the revealed last page). PixelCopy includes the Compose chrome sharing the
        // window, so the snapshot sits ABOVE the live chrome until removal instead of printing
        // a second, slightly offset copy of it.
        if (!restorePositioned) {
            chapterSnapshot?.let { snapshot ->
                Image(
                    bitmap = snapshot,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize().zIndex(1f),
                )
            }
        } else if (chapterSnapshot != null) {
            SideEffect { chapterSnapshot = null }
        }

        if (state.loading) {
            // The WebView JS tap bridge is not injected until the chapter page is ready,
            // so handle taps here to let the chrome toggle while loading
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { toggleChrome() } },
            )
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = pageContent,
            )
        }
        state.error?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = pageContent.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            )
        }

        // Margin notes (mirrors the iOS WebPubInfoOverlay): configurable header/footer slots
        // around the page, reduced to the two "controls" slots while the chrome is up. Pure
        // text — touches fall through to the WebView below.
        if (!showingEndPage && !showingPreviousPage) {
            EpubReadingOverlay(
                prefs = epubOverlay,
                showingControls = chromeShown,
                paged = themeConfig.paged,
                // Mirrors iOS: oneshot shows the book title and hides the series line
                bookTitle = if (book.oneshot) book.title else book.seriesTitle,
                chapterTitle = state.chapters.getOrNull(state.currentChapterIndex)?.title,
                totalProgression = scrub ?: state.totalProgression,
                currentPage = currentPage,
                totalPages = if (themeConfig.paged) pageCount else 0,
                chapterProgressFraction = if (themeConfig.paged) null else lastFraction,
                bookPage = state.bookPageProgress,
                isRtl = rtl || jsDirection == 2,
                textColor = pageContent,
                drawUnderCutout = readerSettings.drawUnderCutout,
            )
        }

        state.remoteProgressOffer?.let { offer ->
            if (!showingEndPage && !showingPreviousPage) {
                EpubRemoteProgressBanner(
                    offer = offer,
                    actionPending = state.remoteProgressActionPending || !restorePositioned,
                    onJump = viewModel::acceptRemoteProgression,
                    onIgnore = viewModel::ignoreRemoteProgression,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                        .padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
                )
            }
        }

        // Floating chrome (mirrors the iOS controlsOverlay): the round close button now sits
        // top-leading (its old top-trailing slot carries the bookmark toggle), and the round
        // quick-actions button stays bottom-trailing with the capsule panel that holds the
        // scrubber, contents, book info, settings and the neighbouring books.
        AnimatedVisibility(
            visible = chromeShown,
            modifier = Modifier.align(Alignment.TopStart),
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                    .padding(top = 8.dp, start = 12.dp),
            ) {
                FloatingChromeButton(
                    onClick = onBack,
                    surface = chromeSurface,
                    backdrop = activeReaderGlassBackdrop,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.epub_close),
                        tint = pageContent,
                    )
                }
            }
        }

        // Bookmark toggle, on the trailing edge the close button used to own. Incognito reading
        // keeps no bookmarks, so the same slot shows the incognito capsule instead of a bookmark
        // button that could not do anything.
        AnimatedVisibility(
            visible = chromeShown,
            modifier = Modifier.align(Alignment.TopEnd),
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                    .padding(top = 8.dp, end = 12.dp),
            ) {
                if (incognito) {
                    // An indicator, not an action: no click target, dimmed like the old bare icon.
                    FloatingChromeButton(
                        onClick = null,
                        surface = chromeSurface,
                        backdrop = activeReaderGlassBackdrop,
                    ) {
                        Icon(
                            Icons.Filled.VisibilityOff,
                            contentDescription = stringResource(R.string.reader_incognito),
                            tint = pageContent.copy(alpha = 0.6f),
                        )
                    }
                } else {
                    FloatingChromeButton(
                        onClick = viewModel::toggleBookmark,
                        surface = chromeSurface,
                        backdrop = activeReaderGlassBackdrop,
                    ) {
                        Icon(
                            imageVector = if (bookmarkedHere) {
                                Icons.Filled.Bookmark
                            } else {
                                Icons.Outlined.BookmarkBorder
                            },
                            contentDescription = stringResource(
                                if (bookmarkedHere) {
                                    R.string.epub_bookmark_remove
                                } else {
                                    R.string.epub_bookmark_add
                                },
                            ),
                            tint = pageContent,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = chromeShown,
            modifier = Modifier.align(Alignment.BottomEnd),
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                    .padding(end = 12.dp, bottom = 16.dp),
            ) {
                // Quick-actions panel (mirrors the iOS quickActionsPanel): trailing-aligned
                // capsules above the menu button; the label leads, the icon trails.
                AnimatedVisibility(
                    visible = quickActionsExpanded,
                    enter = slideInHorizontally { it } + fadeIn(),
                    exit = slideOutHorizontally { it } + fadeOut(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 10.dp),
                    ) {
                        // Total-progress scrubber (the old bottom bar's slider lives in the panel
                        // now, so the reading surface stays chrome-free)
                        val progress = scrub ?: state.totalProgression
                        Box(modifier = Modifier.width(240.dp)) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .readerChromeShadow(chromeSurface, RoundedCornerShape(22.dp))
                                    .readerGlassBlur(activeReaderGlassBackdrop, RoundedCornerShape(22.dp))
                                    .background(
                                        readerGlassTint(chromeSurface.background, activeReaderGlassBackdrop),
                                        RoundedCornerShape(22.dp),
                                    ),
                            )
                            Slider(
                                value = progress,
                                onValueChange = { scrub = it },
                                onValueChangeFinished = {
                                    val fraction = scrub
                                    if (fraction != null) {
                                        // A seek inside the current chapter comes back as a fraction to
                                        // scroll the live page with; a chapter switch is already queued
                                        // in the reader state.
                                        val live = viewModel.seekTo(fraction)
                                        if (live != null) {
                                            webView?.evaluateJavascript(
                                                "window.__kmScrollToFraction($live)",
                                                null,
                                            )
                                        }
                                    }
                                    scrub = null
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = pageContent,
                                    activeTrackColor = pageContent.copy(alpha = 0.78f),
                                    inactiveTrackColor = pageContent.copy(alpha = 0.24f),
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(32.dp)
                                    .padding(horizontal = 12.dp),
                            )
                        }
                        QuickActionCapsule(
                            // The contents capsule doubles as the progress readout (mirrors the
                            // iOS "Contents · 42.3%")
                            text = stringResource(R.string.epub_toc) +
                                " · " + "%.1f%%".format(progress * 100f),
                            icon = Icons.AutoMirrored.Filled.List,
                            surface = chromeSurface,
                            backdrop = activeReaderGlassBackdrop,
                            contentColor = pageContent,
                            onClick = {
                                quickActionsExpanded = false
                                showToc = true
                            },
                        )
                        QuickActionCapsule(
                            text = stringResource(R.string.epub_search_title),
                            icon = Icons.Filled.Search,
                            surface = chromeSurface,
                            backdrop = activeReaderGlassBackdrop,
                            contentColor = pageContent,
                            onClick = {
                                quickActionsExpanded = false
                                viewModel.requestSearch()
                            },
                        )
                        QuickActionCapsule(
                            text = stringResource(R.string.epub_book_info),
                            icon = Icons.Outlined.Info,
                            surface = chromeSurface,
                            backdrop = activeReaderGlassBackdrop,
                            contentColor = pageContent,
                            onClick = {
                                quickActionsExpanded = false
                                showDetailSheet = true
                            },
                        )
                        QuickActionCapsule(
                            text = stringResource(R.string.reader_settings_title),
                            icon = Icons.Filled.Settings,
                            surface = chromeSurface,
                            backdrop = activeReaderGlassBackdrop,
                            contentColor = pageContent,
                            onClick = {
                                quickActionsExpanded = false
                                showSettings = true
                            },
                        )
                        // Neighbouring books (the old overflow menu entries): the read list order,
                        // else the series; another reader takes over through onOpenBook. Both
                        // sides resume on their own progress, never on the end page.
                        state.adjacent.previous?.let { previous ->
                            QuickActionCapsule(
                                text = stringResource(R.string.reader_menu_previous_book),
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                surface = chromeSurface,
                                backdrop = activeReaderGlassBackdrop,
                                contentColor = pageContent,
                                onClick = {
                                    quickActionsExpanded = false
                                    viewModel.flushReport()
                                    onOpenBook(previous, false)
                                },
                            )
                        }
                        state.adjacent.next?.let { next ->
                            QuickActionCapsule(
                                text = stringResource(R.string.reader_menu_next_book),
                                icon = Icons.AutoMirrored.Filled.ArrowForward,
                                surface = chromeSurface,
                                backdrop = activeReaderGlassBackdrop,
                                contentColor = pageContent,
                                onClick = {
                                    quickActionsExpanded = false
                                    viewModel.flushReport()
                                    onOpenBook(next, false)
                                },
                            )
                        }
                    }
                }
                FloatingChromeButton(
                    onClick = { quickActionsExpanded = !quickActionsExpanded },
                    surface = chromeSurface,
                    backdrop = activeReaderGlassBackdrop,
                ) {
                    Icon(
                        if (quickActionsExpanded) Icons.Filled.Close else Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.epub_quick_actions),
                        tint = pageContent,
                    )
                }
            }
        }

        // Return pill for explicit jumps (mirrors the iOS return button): after jumping through the
        // contents, a bookmark, the progress slider or an in-book link, a floating pill offers the
        // trip back to where the jump started. Three ordinary page turns expire the pending stack,
        // so the pill disappears once the reader has moved on.
        //
        // It is the only affordance on screen after a jump, so it takes the prominent surface (a
        // deeper fill and a heavier hairline on a dark page, the heavier hairline alone on a light
        // one) plus a larger label and icon. At the chrome's 10% step the pill was the page colour
        // with a hairline on it — on a dark page that reads as loose text, not as a capsule.
        if (positionStack.isNotEmpty() && !showingEndPage && !showingPreviousPage) {
            val returnSurface = remember(pageBackground, pageContent) {
                readerChromeSurface(pageBackground, pageContent, prominent = true)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                    .padding(start = 16.dp, bottom = 16.dp)
                    .readerChromeShadow(returnSurface, CircleShape)
                    .readerGlassBlur(activeReaderGlassBackdrop, CircleShape)
                    .background(readerGlassTint(returnSurface.background, activeReaderGlassBackdrop), CircleShape)
                    .border(1.dp, returnSurface.border, CircleShape)
                    .clickable {
                        val target = viewModel.returnToPreviousPosition() ?: return@clickable
                        // A jump inside the chapter already on screen cannot be performed by the
                        // view model (selecting the current chapter never reloads it), so the live
                        // page scrolls back instead — same split as jumpToBookmark.
                        if (target.chapterIndex == state.currentChapterIndex) {
                            webView?.evaluateJavascript(
                                "window.__kmScrollToFraction(${target.chapterFraction})",
                                null,
                            )
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = pageContent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = stringResource(R.string.epub_end_return),
                    color = pageContent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Note bubble (replaces the old "jump to the note, return chip back" behaviour for
        // references whose body is in the same file; the chip above still serves the cross-file
        // ones, which the page JS cannot extract). Dismissal is the Popup's own: back press and a
        // tap outside both route to onDismiss, so it folds before the chrome or the reader does.
        footnoteNote?.let { note ->
            EpubFootnotePopup(
                note = note,
                themeConfig = themeConfig,
                pageBackground = pageBackground,
                contentColor = pageContent,
                fetchResource = viewModel::fetchResource,
                onDismiss = { footnoteNote = null },
                onFollowLink = { href, fragment ->
                    footnoteNote = null
                    navigateHandler.value(EpubWeb.hrefFromUrl(href) ?: href, fragment)
                },
            )
        }

        // Long-press image menu. It replaces the "tapping a full-page illustration does nothing"
        // dead end: view opens the full-screen zoomable viewer, save writes the same bytes the
        // page painted into Pictures/KMReader. The dialog closes itself before running either
        // action (see EpubImageMenuDialog), so a failure never leaves the menu stacked behind.
        imageMenuTarget?.let { target ->
            EpubImageMenuDialog(
                target = target,
                onView = { viewingImage = target },
                onSave = {
                    val needsGrant = EpubImageSaver.requiresLegacyPermission() &&
                        ContextCompat.checkSelfPermission(
                            hostContext,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        ) != PackageManager.PERMISSION_GRANTED
                    if (needsGrant) {
                        pendingImageSave = target
                        storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        saveImageToGallery(target)
                    }
                },
                onDismiss = { imageMenuTarget = null },
            )
        }

        viewingImage?.let { target ->
            EpubImageViewerDialog(
                target = target,
                fetchResource = viewModel::fetchResource,
                onDismiss = { viewingImage = null },
            )
        }

        // System back dismisses a transition page before leaving the reader (the old end page's
        // "Return" button role); with the bars up it folds the chrome first (readest-style
        // back-key interception), so an accidental back never drops the book outright.
        BackHandler(enabled = showingEndPage) { showingEndPage = false }
        BackHandler(enabled = showingPreviousPage) { showingPreviousPage = false }
        BackHandler(enabled = chromeVisible && !showingEndPage && !showingPreviousPage) {
            chromeVisible = false
            quickActionsExpanded = false
        }
        // With the panel open, back folds the panel first (it is composed last, so it wins)
        BackHandler(enabled = quickActionsExpanded && chromeVisible) { quickActionsExpanded = false }

        // End page (mirrors the DIVINA end-page cell): the current book's card on the leading
        // side, the next book (or the caught-up state) trailing, so finishing a book rolls
        // straight into the next one. A swipe past the bottom of the last chapter opens it.
        if (showingEndPage) {
            ReaderEndPage(
                book = book,
                adjacent = state.adjacent,
                unreadCount = null,
                relationTitle = state.readListName ?: book.seriesTitle,
                isRtl = rtl,
                contentColor = pageContent,
                onOpenNext = { nextBook ->
                    viewModel.flushReport()
                    onOpenBook(nextBook, false)
                },
                onRetry = viewModel::retryAdjacent,
                onClose = onBack,
                // Tapping the current book's card returns into it (the old page's "Return")
                onOpenPrevious = { showingEndPage = false },
                modifier = Modifier
                    .fillMaxSize()
                    .background(pageBackground)
                    // Swallow taps so they cannot reach the WebView behind the end page
                    .pointerInput(Unit) { detectTapGestures { } },
            )
        }

        // Previous-book transition page (mirror image of the end page): a swipe past the top of
        // chapter 0 offers the previous book; its "next" side is this book and dismisses back
        // into it (mirrors the DIVINA PreviousEnd cell).
        val adjacentPrevious = state.adjacent.previous
        if (showingPreviousPage && adjacentPrevious != null) {
            ReaderEndPage(
                book = adjacentPrevious,
                adjacent = ReaderAdjacentBooks(next = book, loaded = true),
                unreadCount = null,
                relationTitle = state.readListName ?: adjacentPrevious.seriesTitle,
                isRtl = rtl,
                contentColor = pageContent,
                onOpenNext = { showingPreviousPage = false },
                onRetry = viewModel::retryAdjacent,
                onClose = onBack,
                onOpenPrevious = {
                    viewModel.flushReport()
                    onOpenBook(adjacentPrevious, false)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(pageBackground)
                    .pointerInput(Unit) { detectTapGestures { } },
            )
        }
    }

    if (showSettings) {
        val serverFontLabel = stringResource(R.string.fonts_server)
        val downloadedLabel = stringResource(R.string.fonts_downloaded)
        EpubSettingsSheet(
            settings = epubSettings,
            onSettingsChange = { new -> settingsViewModel.updateEpub { new } },
            common = readerSettings,
            onCommonUpdate = { transform -> settingsViewModel.update(transform) },
            customFonts = downloadedFamilies.sorted().map { family ->
                CustomFont(
                    id = family.hashCode(),
                    name = family,
                    fileName = serverFontLabel,
                    sizeLabel = downloadedLabel,
                )
            },
            onOpenCustomFonts = {
                showSettings = false
                showCustomFonts = true
            },
            overlay = epubOverlay,
            onOverlayChange = { new -> settingsViewModel.updateEpubOverlay { new } },
            onDismiss = { showSettings = false },
        )
    }
    if (showCustomFonts) {
        // Full-page overlay inside the reader (mirrors the AppRoot SettingsPage full-page route;
        // there is no cross-screen navigation available and the reader stays on top of the stack)
        CustomFontsScreen(onBack = {
            showCustomFonts = false
            viewModel.refreshFonts()
            showSettings = true
        })
    }
    if (searchCacheState.visible) {
        EpubSearchCacheDialog(
            state = searchCacheState,
            onCache = { viewModel.cacheBookForSearch(book) },
            onDismiss = viewModel::dismissSearchCachePrompt,
        )
    }
    if (showSearch) {
        EpubSearchSheet(
            state = searchState,
            onQueryChange = viewModel::onSearchQueryChange,
            onSelect = { result -> jumpToSearchResult(result) },
            onDismiss = viewModel::dismissSearch,
        )
    }
    if (showToc) {
        EpubChapterSheet(
            chapters = state.chapters,
            toc = state.toc,
            currentIndex = state.currentChapterIndex,
            bookmarks = bookmarks,
            onBookmarkJump = { bookmark -> jumpToBookmark(bookmark) },
            onBookmarkDelete = { bookmark -> viewModel.deleteBookmark(bookmark.id) },
            onJump = { index, anchor ->
                showToc = false
                pendingTextAnchor = null
                pendingTextAnchorChapter = null
                if (index == state.currentChapterIndex && anchor != null) {
                    // The toc entry lives in the file already on screen: "jumping" to that
                    // chapter would be a silent no-op (selectChapter with an unchanged index
                    // never reloads), so move inside the current page box instead. The anchor
                    // is an element id, which __kmGoToAnchor resolves to the column it starts in.
                    // Still an explicit jump, so the return chip gets the origin.
                    viewModel.recordPositionForReturn()
                    webView?.evaluateJavascript(
                        "window.__kmGoToAnchor(${JSONObject.quote(anchor)})",
                        null,
                    )
                } else {
                    // Different file: hand the anchor to the measure pass of the newly loaded
                    // chapter (the same slot in-book links use), then switch chapters — which
                    // records the origin for the return chip.
                    pendingAnchor = anchor
                    pendingAnchorChapter = index
                    viewModel.goToChapter(index)
                }
            },
            onDismiss = { showToc = false },
        )
    }
    if (showDetailSheet) {
        ReaderDetailSheet(
            book = book,
            onDismiss = { showDetailSheet = false },
            onVisitSeries = onVisitSeries,
            onOpenReadList = onOpenReadList,
            onBrowseFilter = onBrowseFilter,
            onBrowseSeriesFilter = onBrowseSeriesFilter,
        )
    }
}

/**
 * A page-only bitmap for blur sampling. Unlike the Window PixelCopy used for chapter transitions,
 * this excludes Compose controls and never gets presented as the reading page itself, so Chromium's
 * software-layout differences cannot create a visible page jump. Quarter size is sufficient for blur.
 */
private fun EpubScrollWebView.takeBlurSnapshot(): ImageBitmap? {
    if (width <= 0 || height <= 0) return null
    return runCatching {
        val bitmap = createBitmap((width / 4).coerceAtLeast(1), (height / 4).coerceAtLeast(1))
        val canvas = Canvas(bitmap).apply { scale(0.25f, 0.25f) }
        draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()
}

/**
 * Freeze the actual on-screen page for the chapter-load window.
 *
 * WebView.draw() into a software bitmap is NOT equivalent: it asks Chromium to render again and
 * can produce a different multicol margin collapse than the hardware frame (the old page visibly
 * gains a heading's top margin when the snapshot appears). PixelCopy reads the window's existing
 * pixels instead. The copy is cropped to this view and must be requested before the alpha gate
 * hides it; callers in the scroll/chapter effects preserve that ordering.
 */
private suspend fun EpubScrollWebView.takeSnapshot(): ImageBitmap? {
    if (width <= 0 || height <= 0) return null
    val activity = context as? Activity ?: return null
    val location = IntArray(2)
    getLocationInWindow(location)
    val source = Rect(location[0], location[1], location[0] + width, location[1] + height)
    val bitmap = createBitmap(width, height)
    return try {
        suspendCancellableCoroutine { continuation ->
            PixelCopy.request(
                activity.window,
                source,
                bitmap,
                { result ->
                    if (continuation.isActive) {
                        continuation.resume(
                            if (result == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null,
                        )
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * Round chrome button on a tinted disc (mirrors the iOS ReaderControlButtonStyle circle).
 *
 * The disc's fill is [surface]: the page colour on a light page, a step off it on a dark one —
 * a disc painted in the page colour is invisible there (see [readerChromeSurface]).
 *
 * A null [onClick] renders the same disc as a status indicator instead of a button: the chrome
 * carries one non-interactive capsule (the incognito marker) that must not look like a control.
 */
@Composable
private fun FloatingChromeButton(
    onClick: (() -> Unit)?,
    surface: ReaderChromeSurface,
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            // Outer-only shadow follows the circular disc without showing through its fill.
            .readerChromeShadow(surface, CircleShape)
            .readerGlassBlur(backdrop, CircleShape)
            .background(readerGlassTint(surface.background, backdrop), CircleShape)
            .border(1.dp, surface.border, CircleShape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    // Inert, but still swallows the tap: this disc sits inside the top-trailing
                    // page-turn zone, so letting it fall through would turn the page.
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                },
            ),
    ) {
        content()
    }
}

/** Capsule of the quick-actions panel (mirrors the iOS quickActionButton: label leads, icon trails). */
@Composable
private fun QuickActionCapsule(
    text: String,
    icon: ImageVector,
    surface: ReaderChromeSurface,
    backdrop: LayerBackdrop?,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .readerChromeShadow(surface, CircleShape)
            .readerGlassBlur(backdrop, CircleShape)
            .background(readerGlassTint(surface.background, backdrop), CircleShape)
            .border(1.dp, surface.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = contentColor)
        Spacer(Modifier.width(8.dp))
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
    }
}

/** Flattened toc row (path identifies the expanded state, depth drives the indentation). */
private data class TocRow(
    val link: EpubLinkDto,
    val path: String,
    val depth: Int,
    val hasChildren: Boolean,
)

private fun flattenToc(
    links: List<EpubLinkDto>,
    expanded: Set<String>,
    pathPrefix: String,
    depth: Int,
    out: MutableList<TocRow>,
) {
    links.forEachIndexed { index, link ->
        val path = if (pathPrefix.isEmpty()) "$index" else "$pathPrefix/$index"
        val children = link.children.orEmpty()
        out += TocRow(link, path, depth, children.isNotEmpty())
        if (children.isNotEmpty() && path in expanded) {
            flattenToc(children, expanded, path, depth + 1, out)
        }
    }
}

private fun tocContainsHref(href: String, links: List<EpubLinkDto>): Boolean =
    links.any { EpubHref.matches(it.href, href) || tocContainsHref(href, it.children.orEmpty()) }

/** Containers holding the current entry are expanded by default (mirrors the DisclosureGroup init in EpubTocSheetView). */
private fun initialTocExpanded(
    links: List<EpubLinkDto>,
    currentHref: String?,
    pathPrefix: String = "",
    into: MutableSet<String> = mutableSetOf(),
): Set<String> {
    if (currentHref == null) return into
    links.forEachIndexed { index, link ->
        val path = if (pathPrefix.isEmpty()) "$index" else "$pathPrefix/$index"
        val children = link.children.orEmpty()
        if (children.isNotEmpty() && tocContainsHref(currentHref, children)) {
            into += path
            initialTocExpanded(children, currentHref, path, into)
        }
    }
    return into
}

private fun firstDescendantHref(link: EpubLinkDto): String? =
    link.href ?: link.children.orEmpty().firstNotNullOfOrNull(::firstDescendantHref)

/**
 * `#fragment` of a manifest/toc href, URL-decoded (null when the href carries none).
 *
 * A toc entry usually points at a section *inside* a spine file (`text00005.html#CHP5-1-3`), and
 * many books pack dozens of entries into one file — 卡拉马佐夫兄弟 puts 28 of its 119 entries in a
 * single 372-page file. Dropping the fragment collapses every one of them onto the file's first
 * page, which is what "章节跳转不对" looks like.
 */
private fun hrefAnchorFragment(href: String): String? {
    val raw = href.substringAfter('#', "")
    if (raw.isEmpty()) return null
    val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    return decoded.ifEmpty { null }
}

/** Manifest toc sheet (mirrors EpubTocSheetView: hierarchical indentation, expandable containers, bookmark highlight on the current entry). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpubChapterSheet(
    chapters: List<EpubChapter>,
    toc: List<EpubLinkDto>,
    currentIndex: Int,
    bookmarks: List<EpubBookmark>,
    onBookmarkJump: (EpubBookmark) -> Unit,
    onBookmarkDelete: (EpubBookmark) -> Unit,
    onJump: (Int, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Contents is the tab the sheet opens on; bookmarks are one tap away instead of a second sheet
    var tab by remember { mutableIntStateOf(0) }
    val currentHref = chapters.getOrNull(currentIndex)?.href
    var expanded by remember { mutableStateOf(initialTocExpanded(toc, currentHref)) }
    val rows = remember(toc, expanded) {
        mutableListOf<TocRow>().also { flattenToc(toc, expanded, "", 0, it) }
    }
    // Open scrolled to the current entry, roughly centred (mirrors the iOS ScrollViewReader
    // scrollTo(currentLink, anchor: .center) and readest's scrollToIndex align:center)
    val listState = rememberLazyListState()
    val tocCenterOffset = with(LocalDensity.current) { -180.dp.roundToPx() }
    LaunchedEffect(Unit) {
        val target = if (rows.isEmpty()) {
            currentIndex
        } else {
            rows.indexOfFirst { it.link.href != null && EpubHref.matches(it.link.href, currentHref ?: "") }
        }
        if (target > 0) listState.scrollToItem(target, tocCenterOffset)
    }

    fun jumpTo(link: EpubLinkDto) {
        val href = firstDescendantHref(link) ?: return
        val index = chapters.indexOfFirst { EpubHref.matches(it.href, href) }
        // Carry the fragment: the entry names a section inside the file, and files are routinely
        // shared by several entries (see hrefAnchorFragment). Null keeps the plain chapter jump.
        if (index >= 0) onJump(index, hrefAnchorFragment(href))
    }

    AppModalDialog(onDismissRequest = onDismiss) {
        // Tabs double as the sheet header (no separate title line: the sheet is a navigation
        // surface, and both tabs name what they hold)
        PrimaryTabRow(
            selectedTabIndex = tab,
            containerColor = Color.Transparent,
            divider = { HorizontalDivider() },
        ) {
            Tab(
                selected = tab == 0,
                onClick = { tab = 0 },
                text = { Text(stringResource(R.string.epub_toc), maxLines = 1) },
            )
            Tab(
                selected = tab == 1,
                onClick = { tab = 1 },
                text = { Text(stringResource(R.string.epub_bookmarks), maxLines = 1) },
            )
        }
        if (tab == 1) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                if (bookmarks.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.epub_bookmarks_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 24.dp),
                        )
                    }
                } else {
                    items(bookmarks.size, key = { position -> bookmarks[position].id }) { position ->
                        val bookmark = bookmarks[position]
                        BookmarkEntryRow(
                            title = bookmark.chapterTitle.ifBlank { "#${bookmark.chapterIndex + 1}" },
                            progress = bookmark.totalProgression,
                            onClick = { onBookmarkJump(bookmark) },
                            onDelete = { onBookmarkDelete(bookmark) },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        } else {
            // Dialog card bounds the height, so the toc list just takes the remaining space below
            // the tabs and scrolls inside the card.
            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                if (rows.isEmpty()) {
                    // Missing toc: fall back to a flat readingOrder list
                    items(chapters.size) { index ->
                        val chapter = chapters[index]
                        val current = index == currentIndex
                        TocEntryRow(
                            title = chapter.title,
                            depth = 0,
                            hasChildren = false,
                            expanded = false,
                            isCurrent = current,
                            onClick = { onJump(index, null) },
                            onToggle = {},
                        )
                    }
                } else {
                    items(rows.size) { index ->
                        val row = rows[index]
                        val isCurrent = EpubHref.matches(row.link.href, currentHref)
                        TocEntryRow(
                            title = row.link.title ?: row.link.href ?: "",
                            depth = row.depth,
                            hasChildren = row.hasChildren,
                            expanded = row.path in expanded,
                            isCurrent = isCurrent,
                            onClick = { jumpTo(row.link) },
                            onToggle = {
                                expanded = if (row.path in expanded) {
                                    expanded - row.path
                                } else {
                                    expanded + row.path
                                }
                            },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/** One bookmark in the sheet: chapter title, whole-book progress, jump on tap, delete trailing. */
@Composable
private fun BookmarkEntryRow(
    title: String,
    progress: Float,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Bookmark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
            )
            Text(
                "%.1f%%".format(progress * 100f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.epub_bookmark_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Single toc row: indent by depth, container shows expand toggle, current shows bookmark. */
@Composable
private fun TocEntryRow(
    title: String,
    depth: Int,
    hasChildren: Boolean,
    expanded: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = (20 + depth * 16).dp, end = 8.dp)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isCurrent) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            fontWeight = if (isCurrent) FontWeight.Bold else null,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (isCurrent) {
            Icon(
                Icons.Filled.Bookmark,
                contentDescription = stringResource(R.string.epub_toc_current),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(18.dp),
            )
        }
        if (hasChildren) {
            IconButton(onClick = onToggle) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ChevronRight,
                    contentDescription = if (expanded) {
                        stringResource(R.string.epub_collapse)
                    } else {
                        stringResource(R.string.epub_expand)
                    },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** EpubReaderSettings → WebView injected config (theme colors mirror the iOS ReaderTheme hexes). */
private fun mapEpubThemeConfig(
    settings: EpubReaderSettings,
    dark: Boolean,
    fontCss: String?,
    rtl: Boolean = false,
    viewportWidthDp: Int = 0,
    readingProgression: String? = null,
    pageInsets: EpubPageInsets = EpubPageInsets(),
): EpubThemeConfig {
    // Every family resolves to a light/dark pair, like the iOS ReaderTheme light*/dark* cases —
    // the old mapping had grey placeholders for sepia/green and a mixed-up quiet pair.
    val (background, foreground) = when (normalizeEpubTheme(settings.theme)) {
        EPUB_THEME_QUIET -> if (dark) "#1E1E1E" to "#BDBDBD" else "#FAFAFA" to "#111111"
        EPUB_THEME_SEPIA -> if (dark) "#382E25" to "#E3D5C1" else "#F4ECD8" to "#5C4A37"
        EPUB_THEME_INK_GREEN -> if (dark) "#1B261B" to "#D1E0D1" else "#C7EDCC" to "#1A3A1F"
        else -> if (dark) "#000000" to "#E0E0E0" else "#FFFFFF" to "#000000"
    }
    val fontFamily = when (normalizeEpubTypeface(settings.typeface)) {
        EPUB_TYPEFACE_PUBLISHER -> ""
        EPUB_TYPEFACE_SYSTEM -> "serif"
        else -> cssFontFamilyValue(settings.typeface)
    }
    return EpubThemeConfig(
        background = background,
        foreground = foreground,
        fontSizePx = settings.fontSizeSp.toInt().coerceIn(12, 32),
        fontFamily = fontFamily,
        lineHeight = settings.lineHeight,
        marginHPx = (settings.margins * 24f).toInt().coerceIn(8, 64),
        publisherStyles = settings.publisherStyles,
        fontCss = fontCss,
        rtl = rtl,
        // Manifest-declared vertical (ttb/btt): forces writing-mode even when the publisher
        // styles omit it. Content-declared vertical is detected in the page JS instead.
        vertical = readingProgression?.lowercase() in listOf("ttb", "btt"),
        paged = normalizeEpubFlowStyle(settings.flowStyle) == EPUB_FLOW_PAGED,
        colCount = when (normalizeEpubColumns(settings.columns)) {
            EPUB_COLUMNS_DUAL -> 2
            // Mirrors the iOS resolvedReadiumColumnCount auto rule: paged-only, 900dp wide
            // viewport or wider gets two columns (tablets, landscape, desktop windows)
            EPUB_COLUMNS_AUTO -> if (viewportWidthDp >= 900) 2 else 1
            else -> 1
        },
        // The slider is 0..1 (0.4 = regular); the CSS weight steps by 100 (mirrors the iOS
        // EpubThemePreferences font-weight mapping)
        fontWeight = (100 + (settings.fontWeight * 8f).roundToInt() * 100).coerceIn(100, 900),
        animatePageTurns = settings.animatePageTurns,
        insetVPx = pageInsets.topVPx,
        insetBottomVPx = pageInsets.bottomVPx,
        insetLeftVPx = pageInsets.leftVPx,
        insetRightVPx = pageInsets.rightVPx,
        // Every family resolves to a light/dark pair, so "dark theme" is exactly the dark slot
        // being active — drives the JS dark-mode overrides (links, hard-coded colors,
        // publisher light backgrounds, images).
        darkTheme = dark,
    )
}

/** CSS font-family value (mirrors the original cssFontFamilyValue: quoted when it contains spaces or quotes). */
private fun cssFontFamilyValue(name: String): String =
    if (name.any { it == ' ' || it == '"' }) {
        "\"${name.replace("\"", "\\\"")}\""
    } else {
        name
    }
