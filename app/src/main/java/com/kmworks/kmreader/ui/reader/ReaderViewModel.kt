package com.kmworks.kmreader.ui.reader

import android.content.Context
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.data.ContentChangeBus
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.AdjacentBooksResolver
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ImageCacheStore
import com.kmworks.kmreader.core.data.ReaderAdjacentBooks
import com.kmworks.kmreader.core.data.ReaderReadListContext
import com.kmworks.kmreader.core.data.ReaderRepository
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.download.DownloadKind
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.download.OfflineLibrary
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.MangaTranslationService
import com.kmworks.kmreader.core.mangatranslation.TranslationState
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.inference.MangaModelLibrary
import com.kmworks.kmreader.core.mangatranslation.inference.ModelManager
import com.kmworks.kmreader.core.mangatranslation.model.PageTranslationKey
import com.kmworks.kmreader.core.mangatranslation.model.MangaTranslationLanguage
import com.kmworks.kmreader.core.mangatranslation.model.TranslationPreferences
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import com.kmworks.kmreader.core.mangatranslation.model.cacheSignature
import com.kmworks.kmreader.core.mangatranslation.model.modelSignature
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.instanceStorageKey
import com.kmworks.kmreader.core.pdf.PdfOutlineReader
import com.kmworks.kmreader.core.reader.ReaderManifestToc
import com.kmworks.kmreader.core.reader.ReaderPageTocProfile
import com.kmworks.kmreader.core.reader.ReaderTocEntry
import com.kmworks.kmreader.core.reader.buildReaderTocFromPdfOutline
import com.kmworks.kmreader.core.reader.pickBookNavigationList
import com.kmworks.kmreader.core.reader.readerPageTocProfile
import com.kmworks.kmreader.core.reading.OfflineProgressResolver
import com.kmworks.kmreader.core.reading.OfflineProgressStore
import com.kmworks.kmreader.core.reading.ReadListReadingService
import com.kmworks.kmreader.core.reading.ResolvedReadingProgress
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.core.settings.DivinaSettingsStore
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.PageDimensionFallback
import com.kmworks.kmreader.data.ReaderPage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** Three-state page list (no fake-data fallback; failures go to the error state with retry). */
enum class ReaderPagesStatus { Loading, Ready, Error }

data class ReaderTranslationConfiguration(
    val preferences: TranslationPreferences = TranslationPreferences(),
    /** Credentials are blanked: key rotation alone must not force retranslation of identical output config. */
    val providers: List<TranslationProvider> = emptyList(),
    val seriesLanguage: String? = null,
    val metadataLines: List<String> = emptyList(),
)

/** A per-book reader override outranks both global switches; null inherits their automatic policy. */
internal fun resolveAutoTranslationEnabled(
    globallyEnabled: Boolean,
    automatic: Boolean,
    bookOverride: Boolean?,
    overrideResolved: Boolean = true,
): Boolean {
    if (!overrideResolved) return false
    return when (bookOverride) {
        true -> true
        false -> false
        null -> globallyEnabled && automatic
    }
}

data class ReaderUiState(
    val status: ReaderPagesStatus = ReaderPagesStatus.Loading,
    /** The book these pages belong to (the reader stays open across books, so the screen keeps them apart). */
    val bookId: Int? = null,
    /** Real pages (width/height from PageDto; a measured ratio may fill in unknown dimensions). */
    val pages: List<ReaderPage> = emptyList(),
    /**
     * Bumped when a measured ratio changes the page geometry, so the screen can re-anchor its pager
     * on the cell it was showing. Layout/solo-page changes regenerate cells without touching this.
     */
    val dimensionsVersion: Int = 0,
    /** Komga id of the current book (null when unmapped; pages unavailable). */
    val bookDtoId: String? = null,
    /**
     * Server page number to resume from (mirrors the original DivinaReaderView.loadBook:
     * incognito or completed → null to start from page 0; otherwise readProgress.page).
     */
    val initialPage: Int? = null,
    /** The book was in progress when the session started (mirrors the original wasInProgress: the gate's minimum distance relaxes to 1). */
    val wasInProgress: Boolean = false,
    /** Series metadata direction (raw: LEFT_TO_RIGHT/RIGHT_TO_LEFT/VERTICAL/WEBTOON, mirrors SeriesDto.metadata.readingDirection). */
    val seriesDirection: String? = null,
    /** Series' own language metadata, preferred as the OCR/translation source language (iOS parity). */
    val seriesLanguage: String? = null,
    /** Bounded title/author/genre context, sent only when includeMetadata is enabled. */
    val translationMetadataLines: List<String> = emptyList(),
    /** Series unread count (`SeriesDto.booksUnreadCount`) for the end-page "N unread left" line. */
    val unreadCount: Int? = null,
    /** The read list this session continues in (null when it reads in series order). */
    val readListId: String? = null,
    /** Name of [readListId], shown instead of the series title on the end page. */
    val readListName: String? = null,
    /** Adjacent books for the end page (mirrors the original resolveAdjacentBooks result). */
    val adjacent: ReaderAdjacentBooks = ReaderAdjacentBooks(),
    /** In-book TOC (PDF outline or WebPub manifest toc); empty until loaded or when the book has none. */
    val tableOfContents: List<ReaderTocEntry> = emptyList(),
)

/** State of the reader's series / read-list navigation sheet (iOS `DivinaBookNavigationSheetView`). */
data class BookNavigationUiState(
    val bookId: Int? = null,
    val books: List<Book> = emptyList(),
    val loading: Boolean = false,
    val showsSeriesTitle: Boolean = false,
)

/**
 * DIVINA reader: fetches the real page list per Book, progress-resume semantics, solo-page set,
 * and progress reporting (mirrors the gating semantics of the original ReaderProgressRecordingGate).
 */
@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val readerRepository: ReaderRepository,
    private val offlineLibrary: OfflineLibrary,
    private val downloadRepository: DownloadRepository,
    private val actionRepository: ActionRepository,
    private val detailRepository: DetailRepository,
    private val settingsStore: DivinaSettingsStore,
    private val appSettings: AppSettingsStore,
    private val sessionManager: SessionManager,
    private val reachability: ServerReachability,
    private val progressStore: OfflineProgressStore,
    private val readListReadingService: ReadListReadingService,
    private val adjacentBooksResolver: AdjacentBooksResolver,
    /** Application scope: the exit flush must survive this view model being cleared with the page. */
    private val appScope: CoroutineScope,
    /** Holds list refreshes while a reader is open, then posts one reload on close (mirrors iOS). */
    private val contentChangeBus: ContentChangeBus,
    /** Page extraction for On My Device books (archive entry / rasterized PDF page). */
    private val localPageProvider: com.kmworks.kmreader.core.local.content.LocalPageProvider,
    private val mangaTranslationService: MangaTranslationService,
    private val translationSettings: TranslationSettingsStore,
    private val mangaModelManager: ModelManager,
    private val imageCacheStore: ImageCacheStore,
    private val pdfOutlineReader: PdfOutlineReader,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    init {
        contentChangeBus.readerOpened()
        // Release the gate on the scope's completion rather than in onCleared: the ViewModel closes its scope as
        // part of its own teardown, so this fires even on a path where onCleared would be skipped.
        viewModelScope.coroutineContext[Job]?.invokeOnCompletion { contentChangeBus.readerClosed() }
    }

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    /** Solo-page set (server page numbers, persisted per book; mirrors the original soloPagesByBookId). */
    private val _soloPages = MutableStateFlow<Set<Int>>(emptySet())
    val soloPages: StateFlow<Set<Int>> = _soloPages.asStateFlow()

    /** Whether manga translation is enabled for the active instance (settings gate for the reader control). */
    /**
     * Persisted per-book override: null follows the global policy, a set value forces translation
     * on/off for THIS book. The resolved gate prevents auto scheduling before storage is restored.
     */
    private val _translationOverride = MutableStateFlow<Boolean?>(null)
    val translationOverride: StateFlow<Boolean?> = _translationOverride.asStateFlow()
    private val _translationOverrideResolved = MutableStateFlow(false)

    val translationEnabled: StateFlow<Boolean> = combine(
        translationSettings.preferences.map { it.enabled },
        _translationOverride,
    ) { global, override -> override ?: global }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Per-book Translate outranks the global automatic preference; manual translation uses translationEnabled. */
    val autoTranslationEnabled: StateFlow<Boolean> = combine(
        translationSettings.preferences,
        _translationOverride,
        _translationOverrideResolved,
    ) { preferences, override, resolved ->
        resolveAutoTranslationEnabled(preferences.enabled, preferences.autoTranslate, override, resolved)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Restarts visible-page scheduling when any translation-affecting setting or metadata changes. */
    val translationConfiguration: StateFlow<ReaderTranslationConfiguration> = combine(
        translationSettings.preferences,
        translationSettings.providers,
        _uiState.map { it.seriesLanguage to it.translationMetadataLines }.distinctUntilChanged(),
    ) { preferences, providers, seriesContext ->
        ReaderTranslationConfiguration(
            preferences = preferences,
            providers = providers.map { it.copy(apiKey = "") },
            seriesLanguage = seriesContext.first,
            metadataLines = seriesContext.second,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ReaderTranslationConfiguration(),
    )

    /** Per-page translation state, keyed by server page number. */
    private val _translations = MutableStateFlow<Map<Int, TranslationState>>(emptyMap())
    val translations: StateFlow<Map<Int, TranslationState>> = _translations.asStateFlow()

    /** Pages currently showing the translated overlay (tapped through after a successful translation). */
    private val _translationVisible = MutableStateFlow<Set<Int>>(emptySet())
    val translationVisible: StateFlow<Set<Int>> = _translationVisible.asStateFlow()

    /** Per-page dominant edge color of each bubble (ARGB), sampled from the page image (iOS overlay). */
    private val _regionColors = MutableStateFlow<Map<Int, List<Int>>>(emptyMap())
    val regionColors: StateFlow<Map<Int, List<Int>>> = _regionColors.asStateFlow()

    private val translationJobs = ConcurrentHashMap<Int, Job>()

    private var loadedBookId: Int? = null
    /** Instance owning the open book's progress, captured before any reading report is queued. */
    private var readingProgressNamespace: String? = null

    /** Bumped on every load; async work from an older load checks it before touching shared state. */
    private var loadGeneration: Int = 0

    /** Downloaded page images ([DownloadKind.Pages]), keyed by page number. */
    private val localPageFiles = ConcurrentHashMap<Int, File>()

    /** Archive pages extracted on demand ([DownloadKind.Archive]), keyed by page number. */
    private val archivePages = ConcurrentHashMap<Int, File>()

    /**
     * Pages of an On My Device book, extracted from the managed file on demand. Kept apart from
     * [archivePages] because those belong to a downloaded copy of a server book: the two sources can
     * both exist for different books, and mixing them would let a local page answer for a download.
     */
    private val localPages = ConcurrentHashMap<Int, File>()

    /** PDF pages rasterized on demand ([DownloadKind.Pdf] read by the comic reader). */
    private val pdfPages = ConcurrentHashMap<Int, File>()

    /** Download kind of the current book, when it is downloaded (null otherwise). */
    private var localKind: DownloadKind? = null

    /** Zip entry names of the downloaded archive/comic EPUB, keyed by one-based page number. */
    private var localArchiveEntries: Map<Int, String> = emptyMap()

    /** Page numbers listed by the download's saved `/pages` sidecar (comic EPUB reading order). */
    private var localMetadataPageNumbers: List<Int> = emptyList()

    /** Saved page dimensions (`width`/`height` from `/pages` metadata) of the current download, if any. */
    private var localPageDimensions: Map<Int, Pair<Int?, Int?>> = emptyMap()

    /** Page numbers read from a downloaded PDF's own page tree (empty when unreadable/not a PDF). */
    private var localPdfPageNumbers: List<Int> = emptyList()

    /** Keyed by book identity + page, so an old book's in-flight extraction cannot mask a new book's same page. */
    private data class PageExtractionKey(val dtoId: String, val pageNumber: Int)

    private val extractingPages = ConcurrentHashMap.newKeySet<PageExtractionKey>()

    /**
     * Ratios measured on this book (server page number → width/height), the counterpart of the
     * webui's `measuredDims`. Only pages whose server dimensions are null ever land here; cleared
     * on every book change so one book's measurements cannot answer for another.
     */
    private val measuredDims = ConcurrentHashMap<Int, Float>()

    /**
     * Look-ahead probes derive local pages in the background. PDF derivation renders a 1600px
     * bitmap and JPEG-encodes it, so it gets a smaller budget than archive/EPUB extraction (which
     * only streams one entry to disk). Both are kept off the on-screen page's path.
     */
    private val pdfProbeSemaphore = Semaphore(PROBE_CONCURRENCY_PDF)
    private val archiveProbeSemaphore = Semaphore(PROBE_CONCURRENCY_NON_PDF)

    /** Format of the open On My Device book, resolved once per load so probePage stays synchronous. */
    @Volatile
    private var localBookIsPdf: Boolean = false

    /**
     * Bumped whenever a page becomes readable from disk. Compose reads it in [pageImageUrl], so the
     * image that was waiting on a background archive extraction recomposes with its local file.
     */
    private val localPageVersion = mutableIntStateOf(0)

    /** The read list this session continues in, resolved once per session so continuing keeps the order. */
    private var sessionReadListContext: ReaderReadListContext? = null

    /** Book currently being loaded (used as the fallback row of Book Navigation before full list lands). */
    private var currentUiBook: Book? = null

    /** Per-book TOC cache keyed by "<namespace>|<bookDtoId>" (iOS tableOfContentsByBookId). */
    private val tocCache = ConcurrentHashMap<String, List<ReaderTocEntry>>()

    private val _bookNavigation = MutableStateFlow(BookNavigationUiState())
    val bookNavigation: StateFlow<BookNavigationUiState> = _bookNavigation.asStateFlow()
    private var bookNavigationJob: Job? = null

    /** Incognito reading: skips progress reporting. */
    var incognito: Boolean = false

    /** Page-turn threshold for recording progress (mirrors the original AppConfig.progressRecordingThreshold, takes effect immediately from the settings page). */
    @Volatile
    private var progressThreshold: Int = ReaderProgressRecordingGate.THRESHOLD

    init {
        viewModelScope.launch {
            appSettings.progressRecordingThreshold.collect { progressThreshold = it }
        }
    }

    /**
     * Loads the page list + progress resume + series direction; idempotent for repeated calls with the same book.
     *
     * [readListStableId] is the read list the book was opened from (null from everywhere else): it wins over
     * the implicit "a read list the user is reading contains this book" resolution, the same precedence the
     * original ReaderPresentationManager applies.
     *
     * [startAtEnd] lands on the last page instead of the resume page. No caller uses it for the backward
     * seam any more (that one resumes the previous book's own progress, so walking back does not record the
     * book as finished); it is kept for entries that really mean "the end of this book".
     */
    fun load(
        book: Book,
        readListStableId: Int? = null,
        startAtEnd: Boolean = false,
        knownDtoId: String? = null,
    ) {
        if (loadedBookId == book.id) return
        // Release the previous book's cached PdfRenderer synchronously, before any new load coroutine
        // can call holderFor: onCleared only closes the final book, so a PDF -> CBZ switch would
        // otherwise leave the first PDF's holder (and file descriptor) open in the singleton forever.
        // closePdf is an idempotent no-op when that book has no cached holder.
        _uiState.value.bookDtoId?.let { previousDtoId ->
            runCatching { offlineLibrary.closePdf(previousDtoId) }
        }
        loadedBookId = book.id
        currentUiBook = book
        // Translation state is keyed by page number; a different book must never show this one's boxes.
        translationJobs.values.forEach { it.cancel() }
        translationJobs.clear()
        _translations.value = emptyMap()
        _translationVisible.value = emptySet()
        _regionColors.value = emptyMap()
        _translationOverride.value = null
        _translationOverrideResolved.value = false
        readingProgressNamespace = null
        val generation = ++loadGeneration
        // Local page indexes are per book; a sibling opened through the reader must not reuse them.
        localPageFiles.clear()
        archivePages.clear()
        pdfPages.clear()
        localPages.clear()
        localArchiveEntries = emptyMap()
        localMetadataPageNumbers = emptyList()
        localPageDimensions = emptyMap()
        localPdfPageNumbers = emptyList()
        localKind = null
        measuredDims.clear()
        localBookIsPdf = false
        // Solo pages belong to the previous book; keeping them until the new read resolves shows
        // (and lets actions apply) the old book's solo set, and a failed read would leave it forever.
        _soloPages.value = emptySet()
        // Reset progress-gate state on book change (mirrors the original rebuilding the gate on every loadBook)
        sessionStartPage = null
        hasRecordedProgress = false
        lastReportedPage = 0
        lastSettledPage = 0
        // Restored reader route after process death: the in-memory stable-id registry is gone, so
        // claim the saved stable id (evicting any colliding DTO) and register the DTO mapping again
        // before any sibling/detail lookup needs it. The saved id wins over a mapping the registry
        // may already hold for a different DTO that took the same id while restoring.
        val dtoId = knownDtoId?.also { dto ->
            if (DetailIdRegistry.bookDtoId(book.id) != dto) {
                StableIds.claimBook(book.id, dto)
                DetailIdRegistry.registerBook(book.id, dto)
            }
        } ?: readerRepository.bookDtoId(book.id)
        if (dtoId == null) {
            _uiState.value = ReaderUiState(status = ReaderPagesStatus.Error, bookId = book.id)
            return
        }
        _uiState.value = ReaderUiState(
            status = ReaderPagesStatus.Loading,
            bookId = book.id,
            bookDtoId = dtoId,
        )
        // A newer load (or a return to a book with the same dto id after another book) makes this
        // coroutine's remaining work stale even when the dto id matches again.
        fun isCurrent(): Boolean = generation == loadGeneration && _uiState.value.bookDtoId == dtoId
        viewModelScope.launch {
            val restoredOverride = runCatching {
                translationSettings.bookTranslationOverride(dtoId)
            }.getOrDefault(null)
            if (!isCurrent()) return@launch
            // A user tap during restoration wins over the older stored value.
            if (!_translationOverrideResolved.value) {
                _translationOverride.value = restoredOverride
                _translationOverrideResolved.value = true
            }
            // A cold restore can compose the reader before SessionManager has finished building its
            // client: every repository answers empty while that client is missing, which used to
            // commit Error for a server book with no retry. contentSession publishes a server only
            // once its client exists (and Local at once), so wait for a signed-in session first.
            // A persisted SignedOut or the other instance kind is a terminal mismatch: fail to the
            // retryable error state instead of waiting forever on a session that will never match.
            val localBook = com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)
            if (!sessionManager.awaitContentSession(forLocalBook = localBook)) {
                if (isCurrent()) {
                    _uiState.update { current ->
                        if (generation != loadGeneration || current.bookDtoId != dtoId) current
                        else current.copy(status = ReaderPagesStatus.Error)
                    }
                }
                return@launch
            }
            if (!isCurrent()) return@launch
            // One catalog read per book decides how many look-ahead derivations may run at once.
            // Done before Ready so the first probe window already uses the right budget.
            if (com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)) {
                val isPdf = runCatching { localPageProvider.book(dtoId)?.mediaType }
                    .getOrNull()
                    ?.let(LocalBookFormat::isPdf) == true
                if (isCurrent()) localBookIsPdf = isPdf
            }
            // Solo-page set (persisted locally; failures do not block)
            runCatching { settingsStore.soloPages(dtoId).first() }
                .onSuccess { if (isCurrent()) _soloPages.value = it }

            // Resolve every download-backed input before any server request. A complete download is a
            // reading source in its own right: waiting for bookDetail/pages first left the reader on its
            // loading screen for the full network timeout even though every page was already on disk.
            val downloadKind = runCatching { offlineLibrary.kind(dtoId) }.getOrNull()
            if (!isCurrent()) return@launch
            val pageFiles = runCatching { offlineLibrary.pageFiles(dtoId) }.getOrDefault(emptyMap())
            val archiveEntries = if (
                downloadKind == DownloadKind.Archive || downloadKind == DownloadKind.EpubDivina
            ) {
                runCatching { offlineLibrary.downloadedPageEntries(dtoId) }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            val pdfPages = if (downloadKind == DownloadKind.Pdf) {
                runCatching { offlineLibrary.pdfPageMetadata(dtoId) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val metadataPages = if (downloadKind == DownloadKind.EpubDivina) {
                runCatching { offlineLibrary.pageMetadata(dtoId) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val pageDimensions = when (downloadKind) {
                DownloadKind.Pdf -> pdfPages.associate { dto -> dto.number to (dto.width to dto.height) }
                else -> metadataPages.associate { dto -> dto.number to (dto.width to dto.height) }
            }
            if (!isCurrent()) return@launch
            localKind = downloadKind
            localPageFiles.putAll(pageFiles)
            localArchiveEntries = archiveEntries
            localMetadataPageNumbers = metadataPages.map { it.number }.distinct().sorted()
            localPageDimensions = pageDimensions
            localPdfPageNumbers = pdfPages.map { it.number }
            val downloadedPages = localPageNumbers(dtoId, downloadKind)
            // `kind` also exists for paused/partial directories. Only a complete download may replace
            // the server's full page list; otherwise a partial prefix would look like the whole book.
            val useDownloadedPages = downloadKind != null &&
                offlineLibrary.isDownloaded(dtoId) && downloadedPages.isNotEmpty()
            val cachedDetail = if (useDownloadedPages) {
                runCatching { downloadRepository.cachedBook(dtoId) }.getOrNull()
            } else {
                null
            }
            val detail = if (useDownloadedPages) {
                null
            } else {
                runCatching { detailRepository.bookDetail(dtoId) }.getOrNull()
            }
            // A downloaded book still has a server DTO id. The durable local intent/mirror is folded in
            // before deciding where to resume; book.json supplies the last server sample offline.
            val cachedProgress = if (detail == null) {
                cachedDetail?.readProgress
                    ?: runCatching { downloadRepository.cachedBook(dtoId)?.readProgress }.getOrNull()
            } else {
                null
            }
            val activeNamespace = (sessionManager.activeSession.value as? ActiveSession.Komga)
                ?.config?.cacheNamespace
            val ownerNamespace = offlineLibrary.ownerNamespace(dtoId)
            val namespace = if (useDownloadedPages && ownerNamespace.isNotBlank()) {
                ownerNamespace
            } else {
                activeNamespace
            }
            readingProgressNamespace = namespace
            // An owned download opened under another server is fully local. Its pending progress can
            // be read and queued under the owner, but no metadata/sibling request may use this client.
            val canQueryActiveServer = !useDownloadedPages || activeNamespace == namespace
            val localProgress = namespace
                ?.takeIf { !com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId) }
                ?.let { runCatching { progressStore.state(it, dtoId) }.getOrNull() }
            // A live answer is authoritative, but book.json is only a frozen server sample. It may
            // outrank the mirror only while it is not older; otherwise reopening a download regresses
            // to the download-time page even though a newer acknowledged page is stored locally.
            val serverProgress = detail?.readProgress
                ?: OfflineProgressResolver.newerServerSample(cachedProgress, localProgress?.mirror)
            val resolved = OfflineProgressResolver.resolve(
                server = serverProgress,
                mirror = localProgress?.mirror,
                pending = localProgress?.pending,
            )
            // Only a live answer may be mirrored: the download's cached sample is the older one this
            // mirror is supposed to beat, so writing it back would move the resume point backwards.
            val liveProgress = detail?.readProgress
            if (!localBook && namespace != null && liveProgress != null &&
                localProgress?.pending == null && isCurrent() &&
                OfflineProgressResolver.newerServerSample(liveProgress, localProgress?.mirror) != null
            ) {
                runCatching {
                    progressStore.updateMirror(
                        namespace,
                        dtoId,
                        OfflineProgressResolver.mirrorFromServer(
                            liveProgress,
                            // Keep the WebPub locator an EPUB report stored; the book DTO has none.
                            progressionJson = localProgress?.mirror?.progressionJson,
                        ),
                    )
                }
            }
            val series = if (useDownloadedPages) {
                null
            } else {
                runCatching { detail?.seriesId?.let { detailRepository.seriesDetail(it) } }.getOrNull()
            }
            val seriesDirection = series?.metadata?.readingDirection
            val unreadCount = series?.booksUnreadCount
            if (!isCurrent()) return@launch

            val dtos = if (useDownloadedPages) {
                emptyList()
            } else {
                runCatching { readerRepository.pages(dtoId) }.getOrDefault(emptyList())
            }
            if (!isCurrent()) return@launch
            val pages = when {
                dtos.isNotEmpty() -> dtos.map { dto ->
                    ReaderPage(
                        id = dto.number,
                        number = dto.number,
                        // PageDto width/height are nullable: unknown treated as portrait (does not affect pairing logic)
                        width = dto.width ?: 0,
                        height = dto.height ?: 0,
                    )
                }
                useDownloadedPages -> downloadedPages.map { number ->
                    // Prefer saved /pages metadata dimensions (like iOS fetchPages offline); when
                    // none were stored, portrait is the neutral default until a header is measured.
                    val dims = localPageDimensions[number]
                    ReaderPage(
                        id = number,
                        number = number,
                        width = dims?.first ?: 0,
                        height = dims?.second ?: 0,
                    )
                }
                else -> emptyList()
            }
            // Mirrors the original loadBook: incognito or completed → start from page 0; startAtEnd
            // (only explicit end-of-book entries now) lands on the last page instead
            val resumePage = when {
                startAtEnd -> pages.lastOrNull()?.number
                incognito || resolved.completed -> null
                else -> resolved.page?.takeIf { page -> pages.any { it.number == page } }
            }
            // Gate anchor = resume page (otherwise the pager jumping from 0 to the resume page would count as "turned N pages" and record immediately)
            sessionStartPage = resumePage ?: pages.firstOrNull()?.number
            // update{}, not value = copy(): a measurement can land between the read and the write,
            // and a stale whole-state assignment used to erase it (and the resulting re-layout).
            _uiState.update { current ->
                if (generation != loadGeneration || current.bookDtoId != dtoId) return@update current
                when {
                    pages.isEmpty() -> ReaderUiState(
                        status = ReaderPagesStatus.Error,
                        bookId = book.id,
                        bookDtoId = dtoId,
                    )
                    else -> ReaderUiState(
                        status = ReaderPagesStatus.Ready,
                        bookId = book.id,
                        pages = pages,
                        bookDtoId = dtoId,
                        initialPage = resumePage,
                        wasInProgress = resolved.source != ResolvedReadingProgress.Source.NONE &&
                            !resolved.completed,
                        seriesDirection = seriesDirection,
                        seriesLanguage = series?.metadata?.language,
                        translationMetadataLines = mangaTranslationMetadataLines(series, detail),
                        unreadCount = unreadCount,
                    )
                }
            }
            // Local pages are already visible. Refresh their metadata afterwards instead of making the
            // first frame pay for these requests; a failure changes nothing the reader is showing.
            if (useDownloadedPages && canQueryActiveServer && namespace != null) {
                refreshDownloadedMetadata(dtoId, generation, namespace)
            }
            // Deferred, like the original: neither the read list context nor the sibling lookup delays the
            // first render, and both are consumed only by the end page and the continuation.
            if (generation == loadGeneration && _uiState.value.status == ReaderPagesStatus.Ready && !canQueryActiveServer) {
                _uiState.update { it.copy(adjacent = ReaderAdjacentBooks(loaded = true)) }
            } else if (generation == loadGeneration && _uiState.value.status == ReaderPagesStatus.Ready && reachability.offline.value) {
                _uiState.update { it.copy(adjacent = ReaderAdjacentBooks(failed = true)) }
            } else if (generation == loadGeneration && _uiState.value.status == ReaderPagesStatus.Ready) {
                val context = resolveReadListContext(dtoId, readListStableId)
                if (!isCurrent()) return@launch
                if (context != null) {
                    _uiState.update { state ->
                        if (generation != loadGeneration || state.bookDtoId != dtoId) {
                            state
                        } else {
                            state.copy(
                                readListId = context.readListId,
                                readListName = context.name,
                            )
                        }
                    }
                    readListReadingService.record(context.readListId, dtoId)
                }
                resolveAdjacent(dtoId, context?.readListId, generation)
            }
            // Deferred in-book TOC load (mirrors iOS ensureTableOfContentsForCurrentSegment): never
            // blocks first page render, and never rewrites page geometry.
            if (isCurrent() && _uiState.value.status == ReaderPagesStatus.Ready) {
                loadTableOfContents(
                    dtoId = dtoId,
                    generation = generation,
                    mediaType = if (localBookIsPdf) "application/pdf" else book.mediaType,
                    localBook = localBook,
                    localPdf = localBookIsPdf,
                    downloadKind = downloadKind,
                    canQueryActiveServer = canQueryActiveServer,
                    namespaceKey = namespace ?: "local",
                )
            }
        }
    }

    /**
     * Mirrors iOS `ReaderContentService.loadTableOfContents` + `refreshManifestIfNeeded`:
     * - `DIVINA` (CBZ/CBR) never has a TOC and never fetches a manifest for TOC;
     * - `PDF` reads PDF Outline from a local/downloaded file (downloaded books do not fall back to
     *   the server manifest, matching iOS `!isBookDownloaded`); an online non-downloaded server PDF
     *   falls back to the DIVINA manifest;
     * - `EPUB` in the page reader returns the persisted manifest TOC first (saved at `.epubDivina`
     *   download time or cached from an earlier online fetch — non-null even when empty, like iOS
     *   `database.fetchTOC`), otherwise fetches the DIVINA manifest when online on the active server.
     */
    private fun loadTableOfContents(
        dtoId: String,
        generation: Int,
        mediaType: String,
        localBook: Boolean,
        localPdf: Boolean,
        downloadKind: DownloadKind?,
        canQueryActiveServer: Boolean,
        namespaceKey: String,
    ) {
        // Prefer the concrete downloaded/local container kind over a missing or unexpected MIME type:
        // otherwise a downloaded PDF or comic EPUB with blank `mediaType` would bucket as DIVINA and
        // skip the local PDF outline / persisted manifest that is already on disk.
        val profile = when {
            localPdf || downloadKind == DownloadKind.Pdf -> ReaderPageTocProfile.PDF
            downloadKind == DownloadKind.Epub || downloadKind == DownloadKind.EpubDivina ->
                ReaderPageTocProfile.EPUB
            else -> readerPageTocProfile(mediaType)
        }
        if (profile == ReaderPageTocProfile.DIVINA) return
        fun isCurrent() = generation == loadGeneration && _uiState.value.bookDtoId == dtoId
        val cacheKey = "$namespaceKey|$dtoId"
        tocCache[cacheKey]?.let { cached ->
            _uiState.update { state ->
                if (isCurrent()) state.copy(tableOfContents = cached) else state
            }
            return
        }
        viewModelScope.launch {
            val fallbackTitle: (Int) -> String = { page ->
                appContext.getString(R.string.reader_toc_page_fallback, page)
            }
            val baseUrl = sessionManager.clients.value?.baseUrl
            if (profile == ReaderPageTocProfile.EPUB) {
                val persistedManifest = runCatching { offlineLibrary.divinaManifest(dtoId) }.getOrNull()
                if (persistedManifest != null) {
                    val entries = ReaderManifestToc.parse(
                        toc = persistedManifest.toc,
                        readingOrder = persistedManifest.readingOrder,
                        baseUrl = baseUrl,
                        fallbackPageTitle = fallbackTitle,
                    )
                    tocCache[cacheKey] = entries
                    if (isCurrent()) {
                        _uiState.update { state ->
                            if (state.bookDtoId != dtoId) state else state.copy(tableOfContents = entries)
                        }
                    }
                    return@launch
                }
            }
            var entries: List<ReaderTocEntry> = emptyList()
            // Only authoritative answers enter the memory cache. Offline skips and transient fetch or
            // parse failures also produce `entries = emptyList()`; caching those would hide a real TOC
            // for the rest of the session even after connectivity or the file recovers (iOS likewise
            // writes updateBookTOC only when a manifest/outline load actually succeeded).
            var cacheable = false
            // A local or downloaded PDF has its own file on disk: read its PDF Outline
            // (mirrors iOS's PDFKit outlineRoot TOC), which also works offline.
            val pdfFile = runCatching {
                when {
                    profile == ReaderPageTocProfile.PDF && localPdf ->
                        localPageProvider.source(dtoId)?.randomAccessFile()
                    profile == ReaderPageTocProfile.PDF && downloadKind == DownloadKind.Pdf ->
                        offlineLibrary.pdfFile(dtoId)
                    else -> null
                }
            }.getOrNull()
            if (pdfFile != null) {
                val parsed = runCatching { pdfOutlineReader.read(pdfFile) }.getOrNull()
                if (parsed != null) {
                    entries = buildReaderTocFromPdfOutline(parsed.nodes, parsed.pageCount, fallbackTitle)
                    cacheable = true
                }
            }
            val canFetchManifest = !localBook && canQueryActiveServer && !reachability.offline.value && when (profile) {
                ReaderPageTocProfile.EPUB -> true
                ReaderPageTocProfile.PDF -> downloadKind != DownloadKind.Pdf
                ReaderPageTocProfile.DIVINA -> false
            }
            if (entries.isEmpty() && canFetchManifest) {
                val manifest = readerRepository.divinaManifest(dtoId)
                if (manifest != null) {
                    entries = ReaderManifestToc.parse(
                        toc = manifest.toc,
                        readingOrder = manifest.readingOrder,
                        baseUrl = baseUrl,
                        fallbackPageTitle = fallbackTitle,
                    )
                    cacheable = true
                    // iOS updateBookTOC persists online TOC answers for downloaded books as well, so
                    // a later offline session (or a legacy page-downloaded EPUB) keeps its TOC.
                    if (profile == ReaderPageTocProfile.EPUB && downloadKind != null) {
                        runCatching { offlineLibrary.saveDivinaManifest(dtoId, manifest) }
                    }
                }
            }
            if (cacheable) tocCache[cacheKey] = entries
            if (!isCurrent()) return@launch
            _uiState.update { state ->
                if (state.bookDtoId != dtoId) state else state.copy(tableOfContents = entries)
            }
        }
    }

    /**
     * Background counterpart of the cache-first download load. It refreshes book.json and the series
     * fields used by the end page, but deliberately leaves pages and initialPage alone: the reader may
     * already have moved, and a late server answer must not re-anchor it.
     */
    private fun refreshDownloadedMetadata(dtoId: String, generation: Int, namespace: String) {
        viewModelScope.launch {
            if (reachability.offline.value) return@launch
            if (activeProgressNamespace() != namespace || !offlineLibrary.isUsableWith(dtoId, namespace)) {
                return@launch
            }
            val detail = runCatching { detailRepository.bookDetail(dtoId) }.getOrNull() ?: return@launch
            if (activeProgressNamespace() != namespace || !offlineLibrary.isUsableWith(dtoId, namespace)) {
                return@launch
            }
            runCatching { downloadRepository.saveCachedBook(dtoId, detail) }
            val local = runCatching { progressStore.state(namespace, dtoId) }.getOrNull()
            val liveProgress = detail.readProgress
            if (liveProgress != null && local?.pending == null &&
                OfflineProgressResolver.newerServerSample(liveProgress, local?.mirror) != null
            ) {
                runCatching {
                    progressStore.updateMirror(
                        namespace,
                        dtoId,
                        OfflineProgressResolver.mirrorFromServer(
                            liveProgress,
                            progressionJson = local?.mirror?.progressionJson,
                        ),
                    )
                }
            }
            val series = runCatching { detailRepository.seriesDetail(detail.seriesId) }.getOrNull()
            if (generation != loadGeneration || _uiState.value.bookDtoId != dtoId) return@launch
            _uiState.update { state ->
                if (generation != loadGeneration || state.bookDtoId != dtoId) state
                else state.copy(
                    seriesDirection = series?.metadata?.readingDirection ?: state.seriesDirection,
                    seriesLanguage = series?.metadata?.language ?: state.seriesLanguage,
                    translationMetadataLines = mangaTranslationMetadataLines(series, detail)
                        .ifEmpty { state.translationMetadataLines },
                    unreadCount = series?.booksUnreadCount ?: state.unreadCount,
                )
            }
        }
    }

    /** One-based page numbers of the local reading set (empty when nothing local applies). */
    private fun localPageNumbers(dtoId: String, kind: DownloadKind?): List<Int> = when (kind) {
        DownloadKind.Archive -> localArchiveEntries.keys.sorted()
        DownloadKind.EpubDivina ->
            localMetadataPageNumbers.ifEmpty { localArchiveEntries.keys.sorted() }
        // A downloaded PDF is one file: prefer its own page tree count (iOS ensureOfflinePDFMetadataForDivina)
        // and only fall back to meta.txt's recorded pageCount when the renderer could not open it.
        DownloadKind.Pdf -> localPdfPageNumbers.ifEmpty { (1..offlineLibrary.pageCount(dtoId)).toList() }
        // [load] already published this book's page files into `localPageFiles`; reuse them rather
        // than re-reading (and mutating the shared map after another load may have cleared it).
        else -> localPageFiles.keys.sorted()
    }

    /**
     * The read list this session continues in: the explicit entry point wins, otherwise a read list the
     * user is reading that contains this book (mirrors ReaderPresentationManager.resolvedReadListContext).
     * Null when the continuation setting is off or neither applies.
     */
    private suspend fun resolveReadListContext(
        dtoId: String,
        readListStableId: Int?,
    ): ReaderReadListContext? {
        sessionReadListContext?.let { return it }
        val context = adjacentBooksResolver.readListContext(dtoId, readListStableId)
        sessionReadListContext = context
        return context
    }

    /**
     * Resolves the previous/next sibling books (mirrors the original resolveAdjacentBooks). Only the end
     * page consumes the result, so a failure is recorded on the state instead of failing the load.
     */
    private suspend fun resolveAdjacent(dtoId: String, readListId: String?, generation: Int) {
        val adjacent = adjacentBooksResolver.resolve(dtoId, readListId)
        // A different book was opened while the lookup was in flight
        if (generation != loadGeneration || _uiState.value.bookDtoId != dtoId) return
        _uiState.update { state ->
            if (generation != loadGeneration || state.bookDtoId != dtoId) state
            else state.copy(adjacent = adjacent)
        }
    }

    /** Retry the sibling lookup after it failed (offline during the end page). */
    fun retryAdjacent() {
        val state = _uiState.value
        val dtoId = state.bookDtoId ?: return
        val generation = loadGeneration
        _uiState.update { current ->
            if (generation != loadGeneration || current.bookDtoId != dtoId) current
            else current.copy(adjacent = ReaderAdjacentBooks())
        }
        viewModelScope.launch { resolveAdjacent(dtoId, state.readListId, generation) }
    }

    /**
     * Re-reads the series unread count. Called when the end page becomes visible: a completing progress
     * write only moves the count once the server has stored it (mirrors the original
     * scheduleRemainingUnreadCountSettleRefresh), so the first copy of the count can be the
     * pre-completion one.
     */
    fun refreshUnreadCount() {
        val dtoId = _uiState.value.bookDtoId ?: return
        val generation = loadGeneration
        val namespace = readingProgressNamespace
        if (namespace == null || activeProgressNamespace() != namespace) return
        viewModelScope.launch {
            if (reachability.offline.value) return@launch
            if (activeProgressNamespace() != namespace || !offlineLibrary.isUsableWith(dtoId, namespace)) {
                return@launch
            }
            val detail = runCatching { detailRepository.bookDetail(dtoId) }.getOrNull()
            val series = runCatching {
                detail?.seriesId?.let { detailRepository.seriesDetail(it) }
            }.getOrNull() ?: return@launch
            if (generation != loadGeneration || _uiState.value.bookDtoId != dtoId) return@launch
            _uiState.update { state ->
                if (generation != loadGeneration || state.bookDtoId != dtoId) state
                else state.copy(unreadCount = series.booksUnreadCount)
            }
        }
    }

    /**
     * Loads the series or read-list books for the Book Navigation sheet (mirrors iOS
     * `DivinaReaderView.loadBookNavigation` + `ReaderContentService.loadBookNavigation`): seeds with
     * the current book immediately, loads read-list books when the session continues in a read list
     * and series books in number order otherwise, and always keeps the current book in the result.
     */
    fun loadBookNavigation(seriesDtoId: String?) {
        val state = _uiState.value
        val dtoId = state.bookDtoId ?: return
        val generation = loadGeneration
        val readListId = state.readListId
        val showsSeriesTitle = readListId != null
        val seedBooks = _bookNavigation.value.books.takeIf {
            _bookNavigation.value.bookId == state.bookId && it.isNotEmpty()
        } ?: listOfNotNull(currentUiBook)
        _bookNavigation.value = BookNavigationUiState(
            bookId = state.bookId,
            books = seedBooks,
            loading = true,
            showsSeriesTitle = showsSeriesTitle,
        )
        bookNavigationJob?.cancel()
        bookNavigationJob = viewModelScope.launch {
            fun isCurrent() = generation == loadGeneration && _uiState.value.bookDtoId == dtoId
            val localBook = com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)
            // This sheet triggers its own load (not the `load` coroutine, which already awaited the
            // content session). Right after a cold restore or instance switch `clients` can still be
            // null; repositories answer empty in that window and nothing re-emits afterwards, leaving
            // the sheet stuck on its single-book seed. Wait briefly for the client-backed session.
            if (!localBook) {
                withTimeoutOrNull(10_000) {
                    sessionManager.awaitContentSession(forLocalBook = false)
                }
            }
            if (!isCurrent()) return@launch
            // Owned downloads belong to another server when activeNamespace != ownerNamespace: never
            // query the active client for their series/read list, and only query when online. Local
            // books read straight from the catalog and work offline.
            val canQueryServer = localBook ||
                (!reachability.offline.value &&
                    sessionManager.clients.value != null &&
                    offlineLibrary.isUsableWith(dtoId, activeProgressNamespace().orEmpty()))
            val liveSeriesId = if (seriesDtoId == null && canQueryServer) {
                runCatching { detailRepository.bookDetail(dtoId)?.seriesId }.getOrNull()
            } else {
                null
            }
            val resolvedSeriesDtoId = seriesDtoId
                ?: liveSeriesId
                ?: runCatching { downloadRepository.cachedBook(dtoId)?.seriesId }.getOrNull()
            val dtos = runCatching {
                when {
                    readListId != null && canQueryServer ->
                        detailRepository.readListBooks(readListId, unpaged = true).items
                    resolvedSeriesDtoId != null && canQueryServer ->
                        detailRepository.seriesBooks(resolvedSeriesDtoId)
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            if (!isCurrent()) return@launch
            val refreshed = dtos.map { it.toUiBook() }
            val chosen = currentUiBook?.let { currentBook ->
                pickBookNavigationList(refreshed, seedBooks, currentBook) { candidate: Book ->
                    candidate.id == state.bookId || DetailIdRegistry.bookDtoId(candidate.id) == dtoId
                }
            } ?: refreshed
            _bookNavigation.value = BookNavigationUiState(
                bookId = state.bookId,
                books = chosen,
                loading = false,
                showsSeriesTitle = showsSeriesTitle,
            )
        }
    }

    /**
     * Opens a sibling book in the same reader session (mirrors the original openAdjacentBook: progress is
     * flushed, the reader options are preserved, and only the loaded book changes). The read cursor lands
     * on that book's own resume page; [startAtEnd] stays available for explicit end-of-book entries.
     */
    fun openBook(book: Book, startAtEnd: Boolean = false) {
        if (book.id == loadedBookId && !startAtEnd) return
        loadedBookId = null
        load(book, startAtEnd = startAtEnd)
    }

    fun retry(book: Book) {
        loadedBookId = null
        load(book)
    }

    // ---- Solo pages (mirrors the original toggleSoloPage: only portrait pages can be solo, persisted per book) ----
    fun toggleSoloPage(pageNumber: Int) {
        val dtoId = _uiState.value.bookDtoId ?: return
        val next = _soloPages.value.toMutableSet().apply {
            if (!remove(pageNumber)) add(pageNumber)
        }.toSet()
        _soloPages.value = next
        viewModelScope.launch {
            runCatching { settingsStore.setSoloPages(dtoId, next) }
                .onFailure { AppLog.w("ReaderVM", "soloPages persist failed: ${it.message}") }
        }
    }

    // ---- Page geometry fallback (mirrors the webui's measuredDims / recordMeasured) ----
    /**
     * Records a measured width/height ratio for a page the server left dimensionless: On My Device
     * books, offline downloads, and Komga libraries that have not run `analyze_dimensions`.
     *
     * Only the ratio is kept — never a stand-in for `PageDto.width/height` — because a decoded
     * painter may have been border-cropped or upscaled. Server metadata wins, an unchanged value is
     * dropped so Compose sees the same list object, and a late answer for another book is ignored.
     */
    fun reportDims(number: Int, ratio: Float) {
        val dtoId = _uiState.value.bookDtoId ?: return
        recordRatio(dtoId, number, ratio)
    }

    private fun recordRatio(dtoId: String, number: Int, ratio: Float) {
        val state = _uiState.value
        if (state.bookDtoId != dtoId || state.status != ReaderPagesStatus.Ready) return
        val accepted = PageDimensionFallback.accept(state.pages, number, ratio, measuredDims) ?: return
        if (measuredDims.putIfAbsent(number, accepted) != null) return
        _uiState.update { current ->
            if (current.bookDtoId != dtoId || current.status != ReaderPagesStatus.Ready) return@update current
            val pages = PageDimensionFallback.merge(current.pages, number, accepted)
            // Same object when the measurement no longer applies: no needless re-layout. A portrait
            // ratio only refines painting; it must not re-anchor cells while the reader is turning.
            if (pages === current.pages) return@update current
            val cellLayoutChanged = PageDimensionFallback.changesCellLayout(current.pages, pages)
            current.copy(
                pages = pages,
                dimensionsVersion = if (cellLayoutChanged) current.dimensionsVersion + 1 else current.dimensionsVersion,
            )
        }
    }

    /**
     * Full-page image URL: a downloaded page (or an archive/PDF page rasterized on demand) wins over
     * the server; null only when there is no session. Reading [localPageVersion] subscribes the
     * caller's composition, so a page that finishes rendering in the background re-resolves to its file.
     */
    fun pageImageUrl(pageNumber: Int): String? {
        val dtoId = _uiState.value.bookDtoId ?: return null
        localPageVersion.intValue
        localPageFile(pageNumber)?.let { return it.toURI().toString() }
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)) {
            requestLocalPage(dtoId, pageNumber)
            // No server stands behind a local page: until the extraction lands the cell shows its
            // placeholder, and the version bump recomposes it onto the file.
            return null
        }
        if (localArchiveEntries.containsKey(pageNumber)) {
            requestArchivePage(dtoId, pageNumber)
            // While the entry is being extracted, keep the page visible online; offline the
            // composable shows its placeholder until the file lands and the version bumps.
            return readerRepository.pageUrl(dtoId, pageNumber)
        }
        if (localKind == DownloadKind.Pdf && offlineLibrary.pdfFile(dtoId) != null) {
            requestPdfPage(dtoId, pageNumber)
            return readerRepository.pageUrl(dtoId, pageNumber)
        }
        return readerRepository.pageUrl(dtoId, pageNumber)
    }

    /**
     * Shareable page URL: always the server address. A share must never leak a local file path,
     * and the recipient usually has no access to this device's downloads.
     */
    fun pageShareUrl(pageNumber: Int): String? =
        _uiState.value.bookDtoId?.let { readerRepository.pageUrl(it, pageNumber) }

    /** Build the cache key for a page: instance + book + page + model/provider signatures. */
    private suspend fun translationKey(
        pageNumber: Int,
        metadataLines: List<String>? = null,
    ): PageTranslationKey? {
        val dtoId = _uiState.value.bookDtoId ?: return null
        val instanceKey = sessionManager.activeSession.value.instanceStorageKey()
        val (source, target) = resolvedLanguages()
        val provider = translationSettings.currentProvider()
        val prefs = translationSettings.currentPreferences()
        val contextLines = metadataLines ?: if (prefs.includeMetadata) {
            _uiState.value.translationMetadataLines
        } else {
            emptyList()
        }
        val detector = MangaModelLibrary.selectedModel(prefs.detectorModelId, "detector", mangaModelManager::isReady)
        val recognizer = MangaModelLibrary.selectedModel(
            prefs.recognizerModelId, "recognizer", mangaModelManager::isReady,
        )
        fun signature(model: com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo?): String =
            model?.let { info -> info.id + ":" + info.files.joinToString(",") { it.sha256 } } ?: "none"
        return PageTranslationKey(
            instanceKey = instanceKey,
            bookId = dtoId,
            pageNumber = pageNumber,
            modelSignature = modelSignature(
                detectorSha256 = signature(detector),
                recognizerSha256 = signature(recognizer),
            ),
            // Sign with the RESOLVED languages (series metadata included) so a series whose language
            // differs from the global default gets its own cache entries, not the default's.
            providerSignature = provider.cacheSignature(source, target, contextLines),
        )
    }

    /**
     * Persist a per-book override in the active instance. It outranks global defaults on every future
     * visit until changed again; toggling also updates the current reader immediately.
     */
    fun setBookTranslationEnabled(enabled: Boolean) {
        val dtoId = _uiState.value.bookDtoId ?: return
        _translationOverride.value = enabled
        _translationOverrideResolved.value = true
        viewModelScope.launch {
            translationSettings.setBookTranslationOverride(dtoId, enabled)
        }
    }

    /**
     * Translate a page on demand, or toggle the overlay off if it is already showing the translation.
     * Mirrors the iOS per-page translate button: a translated page toggles between original and
     * translated; an untranslated page kicks off detect -> OCR -> translate and then shows the result.
     */
    fun togglePageTranslation(pageNumber: Int) {
        if (pageNumber in _translationVisible.value) {
            _translationVisible.update { it - pageNumber }
            return
        }
        val existing = _translations.value[pageNumber]
        if (existing is TranslationState.Ready) {
            viewModelScope.launch {
                val key = translationKey(pageNumber)
                if (key != null && existing.translation.modelSignature == key.modelSignature &&
                    existing.translation.providerSignature == key.providerSignature
                ) {
                    _translationVisible.update { it + pageNumber }
                } else {
                    translatePage(pageNumber)
                }
            }
            return
        }
        translatePage(pageNumber)
    }

    /**
     * Auto-translate on a page turn (mirrors iOS `syncMangaTranslationPage` + `desiredQueueKeys`):
     * the current page plus a one-page prefetch, skipping anything already translated or in flight.
     * Called by the reader when the visible page changes, so reading forward never needs a manual tap
     * per page. Only the page being viewed reports errors; prefetch stays silent. Automatic failures
     * stay failed until a manual retry so page changes cannot repeat paid requests indefinitely.
     */
    /**
     * Resolve source/target languages with series metadata priority (iOS resolvedLanguages): the series'
     * own language wins for source, else the user default; target falls back to the device locale.
     */
    private suspend fun resolvedLanguages(): Pair<String, String> {
        val prefs = translationSettings.currentPreferences()
        return MangaTranslationLanguage.resolveSource(_uiState.value.seriesLanguage, prefs.sourceLanguage) to
            MangaTranslationLanguage.resolveTarget(prefs.targetLanguage)
    }

    /** True when source == target including variants (zh/zh-CN/zh-TW), so translation must not run. */
    private suspend fun languagesMatch(): Boolean {
        val (source, target) = resolvedLanguages()
        return MangaTranslationLanguage.isSameLanguage(source, target)
    }

    /**
     * Auto-translate on a page turn: translate EVERY visible page (a dual spread shows two, so the
     * spread's first page is not skipped), then prefetch the page after the visible range.
     */
    fun syncTranslation(visiblePages: List<Int>) {
        if (!autoTranslationEnabled.value) return
        viewModelScope.launch {
            // Same source/target language (incl. variants) means nothing to translate; skip detection/OCR.
            if (languagesMatch()) return@launch
            visiblePages.forEach { maybeAutoTranslate(it) }
            // Prefetch just past the visible range (the spread's second page + 1 for a dual cell).
            val next = (visiblePages.maxOrNull() ?: return@launch) + 1
            maybeAutoTranslate(next)
        }
    }

    private suspend fun maybeAutoTranslate(pageNumber: Int) {
        if (pageNumber < 1 || pageImageUrl(pageNumber) == null) return
        val expectedKey = translationKey(pageNumber) ?: return
        // Ready is reusable only for the current model/provider/prompt context. Loading is left alone;
        // Error requires a manual retry. translatePage() rechecks its key before publishing.
        when (val state = _translations.value[pageNumber]) {
            is TranslationState.Ready -> {
                if (state.translation.modelSignature == expectedKey.modelSignature &&
                    state.translation.providerSignature == expectedKey.providerSignature
                ) return
            }
            is TranslationState.Loading, is TranslationState.Error -> return
            else -> Unit
        }
        translatePage(pageNumber)
    }

    /** Force a fresh translation of a page: drop its cached result first so ensure() re-runs the pipeline. */
    fun retranslatePage(pageNumber: Int) {
        viewModelScope.launch {
            val key = translationKey(pageNumber) ?: return@launch
            mangaTranslationService.invalidate(key)
            _translations.update { it - pageNumber }
            translatePage(pageNumber)
        }
    }

    /** Kick off (or retry) translation for a page. Cancels any in-flight job for the same page. */
    fun translatePage(pageNumber: Int) {
        if (_uiState.value.bookDtoId == null) {
            AppLog.w("MTReader", "translatePage($pageNumber): bookDtoId is null, ignoring")
            return
        }
        translationJobs[pageNumber]?.cancel()
        translationJobs[pageNumber] = viewModelScope.launch {
            val metadataLines = if (translationSettings.currentPreferences().includeMetadata) {
                _uiState.value.translationMetadataLines
            } else {
                emptyList()
            }
            val key = translationKey(pageNumber, metadataLines)
            if (key == null) {
                AppLog.w("MTReader", "translatePage($pageNumber): no cache key, aborting")
                return@launch
            }
            // Source == target (incl. variants): skip detection/OCR entirely, as iOS does.
            if (languagesMatch()) return@launch
            _translations.update { it + (pageNumber to TranslationState.Loading) }
            val url = pageImageUrl(pageNumber)
            if (url == null) {
                AppLog.w("MTReader", "translatePage($pageNumber): no page image url")
                _translations.update {
                    it + (pageNumber to TranslationState.Error(
                        appContext.getString(R.string.manga_translation_error_page_image_unavailable),
                    ))
                }
                return@launch
            }
            val (source, target) = resolvedLanguages()
            val state = mangaTranslationService.ensure(key, source, target, metadataLines) {
                loadPageBitmap(url) ?: error(
                    appContext.getString(R.string.manga_translation_error_page_image_decode),
                )
            }
            val latestKey = translationKey(pageNumber)
            if (latestKey?.cacheKey() != key.cacheKey()) {
                // Settings changed while detect/OCR/the paid request was running. Discard this UI
                // state and restart under the new identity; the old cache row remains namespaced.
                _translations.update { it - pageNumber }
                translatePage(pageNumber)
                return@launch
            }
            _translations.update { it + (pageNumber to state) }
            if (state is TranslationState.Ready) {
                _translationVisible.update { it + pageNumber }
                // Sample each bubble's dominant edge color so the overlay blends into the original
                // bubble (iOS MangaBubbleBackground), not a flat gray plate. Coil serves the cached page.
                loadPageBitmap(url)?.let { bitmap ->
                    _regionColors.update { it + (pageNumber to sampleRegionColors(bitmap, state.translation)) }
                }
            }
        }.also { job ->
            job.invokeOnCompletion { translationJobs.remove(pageNumber, job) }
        }
    }

    /**
     * Sample the dominant edge color of each bubble region from the page bitmap, downscaling each crop
     * to <=64px like iOS. Returns one ARGB color per block, defaulting to white when a region is tiny.
     */
    private fun sampleRegionColors(
        bitmap: android.graphics.Bitmap,
        translation: com.kmworks.kmreader.core.mangatranslation.model.PageTranslation,
    ): List<Int> = translation.blocks.map { block ->
        val left = (block.region.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (block.region.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = (block.region.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (block.region.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        val w = right - left
        val h = bottom - top
        if (w < 8 || h < 8) return@map 0xFFFFFFFF.toInt()
        val scale = minOf(1f, 64f / maxOf(w, h))
        val sw = maxOf(1, (w * scale).toInt())
        val sh = maxOf(1, (h * scale).toInt())
        val region = android.graphics.Bitmap.createBitmap(bitmap, left, top, w, h)
        val scaled = android.graphics.Bitmap.createScaledBitmap(region, sw, sh, true)
        val pixels = IntArray(sw * sh)
        scaled.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        val color = com.kmworks.kmreader.core.mangatranslation.model.BubbleColors.dominantEdgeColor(pixels, sw, sh)
            ?: 0xFFFFFFFF.toInt()
        if (region !== scaled) region.recycle()
        scaled.recycle()
        color
    }

    /** Decode a page image through Coil so server / download / local / PDF sources all share one path. */
    private suspend fun loadPageBitmap(url: String): android.graphics.Bitmap? {
        // Use the session-authenticated page loader — the same one the reader paints with. Komga pages
        // need the session's OkHttpClient; a bare SingletonImageLoader has no credentials and fails.
        // Reusing it also hits the already-decoded/cached page instead of a second download.
        val loader = imageCacheStore.pageLoader.value ?: SingletonImageLoader.get(appContext)
        val request = ImageRequest.Builder(appContext)
            .data(url)
            .allowHardware(false) // the detector reads pixels; hardware bitmaps cannot be read back
            .build()
        val result = loader.execute(request)
        if (result !is coil3.request.SuccessResult) {
            val cause = (result as? coil3.request.ErrorResult)?.throwable
            AppLog.e("MTReader", "page image load failed: $url", cause)
            return null
        }
        return runCatching { result.image.toBitmap() }.getOrElse {
            AppLog.e("MTReader", "page image toBitmap failed: $url", it)
            null
        }
    }

    /** Local file that already stands in for this page, in the same precedence as [pageImageUrl]. */
    private fun localPageFile(pageNumber: Int): java.io.File? =
        localPageFiles[pageNumber]
            ?: archivePages[pageNumber]
            ?: pdfPages[pageNumber]
            ?: localPages[pageNumber]

    /**
     * Already-materialized preview for a dragging page-jump slider. Unlike [pageThumbnailModel],
     * this never starts a network request or local derivation, so the strip can follow the gesture
     * without generating a new thumbnail for every page it crosses.
     */
    fun cachedPageThumbnailModel(pageNumber: Int): Any? {
        localPageVersion.intValue
        return localPageFile(pageNumber)?.toURI()?.toString()
    }

    /**
     * Preview model for the page-jump strip: a 300px server thumbnail, or the extracted local page
     * file (the sheet decodes it at a bounded size). On My Device has no thumbnail endpoint, but it
     * does have the same per-page file provider as the reader itself; a page that is not derived yet
     * goes through [probePage], whose semaphore and extraction de-duplication bound how many
     * derivations a fast scroll over the strip can start. [localPageVersion] then repaints the card.
     */
    fun pageThumbnailModel(pageNumber: Int): Any? {
        val dtoId = _uiState.value.bookDtoId ?: return null
        localPageVersion.intValue
        localPageFile(pageNumber)?.let { return it.toURI().toString() }
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)) {
            probePage(pageNumber)
            return null
        }
        // A downloaded CBZ/PDF has no server thumbnail while offline. Derive its preview through
        // the same bounded path as the full page instead of leaving every card on a dead URL.
        if (localArchiveEntries.containsKey(pageNumber)) {
            requestArchivePage(dtoId, pageNumber)
            return null
        }
        if (localKind == DownloadKind.Pdf && offlineLibrary.pdfFile(dtoId) != null) {
            requestPdfPage(dtoId, pageNumber)
            return null
        }
        return readerRepository.pageThumbnailUrl(dtoId, pageNumber)
    }

    /**
     * First page of a neighbouring book: the end page and the continuation gesture open one of them
     * straight away, so its image is warmed before the seam is crossed. A downloaded page is used
     * directly (the neighbour may not have been read yet, but it can still be offline).
     */
    fun firstPageUrl(bookId: Int): String? {
        val dtoId = readerRepository.bookDtoId(bookId) ?: return null
        val local = runCatching { offlineLibrary.pageFiles(dtoId) }.getOrDefault(emptyMap())[1]
        return local?.toURI()?.toString() ?: readerRepository.pageUrl(dtoId, 1)
    }

    /** Extracts one archive entry in the background; page URIs resolve to the file on the next read. */
    private fun requestArchivePage(dtoId: String, pageNumber: Int) {
        val key = PageExtractionKey(dtoId, pageNumber)
        if (!extractingPages.add(key)) return
        viewModelScope.launch(Dispatchers.IO) {
            val file = runCatching { offlineLibrary.extractArchivePage(dtoId, pageNumber) }.getOrNull()
            extractingPages.remove(key)
            if (file != null && _uiState.value.bookDtoId == dtoId) {
                archivePages[pageNumber] = file
                localPageProvider.aspectRatio(file)?.let { recordRatio(dtoId, pageNumber, it) }
                localPageVersion.intValue++
            }
        }
    }

    /** Rasterizes one PDF page in the background; page URIs resolve to the file on the next read. */
    private fun requestPdfPage(dtoId: String, pageNumber: Int) {
        val key = PageExtractionKey(dtoId, pageNumber)
        if (!extractingPages.add(key)) return
        viewModelScope.launch(Dispatchers.IO) {
            val file = runCatching { offlineLibrary.pdfPage(dtoId, pageNumber) }.getOrNull()
            extractingPages.remove(key)
            if (file != null && _uiState.value.bookDtoId == dtoId) {
                pdfPages[pageNumber] = file
                localPageProvider.aspectRatio(file)?.let { recordRatio(dtoId, pageNumber, it) }
                localPageVersion.intValue++
            }
        }
    }

    /**
     * Extracts one page of an On My Device book in the background (archive entry or rasterized PDF
     * page). Extraction is keyed by book + page so a fast flip never starts the same page twice,
     * and a task finishing after another book was opened cannot remove that other book's in-flight
     * marker for the same page number.
     */
    private fun requestLocalPage(dtoId: String, pageNumber: Int) {
        if (!extractingPages.add(PageExtractionKey(dtoId, pageNumber))) return
        viewModelScope.launch(Dispatchers.IO) { extractLocalPage(dtoId, pageNumber) }
    }

    /**
     * Look-ahead probe: deriving a local page also measures its header, so a spread a few pages
     * ahead is known before it reaches the screen and the re-layout does not happen under the
     * reader's finger. Equivalent to the webui's `new Image()` probe, but reading a local file
     * header instead of issuing another network request.
     *
     * Deliberately windowed by the caller: measuring a whole book here would bump the geometry
     * version hundreds of times and re-generate the cells on every single answer.
     */
    fun probePage(pageNumber: Int) {
        val state = _uiState.value
        val dtoId = state.bookDtoId ?: return
        if (state.pages.firstOrNull { it.number == pageNumber }?.aspectRatio != null) return
        // Downloaded page images already exist on disk: no derivation, just the header. Archive/PDF
        // downloads are covered by requestArchivePage / requestPdfPage when their page is extracted.
        localPageFiles[pageNumber]?.let { file ->
            viewModelScope.launch(Dispatchers.IO) {
                localPageProvider.aspectRatio(file)?.let { recordRatio(dtoId, pageNumber, it) }
            }
            return
        }
        if (!com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)) return
        if (!extractingPages.add(PageExtractionKey(dtoId, pageNumber))) return
        val semaphore = if (localBookIsPdf) pdfProbeSemaphore else archiveProbeSemaphore
        viewModelScope.launch(Dispatchers.IO) {
            semaphore.withPermit { extractLocalPage(dtoId, pageNumber) }
        }
    }

    private suspend fun extractLocalPage(dtoId: String, pageNumber: Int) {
        val key = PageExtractionKey(dtoId, pageNumber)
        val file = runCatching { localPageProvider.pageFile(dtoId, pageNumber) }.getOrNull()
        extractingPages.remove(key)
        if (file != null && _uiState.value.bookDtoId == dtoId) {
            localPages[pageNumber] = file
            localPageProvider.aspectRatio(file)?.let { recordRatio(dtoId, pageNumber, it) }
            localPageVersion.intValue++
        }
    }

    override fun onCleared() {
        // Let the writer drain queued page/flush writes on the application scope, then exit.
        progressSubmissions.close()
        _uiState.value.bookDtoId?.let { dtoId ->
            runCatching { offlineLibrary.closePdf(dtoId) }
        }
    }

    // ---- Progress reporting (mirrors the original ReaderProgressRecordingGate) ----
    /** Session start page (first observed settled page). */
    private var sessionStartPage: Int? = null
    private var hasRecordedProgress = false
    private var lastReportedPage: Int = 0
    /** Last page of the most recently settled display cell (a dual pair reports its second page). */
    private var lastSettledPage: Int = 0

    private data class ProgressSubmission(
        val dtoId: String,
        val namespace: String?,
        val page: Int,
        val completed: Boolean,
        val announce: Boolean,
        val progress: Float,
    )

    /** The instance that owns this session's books; captured per report so a later session switch cannot re-target a queued write. */
    private fun activeProgressNamespace(): String? =
        (sessionManager.activeSession.value as? ActiveSession.Komga)?.config?.cacheNamespace

    /**
     * One ordered writer for every progress write of this session. Independent coroutines racing to
     * the server could deliver page 6 before page 5 (stored progress regresses) and then let the
     * newer acknowledgement clear the pending queue. Submissions are queued synchronously in call
     * order, drained on the application scope so writes survive the view model being cleared, and
     * only the exit flush announces to the local shelves: once as soon as its intent is durable
     * (so offline shelves update) and again after the server accepted it (so aggregates re-read
     * the updated state). Per-page reports stay silent.
     */
    private val progressSubmissions = Channel<ProgressSubmission>(Channel.UNLIMITED)
    private val progressDrained = CompletableDeferred<Unit>()
    private val progressWriter: Job by lazy {
        appScope.launch {
            try {
                for (submission in progressSubmissions) writeProgress(submission)
            } finally {
                progressDrained.complete(Unit)
            }
        }
    }

    private suspend fun writeProgress(submission: ProgressSubmission) {
        val announce: (() -> Unit)? = if (submission.announce) {
            {
                actionRepository.announceBookProgress(
                    submission.dtoId,
                    submission.completed,
                    submission.progress,
                )
            }
        } else {
            null
        }
        runCatching {
            actionRepository.updateBookReadProgress(
                bookDtoId = submission.dtoId,
                page = submission.page,
                completed = submission.completed,
                // Page turns are durable checkpoints only. The exit flush is the sole immediate upload,
                // so leaving the reader cannot fire a backlog of PUTs into an already weak connection.
                upload = submission.announce,
                namespace = submission.namespace,
                // Announce as soon as the exit flush is durable (so offline shelves update), then
                // again once the server accepted it so aggregates refresh with the new values.
                onQueued = announce,
                onDelivered = announce,
            )
        }.onFailure {
            AppLog.w("ReaderVM", "progress PUT failed page=${submission.page}: ${it.message}")
        }
    }

    /**
     * The exit flush can arrive after the channel closed in [onCleared]; such writes are chained
     * behind the writer and each other, so fallback submissions still persist in call order
     * instead of racing each other once the drained signal fires.
     */
    private var fallbackTail: Job? = null

    private fun enqueueProgress(submission: ProgressSubmission) {
        progressWriter
        if (progressSubmissions.trySend(submission).isSuccess) return
        synchronized(this) {
            val previous = fallbackTail
            fallbackTail = appScope.launch {
                previous?.join()
                progressDrained.await()
                writeProgress(submission)
            }
        }
    }

    /** Reports reading progress (last page of the settled unit). Skipped when incognito; de-duplicated reporting only after passing the gate. */
    fun reportProgress(page: Int) {
        if (incognito) return
        val state = _uiState.value
        val dtoId = state.bookDtoId ?: return
        val pageCount = state.pages.size
        if (pageCount <= 0) return
        // Remembered before the gate: even a rejected report identifies the cell on screen, and the
        // exit flush must use this same page instead of the UI's first page of that cell.
        lastSettledPage = page
        if (sessionStartPage == null) sessionStartPage = page

        val completed = page >= pageCount
        if (!admitsRecording(page, completed, pageCount)) return
        hasRecordedProgress = true
        if (page == lastReportedPage) return
        lastReportedPage = page
        enqueueProgress(
            ProgressSubmission(
                dtoId = dtoId,
                namespace = readingProgressNamespace,
                page = page,
                completed = completed,
                announce = false,
                progress = (page.toFloat() / pageCount).coerceIn(0f, 1f),
            ),
        )
    }

    /**
     * Flush on exit (mirrors the original flushProgress()=enqueue(from:current,to:nil)): the same recording gate
     * applies, so opening a book and closing it without moving records nothing. When the gate passes, the write
     * survives this view model being cleared and the screens showing this book are told about it, so they do not
     * wait for SSE to catch up.
     */
    fun flushProgress(currentPage: Int) {
        if (incognito) return
        val state = _uiState.value
        val dtoId = state.bookDtoId ?: return
        val pageCount = state.pages.size
        // Progress reports use the settled cell's last page; the UI's `page` is its first page.
        // Using the latter here would write a dual pair's first page over its already reported
        // second page, so reopening the book lands one page off (On My Device has no SSE echo).
        val target = ReaderProgressFlush.target(
            settledUnitLastPage = lastSettledPage,
            uiPage = currentPage,
            lastReportedPage = lastReportedPage,
            pageCount = pageCount,
        ) ?: return
        if (target.alreadyReported) {
            // No movement since the last checkpoint means no new write and, importantly, no exit PUT.
            // The local shelves still need the session's final value because per-page checkpoints are
            // deliberately silent and On My Device has no SSE echo.
            actionRepository.announceBookProgress(dtoId, target.completed, target.progress)
            return
        }
        if (sessionStartPage == null) sessionStartPage = target.page
        // The exit flush is gated like every other report: a session that never crossed the threshold must not
        // turn an unread (or finished) book into an in-progress one just because the reader was opened.
        if (!admitsRecording(target.page, target.completed, pageCount)) return
        hasRecordedProgress = true
        lastReportedPage = target.page
        enqueueProgress(
            ProgressSubmission(
                dtoId = dtoId,
                namespace = readingProgressNamespace,
                page = target.page,
                completed = target.completed,
                announce = true,
                progress = target.progress,
            ),
        )
    }

    /**
     * Mirrors the original ReaderProgressRecordingGate: 0 disables the gate, completion or an earlier recording
     * always passes, the required distance is clamped to the page count, and a book already in progress only needs
     * one page.
     */
    private fun admitsRecording(page: Int, completed: Boolean, pageCount: Int): Boolean {
        if (completed || hasRecordedProgress) return true
        val start = sessionStartPage ?: return false
        val requiredDistance = ReaderProgressRecordingGate
            .requiredDistance(progressThreshold, pageCount, _uiState.value.wasInProgress)
        return requiredDistance <= 0 || abs(page - start) >= requiredDistance
    }

    private companion object {
        /** PDF page derivation rasterizes at 1600px + JPEG encode: at most three bitmaps in flight. */
        const val PROBE_CONCURRENCY_PDF = 3

        /**
         * Archive/EPUB extraction only streams one entry to disk. Five permits cover most of the
         * probe window (±2/+3 = 6 pages) in one wave while leaving the IO pool some headroom for
         * the visible page's own derivation (which never takes a permit).
         */
        const val PROBE_CONCURRENCY_NON_PDF = 5
    }
}

/** Build bounded, non-instructional context for the translation prompt; no server HTML or summaries. */
private fun mangaTranslationMetadataLines(series: SeriesDto?, book: BookDto?): List<String> {
    fun clean(value: String): String = value.replace(Regex("\\s+"), " ").trim().take(200)

    val title = series?.let { dto -> dto.metadata.title.ifBlank { dto.name } }.orEmpty()
        .ifBlank { book?.seriesTitle.orEmpty() }
        .ifBlank { book?.metadata?.title.orEmpty() }
    val authors = series?.booksMetadata?.authors.orEmpty().map { it.name }
        .ifEmpty { book?.metadata?.authors.orEmpty().map { it.name } }
    val genres = series?.metadata?.genres.orEmpty().sorted()
    return buildList {
        clean(title).takeIf { it.isNotEmpty() }?.let { add("Title: $it") }
        clean(authors.joinToString(", ")).takeIf { it.isNotEmpty() }?.let { add("Authors: $it") }
        clean(genres.joinToString(", ")).takeIf { it.isNotEmpty() }?.let { add("Genres: $it") }
    }
}

/** Progress-gate constants and math (mirrors the original ReaderProgressRecordingGate + AppConfig.progressRecordingThreshold). */
object ReaderProgressRecordingGate {
    const val THRESHOLD = 3

    /**
     * How far the reader has to move before a report may be recorded; 0 means the gate is off. The threshold never
     * exceeds pageCount-1 so a short book can still be finished, and a book already in progress only needs one page.
     * A non-positive page count (positions unavailable) leaves the threshold unclamped.
     */
    fun requiredDistance(threshold: Int, pageCount: Int, wasInProgress: Boolean): Int {
        if (threshold <= 0) return 0
        var required = threshold
        if (pageCount > 0) required = min(required, pageCount - 1)
        if (wasInProgress) required = min(required, 1)
        return required
    }
}

