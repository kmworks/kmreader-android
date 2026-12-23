package com.kmworks.kmreader.ui.detail

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.BatchOperationController
import com.kmworks.kmreader.core.data.BookBatchActions
import com.kmworks.kmreader.core.data.CatalogCache
import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentRowRefresher
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.PatchOutcome
import com.kmworks.kmreader.core.data.PagedFeed
import com.kmworks.kmreader.core.data.SearchRepository
import com.kmworks.kmreader.core.data.leafCondition
import com.kmworks.kmreader.core.data.observeChanges
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ImageCacheStore
import com.kmworks.kmreader.core.data.ListRepository
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.hueFor
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.data.toUiSeries
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.lists.newCollectionEntry
import com.kmworks.kmreader.ui.lists.newReadListEntry
import com.kmworks.kmreader.core.komf.KomfJobState
import com.kmworks.kmreader.core.komf.KomfRepository
import com.kmworks.kmreader.core.komf.KomfSearchResultDto
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.server.ServerAdminRepository
import com.kmworks.kmreader.core.server.ServerFeature
import com.kmworks.kmreader.core.server.ServerProfileStore
import com.kmworks.kmreader.core.tracker.TrackerRepository
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BookDetailMeta
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.SampleData.ListEntry
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.completionMessage
import com.kmworks.kmreader.ui.components.failureMessage
import com.kmworks.kmreader.ui.tracker.TrackerLink
import com.kmworks.kmreader.ui.tracker.toUiTrackerLink
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Series detail state; when series/books are null the UI falls back to the sample data passed in. */
data class SeriesDetailUiState(
    val hasSession: Boolean = false,
    /** On My Device: the files already are the series, so there is nothing to download and nothing to share. */
    val isLocal: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val series: Series? = null,
    /** Loaded display window, not the series' complete membership. */
    val books: List<Book>? = null,
    /** Resolved over the whole filtered query, including books outside the loaded window. */
    val continueBook: Book? = null,
    val booksLoadingMore: Boolean = false,
    val booksHasMore: Boolean = false,
    /** Total matches in the current filtered query; drives Select All rather than the loaded row count. */
    val booksTotal: Int? = null,
    val booksAppendError: Boolean = false,
    /** Whole-series download state, independent of which book pages are currently loaded. */
    val seriesDownloaded: Boolean = false,
    val seriesThumbnail: String? = null,
    /** Membership collections (real data; mapped by Mappers.toListEntry, a tap is bubbled up via onOpenCollection). */
    val collections: List<ListEntry> = emptyList(),
    /** komf capability: hasFeature(Komf) && admin && DTO mapping exists; when false the three menu items are not rendered. */
    val komfAvailable: Boolean = false,
    /** Whether the current account is an admin (gates the analyze/refresh-metadata/delete menu items, mirroring iOS current.isAdmin). */
    val isAdmin: Boolean = false,
    /** libraryId of the current series (straight from the DTO, needed for komf calls). */
    val libraryId: String? = null,
    val komfSearching: Boolean = false,
    val komfSearchFailed: Boolean = false,
    val komfSearchResults: List<KomfSearchResultDto> = emptyList(),
    /** A komf job is being polled (used for the sheet submit state and menu disabling). */
    val komfJobRunning: Boolean = false,
    /** kmrs Trackers capability (false without a session or on a stock server). */
    val trackerSupported: Boolean = false,
    /** Tracker entries already bound (non-empty only when trackerSupported and values exist). */
    val trackerLinks: List<TrackerLink> = emptyList(),
    /** Initial values for metadata editing (straight from the DTO; null without a session or for demo data). */
    val editable: SeriesEditValues? = null,
    /** Server-side created timestamp; the shared detail formatter renders a localized medium date. */
    val created: String? = null,
    /** Server-side last-modified timestamp; the shared detail formatter renders a localized medium date. */
    val lastModified: String? = null,
    /** Alternate titles of the series as label/title pairs (mirrors the iOS SeriesAlternateTitlesView). */
    val alternateTitles: List<Pair<String, String>> = emptyList(),
)

/** Series detail data: resolves the DTO id through the registry, then loads the series and its book list. */
@HiltViewModel
class SeriesDetailViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val detailRepository: DetailRepository,
    private val searchRepository: SearchRepository,
    private val actionRepository: ActionRepository,
    private val bookBatchActions: BookBatchActions,
    private val listRepository: ListRepository,
    private val downloadRepository: DownloadRepository,
    private val komfRepository: KomfRepository,
    private val trackerRepository: TrackerRepository,
    private val serverProfileStore: ServerProfileStore,
    private val serverAdminRepository: ServerAdminRepository,
    private val configStore: ServerConfigStore,
    @ApplicationContext private val context: Context,
    private val imageCacheStore: ImageCacheStore,
    private val catalogCache: CatalogCache,
    private val contentChangeBus: ContentChangeBus,
    private val contentRowRefresher: ContentRowRefresher,
    private val serverReachability: ServerReachability,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SeriesDetailUiState())
    val uiState: StateFlow<SeriesDetailUiState> = _uiState.asStateFlow()

    private val bookBatchController = BatchOperationController()
    val bookBatchState = bookBatchController.state
    val offline = serverReachability.offline

    /** One-shot komf and selection-batch notifications consumed as detail-page snackbars. */
    private val _komfEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val komfEvents: SharedFlow<String> = _komfEvents.asSharedFlow()

    private val _collections = MutableStateFlow<List<ListEntry>?>(null)
    val collections: StateFlow<List<ListEntry>?> = _collections.asStateFlow()

    private val _readLists = MutableStateFlow<List<ListEntry>?>(null)
    val readLists: StateFlow<List<ListEntry>?> = _readLists.asStateFlow()

    /** Overlay query for this series' books; changing it deliberately starts a fresh filtered result set. */
    private val _bookBrowseOptions = MutableStateFlow(defaultBrowseOptions(BrowseContentType.Books))
    val bookBrowseOptions: StateFlow<BrowseOptions> = _bookBrowseOptions.asStateFlow()

    /** Full DTO membership behind the picker rows; a partial match must remain actionable. */
    private val _readListMembers = MutableStateFlow<Map<Int, Set<String>>>(emptyMap())
    private var readListsJob: Job? = null

    private val _downloaded = MutableStateFlow<Map<Int, Boolean>>(emptyMap())

    /** Whether each book (by stableId) is fully downloaded locally. */
    val downloaded: StateFlow<Map<Int, Boolean>> = _downloaded.asStateFlow()

    private var loadedId: Int? = null
    /** The entry the current state content belongs to (content resets when the entry changes, but a forced
     *  refresh of the same entry keeps it). */
    private var contentId: Int? = null
    private var contentJob: Job? = null
    private var loadJob: Job? = null
    private var continueJob: Job? = null
    private var selectAllJob: Job? = null
    private var downloadedJob: Job? = null
    /** Bumped for every whole-window load so a late append cannot overwrite a newer query. */
    private var generation = 0
    private var displayedOptions: BrowseOptions? = null
    /** Full filtered snapshot only when Select All needs members outside the display window. */
    private var selectionBooks: List<Book>? = null

    /** [SystemClock.elapsedRealtime] of the last full read, used to skip a redundant settle re-read. */
    private var lastReloadAtMs = 0L

    /** DTO id of the current detail (used by komf calls and for refreshing after a job completes). */
    private var dtoId: String? = null
    private var komfSearchJob: Job? = null
    private var trackerLinksJob: Job? = null

    /** The same paged source backs the first load, infinite scroll and same-query content refreshes. */
    private val booksFeed = PagedFeed(
        pageSize = SERIES_BOOK_PAGE_SIZE,
        identity = { book: Book -> book.id },
        fetch = { page, size ->
            dtoId?.let { seriesDtoId ->
                searchRepository.browseBooksPage(
                    libraryIds = null,
                    options = _bookBrowseOptions.value,
                    page = page,
                    size = size,
                    extraConditions = listOf(leafCondition("seriesId", "is", seriesDtoId)),
                )
            }
        },
    )

    init {
        // The admin role gates the series/book card menus and the komf entries; follow the active session so a
        // server switch re-evaluates them instead of keeping the previous server's answer. The Trackers
        // capability is followed too: the server/info probe can land after load(), and the section then has to
        // appear without re-entering the page (load() seeds the same value, so this only reports changes).
        viewModelScope.launch {
            combine(
                serverAdminRepository.adminStatus,
                serverProfileStore.profile,
            ) { isAdmin, profile ->
                DetailCapabilities(
                    isAdmin = isAdmin,
                    komfAvailable = isAdmin && profile?.features?.contains(ServerFeature.Komf) == true,
                    trackerSupported = profile?.features?.contains(ServerFeature.Trackers) == true,
                )
            }.collect { capabilities ->
                val wasTrackerSupported = _uiState.value.trackerSupported
                _uiState.update {
                    it.copy(
                        isAdmin = capabilities.isAdmin,
                        komfAvailable = capabilities.komfAvailable,
                        trackerSupported = capabilities.trackerSupported,
                    )
                }
                // Support just turned on: read the bindings the earlier read could not ask for.
                if (capabilities.trackerSupported && !wasTrackerSupported) refreshTrackerLinks()
            }
        }
        viewModelScope.launch {
            downloadRepository.downloadedIndex.collect {
                updateSeriesDownloaded()
                if (loadedId != null && _bookBrowseOptions.value.downloadFilter != BrowseDownloadFilter.All) {
                    reloadBooks()
                }
            }
        }
    }

    fun load(stableId: Int) {
        if (loadedId == stableId) return
        loadedId = stableId
        val gen = ++generation
        val session = sessionManager.activeSession.value
        val signedIn = session.isSignedIn
        val isLocal = session is ActiveSession.Local
        val dtoId = detailRepository.seriesDtoId(stableId)
        this.dtoId = dtoId
        val sameContent = contentId == stableId && displayedOptions == _bookBrowseOptions.value
        val currentBooks = if (sameContent) _uiState.value.books.orEmpty() else emptyList()
        val keepPages = if (sameContent) booksFeed.page else 0
        if (!sameContent) selectionBooks = null
        // When the entry changes, clear the previous entry's content and its satellite state so stale data
        // does not flash during loading; a forced refresh of the same entry (re-entered after reloadDetail
        // cleared loadedId) keeps the content and refreshes silently.
        loadJob?.cancel()
        continueJob?.cancel()
        if (contentId != stableId) {
            _uiState.value = SeriesDetailUiState(hasSession = signedIn, isLocal = isLocal)
            _readLists.value = null
            _readListMembers.value = emptyMap()
            _collections.value = null
            _downloaded.value = emptyMap()
        }
        if (!signedIn || dtoId == null) {
            _uiState.update {
                it.copy(
                    hasSession = signedIn,
                    loading = false,
                    komfAvailable = false,
                    trackerSupported = trackerRepository.supported,
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                hasSession = true,
                isLocal = isLocal,
                loading = true,
                error = null,
                booksLoadingMore = false,
                booksAppendError = false,
                continueBook = it.continueBook.takeIf { sameContent },
            )
        }
        loadJob = viewModelScope.launch {
            lastReloadAtMs = SystemClock.elapsedRealtime()
            try {
                val (seriesDto, bookItems) = coroutineScope {
                    val s = async { detailRepository.seriesDetail(dtoId) }
                    val b = async {
                        booksFeed.reload(currentBooks, keepPages, newQuery = !sameContent)
                    }
                    s.await() to b.await()
                }
                // komf capability gate: kmrs feature + admin (mirrors KomfIntegrationStore)
                // A device-only library has no server roles: the saved server's admin flag must not
                // re-enable komf here.
                val isAdmin = sessionManager.activeSession.value is ActiveSession.Komga &&
                    configStore.config.first()?.isAdmin == true
                val komfAvailable = serverProfileStore.hasFeature(ServerFeature.Komf) && isAdmin
                if (gen != generation) return@launch
                // The reading target belongs to the whole filtered query, not just the first loaded page.
                val resolvedContinue = try {
                    resolveContinueBook(dtoId, _bookBrowseOptions.value)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val continueTarget = resolvedContinue ?: continueReadingBook(bookItems)
                // Membership collections: failures yield an empty list and never block the detail body
                val memberships = detailRepository.seriesCollections(dtoId)
                    .map { it.toListEntry() }
                if (gen != generation) return@launch
                val books = bookItems
                mergeSelectionRows(books)
                _uiState.update {
                    it.copy(
                        loading = false,
                        series = seriesDto?.toUiSeries(),
                        books = books,
                        continueBook = continueTarget,
                        booksLoadingMore = false,
                        booksHasMore = booksFeed.hasMore,
                        booksTotal = pagedBookTotal(books.size),
                        booksAppendError = false,
                        seriesThumbnail = detailRepository.seriesThumbnailUrl(dtoId),
                        collections = memberships,
                        komfAvailable = komfAvailable,
                        isAdmin = isAdmin,
                        trackerSupported = trackerRepository.supported,
                        editable = seriesDto?.metadata?.let { metadata ->
                            SeriesEditValues(
                                title = metadata.title,
                                titleSort = metadata.titleSort,
                                summary = metadata.summary,
                                status = metadata.status,
                                readingDirection = metadata.readingDirection,
                                language = metadata.language,
                                publisher = metadata.publisher,
                                ageRating = metadata.ageRating?.toString().orEmpty(),
                                totalBookCount = metadata.totalBookCount?.toString().orEmpty(),
                                genres = metadata.genres.toList(),
                                tags = metadata.tags.toList(),
                                links = metadata.links.map { it.label to it.url },
                                alternateTitles = metadata.alternateTitles.map { it.label to it.title },
                                sharingLabels = metadata.sharingLabels.toList(),
                                locks = SeriesEditLocks(
                                    titleLock = metadata.titleLock,
                                    titleSortLock = metadata.titleSortLock,
                                    summaryLock = metadata.summaryLock,
                                    statusLock = metadata.statusLock,
                                    readingDirectionLock = metadata.readingDirectionLock,
                                    languageLock = metadata.languageLock,
                                    publisherLock = metadata.publisherLock,
                                    ageRatingLock = metadata.ageRatingLock,
                                    totalBookCountLock = metadata.totalBookCountLock,
                                    genresLock = metadata.genresLock,
                                    tagsLock = metadata.tagsLock,
                                    linksLock = metadata.linksLock,
                                    alternateTitlesLock = metadata.alternateTitlesLock,
                                    sharingLabelsLock = metadata.sharingLabelsLock,
                                ),
                            )
                        },
                        libraryId = seriesDto?.libraryId,
                        created = seriesDto?.created,
                        lastModified = seriesDto?.lastModified,
                        alternateTitles = seriesDto?.metadata?.alternateTitles
                            ?.map { it.label to it.title }
                            .orEmpty(),
                    )
                }
                contentId = stableId
                displayedOptions = _bookBrowseOptions.value
                updateSeriesDownloaded()
                refreshDownloaded()
                autoDownloadUnreadIfEnabled()
                refreshTrackerLinks()
                observeContentChanges()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                _uiState.update {
                    it.copy(loading = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    /** Appends the next page of the same series/filter/sort query. */
    fun loadMoreBooks() {
        val state = _uiState.value
        if (dtoId == null || state.loading || state.booksLoadingMore || !state.booksHasMore) return
        val gen = generation
        val current = state.books.orEmpty()
        _uiState.update { it.copy(booksLoadingMore = true, booksAppendError = false) }
        viewModelScope.launch {
            try {
                val books = booksFeed.append(current)
                if (gen != generation) return@launch
                mergeSelectionRows(books)
                _uiState.update {
                    // A whole-window reload owns the rows if it started while this append was in flight.
                    if (it.loading) {
                        it.copy(booksLoadingMore = false)
                    } else {
                        it.copy(
                            books = books,
                            booksLoadingMore = false,
                            booksHasMore = booksFeed.hasMore,
                            booksTotal = pagedBookTotal(books.size),
                        )
                    }
                }
                refreshDownloaded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                _uiState.update { it.copy(booksLoadingMore = false, booksAppendError = true) }
            }
        }
    }

    /** Resolves iOS SeriesContinueReadingResolver's priority without loading the whole series. */
    private suspend fun resolveContinueBook(seriesDtoId: String, options: BrowseOptions): Book? {
        for (status in listOf("IN_PROGRESS", "UNREAD")) {
            val result = searchRepository.browseBooksPage(
                libraryIds = null,
                options = options,
                page = 0,
                size = 1,
                extraConditions = listOf(
                    leafCondition("seriesId", "is", seriesDtoId),
                    leafCondition("readStatus", "is", status),
                ),
            )
            result?.items?.firstOrNull()?.let { return it }
        }
        return null
    }

    private fun refreshContinueBook() {
        val seriesDtoId = dtoId ?: return
        val options = _bookBrowseOptions.value
        val gen = generation
        continueJob?.cancel()
        continueJob = viewModelScope.launch {
            val resolved = try {
                resolveContinueBook(seriesDtoId, options)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the last known target on a transient failure; an empty high-priority result and a
                // failed request are not equivalent when the target is beyond the loaded window.
                return@launch
            }
            val target = resolved ?: continueReadingBook(_uiState.value.books.orEmpty())
            if (gen != generation || dtoId != seriesDtoId) return@launch
            _uiState.update { it.copy(continueBook = target) }
        }
    }

    private fun pagedBookTotal(loaded: Int): Int? =
        (booksFeed.total ?: loaded.toLong().takeUnless { booksFeed.hasMore })
            ?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()

    private fun mergeSelectionRows(loaded: List<Book>) {
        val rows = loaded.associateBy { it.id }
        selectionBooks = selectionBooks?.map { rows[it.id] ?: it }
    }

    private fun updateSeriesDownloaded() {
        val seriesDtoId = dtoId
        val total = _uiState.value.series?.bookCount ?: 0
        val downloaded = seriesDtoId?.let { downloadRepository.downloadedIndex.value.series[it]?.downloaded } ?: 0
        val complete = total > 0 && downloaded >= total
        _uiState.update { it.copy(seriesDownloaded = complete) }
    }

    /** Applies every book condition to the server query instead of merely changing the chip row. */
    fun setBookBrowseOptions(options: BrowseOptions) {
        if (_bookBrowseOptions.value == options) return
        _bookBrowseOptions.value = options
        reloadDetail()
    }

    /** Loads the collections on demand (for the "add to collection" picker). */
    fun ensureCollectionsLoaded() {
        if (_collections.value != null) return
        viewModelScope.launch {
            // Offline: leave the picker empty rather than crashing the launch.
            val dtos = runCatching { listRepository.collections() }.getOrElse { return@launch }
            _collections.value = dtos.map { dto ->
                ListEntry(
                    id = StableIds.collection(dto.id),
                    title = dto.name,
                    count = dto.seriesIds.size,
                    hue = hueFor(dto.id),
                    pinned = false,
                )
            }
        }
    }

    /** Marks the whole series as read/unread; false means there is no DTO mapping (demo data, handled locally by the UI). */
    fun markSeriesRead(read: Boolean = true): Boolean {
        val dtoId = loadedId?.let { detailRepository.seriesDtoId(it) } ?: return false
        viewModelScope.launch {
            val ok = if (read) {
                actionRepository.markSeriesRead(dtoId)
            } else {
                actionRepository.markSeriesUnread(dtoId)
            }
            if (ok) {
                selectionBooks = selectionBooks?.map { it.copy(progress = if (read) 1f else null) }
                _uiState.update { state ->
                    val series = state.series
                    state.copy(
                        series = if (series == null) {
                            null
                        } else {
                            series.copy(
                                progress = if (read) 1f else null,
                                unreadCount = if (read) 0 else series.bookCount,
                            )
                        },
                        books = state.books?.map { b -> b.copy(progress = if (read) 1f else null) },
                    )
                }
                refreshContinueBook()
            }
        }
        return true
    }

    /** Adds the current series to a collection; false means there is no DTO mapping. */
    fun addToCollection(entry: ListEntry): Boolean {
        val seriesDtoId = loadedId?.let { detailRepository.seriesDtoId(it) } ?: return false
        val collectionDtoId = detailRepository.collectionDtoId(entry.id) ?: return false
        viewModelScope.launch {
            actionRepository.addSeriesToCollection(collectionDtoId, seriesDtoId)
        }
        return true
    }

    /** Adds every book of the series to a read list (Komga read lists accept books only); false means there is no DTO mapping. */
    fun addSeriesToReadList(entry: ListEntry): Boolean {
        val seriesDtoId = loadedId?.let { detailRepository.seriesDtoId(it) } ?: return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        viewModelScope.launch {
            val bookDtoIds = detailRepository.seriesBooks(seriesDtoId).map { it.id }
            if (bookDtoIds.isNotEmpty()) {
                actionRepository.addBooksToReadList(readListDtoId, bookDtoIds)
            }
        }
        return true
    }

    /**
     * Loads the read lists on demand (for the "add to reading list" picker). Every opening re-reads
     * membership: a previous add/create must not leave a target enabled or disabled from an old snapshot.
     */
    fun ensureReadListsLoaded() {
        val stableId = loadedId ?: return
        val clients = sessionManager.clients.value
        // On My Device reads its lists from the local catalog; it has no client to wait for.
        if (clients == null && sessionManager.activeSession.value !is ActiveSession.Local) return
        readListsJob?.cancel()
        readListsJob = viewModelScope.launch {
            val dtos = runCatching { listRepository.readLists() }.getOrElse { return@launch }
            if (loadedId != stableId || sessionManager.clients.value !== clients) return@launch
            val entries = dtos.map { dto ->
                ListEntry(
                    id = StableIds.readList(dto.id),
                    title = dto.name,
                    count = dto.bookIds.size,
                    hue = hueFor(dto.id),
                    pinned = false,
                )
            }
            _readLists.value = entries
            _readListMembers.value = entries.zip(dtos).associate { (entry, dto) ->
                entry.id to dto.bookIds.toSet()
            }
        }
    }

    /**
     * Select All covers the whole filtered query. The full snapshot is fetched only for this explicit action;
     * ordinary scrolling and batch actions on hand-picked visible rows never pay for it.
     */
    fun selectAllBooks(onComplete: (Set<Int>?) -> Unit): Boolean {
        val seriesDtoId = dtoId ?: return false
        if (!_uiState.value.hasSession) return false
        if (!_uiState.value.booksHasMore) {
            val books = _uiState.value.books.orEmpty()
            selectionBooks = books
            _uiState.update { it.copy(booksTotal = books.size) }
            onComplete(books.mapTo(mutableSetOf()) { it.id })
            return true
        }
        val gen = generation
        val options = _bookBrowseOptions.value
        selectAllJob?.cancel()
        selectAllJob = viewModelScope.launch {
            val result = try {
                searchRepository.browseBooksPage(
                    libraryIds = null,
                    options = options,
                    extraConditions = listOf(leafCondition("seriesId", "is", seriesDtoId)),
                    unpaged = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (gen != generation || dtoId != seriesDtoId || options != _bookBrowseOptions.value) {
                onComplete(null)
                return@launch
            }
            val books = result?.items
            if (books == null) {
                onComplete(null)
            } else {
                selectionBooks = books
                _uiState.update { it.copy(booksTotal = books.size) }
                onComplete(books.mapTo(mutableSetOf()) { it.id })
            }
        }
        return true
    }

    private fun selectionSource(): List<Book> = selectionBooks ?: _uiState.value.books.orEmpty()

    /** Selected stable ids in full query/display order, including members outside the loaded window. */
    fun selectedBookStableIds(stableIds: Set<Int>): List<Int> =
        selectionSource().filter { it.id in stableIds }.map { it.id }

    /**
     * Batch-marks books in display order. The completion receives only failed stable ids, allowing
     * selection mode to stay open for a retry without repeating writes that already succeeded.
     */
    fun markBooksRead(
        stableIds: Set<Int>,
        read: Boolean,
        onComplete: (Set<Int>) -> Unit = {},
    ): Boolean {
        val pairs = selectionSource()
            .filter { it.id in stableIds }
            .mapNotNull { book -> detailRepository.bookDtoId(book.id)?.let { book to it } }
        if (pairs.isEmpty()) return false
        val batchSeriesDtoId = dtoId
        viewModelScope.launch {
            val outcome = bookBatchActions.mark(
                ids = pairs.map { it.second },
                read = read,
                controller = bookBatchController,
            )
            if (batchSeriesDtoId != dtoId) {
                onComplete(emptySet())
                return@launch
            }
            outcome.failureMessage(context)?.let { _komfEvents.emit(it) }
            onComplete(retryBookSelection(stableIds, pairs, outcome.failed.toSet()))
        }
        return true
    }

    /** Selected DTO ids in the same book order used by list creation and sequential batch writes. */
    fun selectedBookDtoIds(stableIds: Set<Int>): List<String> = selectionSource()
        .filter { it.id in stableIds }
        .mapNotNull { detailRepository.bookDtoId(it.id) }

    suspend fun loadSelectedBookMetadata(stableIds: Set<Int>): BookBatchMetadataLoadResult =
        detailRepository.loadBookBatchMetadata(selectedBookDtoIds(stableIds))

    /** A target is already-in only when its full membership contains every selected DTO id. */
    fun listsAlreadyContaining(stableIds: Set<Int>): Set<Int> {
        val selectedDtoIds = selectedBookDtoIds(stableIds).toSet()
        if (selectedDtoIds.isEmpty()) return emptySet()
        return _readListMembers.value.filterValues { it.containsAll(selectedDtoIds) }.keys
    }

    fun updateSelectedBookMetadata(
        stableIds: Set<Int>,
        bodies: Map<String, JsonObject>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        if (!_uiState.value.isAdmin) return false
        val pairs = selectionSource()
            .filter { it.id in stableIds }
            .mapNotNull { book -> detailRepository.bookDtoId(book.id)?.let { book to it } }
        if (pairs.isEmpty()) return false
        val batchSeriesDtoId = dtoId
        viewModelScope.launch {
            val outcome = bookBatchActions.updateMetadata(
                pairs.map { it.second }, bodies, bookBatchController,
            )
            if (batchSeriesDtoId != dtoId) {
                onComplete(emptySet())
                return@launch
            }
            outcome.completionMessage(context, R.string.batch_books_updated)?.let { _komfEvents.emit(it) }
            onComplete(retryBookSelection(stableIds, pairs, outcome.failed.toSet()))
        }
        return true
    }

    /** Batch-downloads the selected books; false means there is no real downloadable book. */
    fun downloadBooks(stableIds: Set<Int>): Boolean {
        if (sessionManager.clients.value == null) return false
        val books = selectionSource().filter { it.id in stableIds }
        val seriesBookCount = _uiState.value.series?.bookCount ?: books.size
        var enqueued = false
        books.forEach { book ->
            val dtoId = detailRepository.bookDtoId(book.id) ?: return@forEach
            downloadRepository.enqueueBook(
                dtoId,
                book.title,
                book.pageCount,
                mediaType = book.mediaType,
                epubDivinaCompatible = book.epubDivinaCompatible,
                seriesDtoId = book.seriesDtoId,
                seriesBookCount = seriesBookCount,
            )
            enqueued = true
        }
        if (enqueued) refreshDownloaded()
        return enqueued
    }

    /** Batch-adds books to a reading list; false means the picker entry or the books lack real DTO mappings. */
    fun addBooksToReadList(
        entry: ListEntry,
        stableIds: Set<Int>,
        onComplete: (Boolean) -> Unit = {},
    ): Boolean {
        if (!_uiState.value.isAdmin) return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        // Keep display/series order rather than Set iteration order when appending list members.
        val bookDtoIds = selectionSource()
            .filter { it.id in stableIds }
            .mapNotNull { detailRepository.bookDtoId(it.id) }
        if (bookDtoIds.isEmpty() || bookDtoIds.size != stableIds.size) return false
        viewModelScope.launch {
            val outcome = bookBatchController.run(listOf(readListDtoId)) {
                if (!actionRepository.addBooksToReadList(readListDtoId, bookDtoIds)) {
                    throw IllegalStateException("Read list membership update failed")
                }
            }
            val ok = outcome.failed.isEmpty()
            if (!ok) {
                val action = context.getString(R.string.book_add_to_readlist)
                _komfEvents.emit(context.getString(R.string.common_action_failed_retry, action))
            } else {
                ensureReadListsLoaded()
            }
            onComplete(ok)
        }
        return true
    }

    /**
     * Deletes selected book files and removes only successful ids from the local list. Cache cleanup
     * is owned by [BookBatchActions] per item, so one failed request no longer leaves half the batch stale.
     */
    fun deleteBooks(stableIds: Set<Int>, onComplete: (Set<Int>) -> Unit) {
        if (!_uiState.value.isAdmin) {
            onComplete(stableIds)
            return
        }
        val pairs = selectionSource()
            .filter { it.id in stableIds }
            .mapNotNull { book -> detailRepository.bookDtoId(book.id)?.let { book to it } }
        if (pairs.isEmpty()) {
            _komfEvents.tryEmit(context.getString(R.string.detail_delete_failed))
            onComplete(stableIds)
            return
        }
        val batchSeriesDtoId = dtoId
        viewModelScope.launch {
            val outcome = bookBatchActions.deleteFiles(
                ids = pairs.map { it.second },
                controller = bookBatchController,
            )
            if (batchSeriesDtoId != dtoId) {
                onComplete(emptySet())
                return@launch
            }
            val succeededDtoIds = outcome.succeeded.toSet()
            val removedIds = pairs.filter { it.second in succeededDtoIds }.map { it.first.id }.toSet()
            if (removedIds.isNotEmpty()) {
                selectionBooks = selectionBooks?.filterNot { it.id in removedIds }
                _uiState.update { state ->
                    state.copy(
                        books = state.books?.filterNot { it.id in removedIds },
                        booksTotal = state.booksTotal?.let { (it - removedIds.size).coerceAtLeast(0) },
                    )
                }
                refreshDownloaded()
            }
            outcome.completionMessage(context, R.string.batch_books_deleted)?.let { _komfEvents.emit(it) }
            onComplete(retryBookSelection(stableIds, pairs, outcome.failed.toSet()))
        }
    }

    private fun retryBookSelection(
        selectedIds: Set<Int>,
        pairs: List<Pair<Book, String>>,
        failedDtoIds: Set<String>,
    ): Set<Int> {
        val currentIds = selectionSource().map { it.id }.toSet()
        val retryInput = selectedIds.filter { it in currentIds }.toSet()
        val mappedIds = pairs.map { it.first.id }.toSet()
        val failedStableIds = pairs.filter { it.second in failedDtoIds && it.first.id in currentIds }
            .map { it.first.id }
        return (retryInput - mappedIds) + failedStableIds
    }

    /** Downloads every book of the series; the full membership is resolved only for this explicit action. */
    fun downloadSeries(): Boolean {
        val seriesDtoId = dtoId ?: return false
        if (sessionManager.clients.value == null) return false
        viewModelScope.launch {
            val books = try {
                detailRepository.seriesBooks(seriesDtoId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (dtoId != seriesDtoId) return@launch
            books.forEach { book ->
                downloadRepository.enqueueBook(
                    book.id,
                    book.metadata.title.ifBlank { book.name },
                    book.media.pagesCount,
                    mediaType = book.media.mediaType,
                    epubDivinaCompatible = book.media.epubDivinaCompatible,
                    seriesDtoId = seriesDtoId,
                    seriesBookCount = books.size,
                )
            }
            refreshDownloaded()
        }
        return true
    }

    /** Auto-download unread covers the complete series, including books beyond the loaded display window. */
    private suspend fun autoDownloadUnreadIfEnabled() {
        if (_uiState.value.isLocal || sessionManager.clients.value == null) return
        if (!downloadRepository.autoDownloadUnread.first()) return
        val seriesDtoId = dtoId ?: return
        val unread = searchRepository.browseBooksPage(
            libraryIds = null,
            options = defaultBrowseOptions(BrowseContentType.Books),
            extraConditions = listOf(
                leafCondition("seriesId", "is", seriesDtoId),
                leafCondition("readStatus", "isNot", "READ"),
            ),
            unpaged = true,
        ) ?: return
        val seriesBookCount = _uiState.value.series?.bookCount ?: 0
        unread.items.forEach { book ->
            val bookDtoId = detailRepository.bookDtoId(book.id) ?: return@forEach
            if (!downloadRepository.isBookDownloaded(bookDtoId)) {
                downloadRepository.enqueueBook(
                    bookDtoId,
                    book.title,
                    book.pageCount,
                    mediaType = book.mediaType,
                    epubDivinaCompatible = book.epubDivinaCompatible,
                    seriesDtoId = seriesDtoId,
                    seriesBookCount = seriesBookCount,
                )
            }
        }
    }

    fun refreshDownloaded() {
        val books = _uiState.value.books ?: return
        val ids = books.map { it.id }
        downloadedJob?.cancel()
        downloadedJob = viewModelScope.launch {
            val map = books.mapNotNull { book ->
                val dtoId = detailRepository.bookDtoId(book.id) ?: return@mapNotNull null
                book.id to downloadRepository.isBookDownloaded(dtoId)
            }.toMap()
            // An older, smaller page must not overwrite the map after a newer page has landed.
            if (ids != _uiState.value.books.orEmpty().map { it.id }) return@launch
            _downloaded.value = map
        }
    }

    /** Tracker binding refresh: only fetched when the kmrs Trackers capability exists; failures keep the old values
     *  (mirroring the TrackerSeriesView reload). A capability change can fire this while a read is in flight, so
     *  the previous read is cancelled and the newest answer wins instead of racing it. */
    fun refreshTrackerLinks() {
        if (!trackerRepository.supported) return
        val dtoId = dtoId ?: return
        trackerLinksJob?.cancel()
        trackerLinksJob = viewModelScope.launch {
            val links = trackerRepository.links(dtoId)
            val enriched = coroutineScope {
                links.map { link ->
                    async {
                        val remoteState =
                            trackerRepository.remoteState(link.provider, link.trackId)
                        link.toUiTrackerLink(state = remoteState)
                    }
                }.awaitAll()
            }
            _uiState.update { it.copy(trackerLinks = enriched) }
        }
    }

    /** komf search (300ms debounce; mirrors the task(id:) debounce semantics of KomfIdentifySheet). */
    fun komfSearch(query: String) {
        komfSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(komfSearching = false, komfSearchFailed = false, komfSearchResults = emptyList())
            }
            return
        }
        val dtoId = dtoId ?: return
        val libraryId = _uiState.value.libraryId ?: return
        komfSearchJob = viewModelScope.launch {
            delay(300)
            _uiState.update { it.copy(komfSearching = true, komfSearchFailed = false) }
            val results = komfRepository.search(trimmed, libraryId, dtoId)
            _uiState.update {
                if (results == null) {
                    it.copy(komfSearching = false, komfSearchFailed = true, komfSearchResults = emptyList())
                } else {
                    it.copy(komfSearching = false, komfSearchResults = results)
                }
            }
        }
    }

    /** Submits the komf identify request; on success the sheet closes and the job starts polling (mirrors submit()). */
    fun komfIdentify(
        provider: String,
        providerSeriesId: String,
        onSubmitted: () -> Unit,
        onFailed: () -> Unit,
    ) {
        val dtoId = dtoId ?: return onFailed()
        viewModelScope.launch {
            val jobId = komfRepository.identify(_uiState.value.libraryId, dtoId, provider, providerSeriesId)
            if (jobId != null) {
                onSubmitted()
                _komfEvents.emit(context.getString(R.string.komf_event_identify_submitted))
                trackKomfJob(jobId)
            } else {
                onFailed()
            }
        }
    }

    /** Matches with komf (mirrors KomfMenu.match). */
    fun komfMatch() {
        val dtoId = dtoId ?: return
        val libraryId = _uiState.value.libraryId ?: return
        if (_uiState.value.komfJobRunning) return
        viewModelScope.launch {
            val jobId = komfRepository.match(libraryId, dtoId)
            if (jobId != null) {
                _komfEvents.emit(context.getString(R.string.komf_event_match_submitted))
                trackKomfJob(jobId)
            } else {
                _komfEvents.emit(context.getString(R.string.komf_event_match_failed))
            }
        }
    }

    /** Resets komf (not a job: on success the detail is refreshed directly, mirroring resetSeries). */
    fun komfReset() {
        val dtoId = dtoId ?: return
        val libraryId = _uiState.value.libraryId ?: return
        viewModelScope.launch {
            if (komfRepository.reset(libraryId, dtoId)) {
                _komfEvents.emit(context.getString(R.string.komf_event_reset_done))
                reloadDetail()
            } else {
                _komfEvents.emit(context.getString(R.string.komf_event_reset_failed))
            }
        }
    }

    /** Analyzes the series (admin only; the analysis is async on the server, so the call result is the outcome). */
    fun analyzeSeries(onDone: (Boolean) -> Unit) {
        val dtoId = dtoId ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.analyzeSeries(dtoId)) }
    }

    /** Refreshes the series metadata; the write signal re-reads the detail on success. */
    fun refreshSeriesMetadata(onDone: (Boolean) -> Unit) {
        val dtoId = dtoId ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.refreshSeriesMetadata(dtoId)) }
    }

    /** Deletes the series files; on success the page navigates back. */
    fun deleteSeries(onDone: (Boolean) -> Unit) {
        val dtoId = dtoId ?: return onDone(false)
        viewModelScope.launch {
            val ok = actionRepository.deleteSeries(dtoId)
            if (ok) catalogCache.deleteSeries(dtoId)
            onDone(ok)
        }
    }

    /** Komga web URL of the series (used for sharing). */
    fun seriesWebUrl(): String? {
        val clients = sessionManager.clients.value ?: return null
        val dtoId = dtoId ?: return null
        return "${clients.baseUrl}/series/$dtoId"
    }

    /** Polls the job to its final state; completion/timeout refreshes the detail on a best-effort basis (mirrors KomfJobTracker). */
    private fun trackKomfJob(jobId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(komfJobRunning = true) }
            komfRepository.trackJob(jobId).collect { state ->
                when (state) {
                    KomfJobState.Running -> Unit
                    KomfJobState.Completed -> {
                        _komfEvents.emit(context.getString(R.string.komf_event_job_completed))
                        reloadDetail()
                    }
                    is KomfJobState.Failed -> {
                        val message = state.message?.takeIf { it.isNotBlank() }?.let {
                            context.getString(R.string.komf_event_job_failed_with_reason, it)
                        } ?: context.getString(R.string.komf_event_job_failed)
                        _komfEvents.emit(message)
                    }
                    KomfJobState.TimedOut -> {
                        _komfEvents.emit(context.getString(R.string.komf_event_job_tracking_stopped))
                        reloadDetail()
                    }
                }
            }
            _uiState.update { it.copy(komfJobRunning = false) }
        }
    }

    /** Reloads the detail after a job completes (resets loadedId and re-enters the normal load path). */
    private fun reloadDetail() {
        val stableId = loadedId ?: return
        loadedId = null
        load(stableId)
    }

    /**
     * Saves the series metadata; a null body means nothing changed (close immediately without a request).
     * On success the write signal re-reads the detail so the hero/summary/chips reflect the server data.
     */
    fun saveMetadata(body: JsonObject?, onDone: (Boolean) -> Unit) {
        val seriesDtoId = dtoId
        if (body == null) {
            onDone(true)
            return
        }
        if (seriesDtoId == null) {
            _komfEvents.tryEmit(context.getString(R.string.detail_save_failed_no_server_data))
            onDone(false)
            return
        }
        viewModelScope.launch {
            val ok = actionRepository.updateSeriesMetadata(seriesDtoId, body)
            if (!ok) _komfEvents.tryEmit(context.getString(R.string.detail_save_failed))
            onDone(ok)
        }
    }

    /** Re-reads the current filtered window; never replaces it with an unpaged, default-sorted series query. */
    private fun reloadBooks() {
        if (dtoId == null) return
        val gen = ++generation
        val current = _uiState.value.books.orEmpty()
        val keepPages = booksFeed.page
        lastReloadAtMs = SystemClock.elapsedRealtime()
        loadJob?.cancel()
        _uiState.update {
            it.copy(loading = true, booksLoadingMore = false, booksAppendError = false, error = null)
        }
        loadJob = viewModelScope.launch {
            try {
                val books = booksFeed.reload(current, keepPages)
                if (gen != generation) return@launch
                mergeSelectionRows(books)
                _uiState.update {
                    it.copy(
                        loading = false,
                        books = books,
                        booksHasMore = booksFeed.hasMore,
                        booksTotal = pagedBookTotal(books.size),
                    )
                }
                refreshDownloaded()
                refreshContinueBook()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                _uiState.update {
                    it.copy(loading = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    /**
     * Writes issued here or on another screen: read state is patched into the rows already on screen,
     * everything else (a renamed, created or deleted entity) re-reads what it must.
     *
     * The header is the one thing a patched book cannot fix: its progress and unread count are aggregates the
     * server computes over the whole series, so book changes settle into a quiet header re-read.
     *
     * Server-side changes (SSE) arrive as [ContentChangeKind.Touched]: ids only, so the reload path fetches those
     * rows and then settles the header, which is what the old 3s "reload the whole book list" timer did.
     */
    private fun observeContentChanges() {
        if (contentJob != null) return
        contentJob = viewModelScope.launch {
            contentChangeBus.observeChanges(
                patch = { patchContentChange(it) },
                reload = { change ->
                    when {
                        // A coalesced batch arrives as Unknown: it carries no ids to re-read, so re-run the
                        // whole screen rather than letting applyTouched quietly drop it.
                        change is ContentChange.Unknown -> reloadDetail()
                        change.kind == ContentChangeKind.Touched -> applyTouched(change)
                        change is ContentChange.Books -> reloadBooks()
                        else -> reloadDetail()
                    }
                },
                settle = { settleHeader() },
            )
        }
    }

    /** Fetch touched rows by DTO id so a relevant change is still seen when its row is beyond the loaded window. */
    private suspend fun applyTouched(change: ContentChange) {
        when (change) {
            is ContentChange.Books -> {
                val currentLibrary = _uiState.value.libraryId
                if (change.libraryId != null && currentLibrary != null && change.libraryId != currentLibrary) return
                val rows = contentRowRefresher.books(change.dtoIds)
                if (rows.isEmpty()) return
                val shown = _uiState.value.books.orEmpty().map { it.id }.toSet()
                val visibleRows = rows.filterKeys { it in shown }
                val affectsSeries = visibleRows.isNotEmpty() || rows.values.any { it.seriesDtoId == dtoId }
                if (!affectsSeries) return
                selectionBooks = selectionBooks?.map { rows[it.id] ?: it }
                _uiState.update { st -> st.copy(books = st.books?.map { row -> rows[row.id] ?: row }) }
                reloadHeader()
                refreshTrackerLinks()
                if (visibleRows.isEmpty()) reloadBooks() else refreshContinueBook()
            }

            is ContentChange.Series -> {
                val ids = detailRepository.stableIdsOf(change)
                if (ids.isNotEmpty() && touchesThisPage(change, ids)) reloadHeader()
            }

            else -> Unit
        }
    }

    private fun patchContentChange(change: ContentChange): PatchOutcome {
        val ids = detailRepository.stableIdsOf(change)
        val currentLibrary = _uiState.value.libraryId
        if (change is ContentChange.Books && change.libraryId != null && currentLibrary != null &&
            change.libraryId != currentLibrary
        ) {
            return PatchOutcome.Patched
        }
        return when (change.kind) {
            // Ids without values: the reload path fetches these rows and patches them.
            ContentChangeKind.Touched -> PatchOutcome.Declined
            ContentChangeKind.ReadStateChanged -> {
                val read = change.read ?: return PatchOutcome.Patched
                when (change) {
                    is ContentChange.Series -> patchSeriesRead(ids, read)
                    is ContentChange.Books -> patchBooksRead(ids, read)
                    else -> PatchOutcome.Patched
                }
            }
            // A reader flushed its page on exit: the book rows keep their own fraction, the series header would
            // need the server's aggregate, so it settles into a header re-read.
            ContentChangeKind.ProgressChanged -> {
                val progress = change.progress ?: return PatchOutcome.Patched
                if (change is ContentChange.Books) patchBooksProgress(ids, progress) else PatchOutcome.Patched
            }
            // Collection/read-list membership is not mirrored here (the chips are the server's list);
            // adding this series to a collection never reloaded before, so it still does not.
            ContentChangeKind.MembershipChanged -> PatchOutcome.Patched
            // Renamed, re-analyzed or deleted: only the rows this page shows need a re-read. Its own
            // deletion closes the page, so there is nothing left to refresh.
            else -> {
                val touches = touchesThisPage(change, ids)
                val ownDeletion = change is ContentChange.Series &&
                    change.kind == ContentChangeKind.Deleted &&
                    touches
                // A paged-out book can still affect membership, filtering or sort order. A library-scoped
                // book change therefore re-reads the window even when none of its ids is currently visible.
                val possibleBookChange = change is ContentChange.Books &&
                    (change.libraryId == null || change.libraryId == currentLibrary)
                if ((!touches && !possibleBookChange) || ownDeletion) {
                    PatchOutcome.Patched
                } else {
                    PatchOutcome.Declined
                }
            }
        }
    }

    /**
     * Re-reads only the series header, for the aggregates a book patch cannot recompute (progress and unread
     * count). Leaves the book rows, the scroll position and the loading state alone.
     *
     * Skipped when the page reloaded just now: SSE re-reads the books on its own 3s debounce and a full load may
     * have just landed, which already read the post-write aggregates.
     */
    private fun settleHeader() {
        refreshContinueBook()
        if (SystemClock.elapsedRealtime() - lastReloadAtMs < SETTLE_SUPPRESS_MILLIS) return
        reloadHeader()
    }

    /** Re-reads the header now: used by the settle path and by a server-side change that has already settled. */
    private fun reloadHeader() {
        val seriesDtoId = dtoId ?: return
        viewModelScope.launch {
            val dto = runCatching { detailRepository.seriesDetail(seriesDtoId) }.getOrNull() ?: return@launch
            if (dtoId != seriesDtoId) return@launch
            lastReloadAtMs = SystemClock.elapsedRealtime()
            _uiState.update { it.copy(series = dto.toUiSeries()) }
            // A membership change can alter bookCount without changing the download index itself.
            updateSeriesDownloaded()
        }
    }

    private fun touchesThisPage(change: ContentChange, ids: Set<Int>): Boolean = when (change) {
        is ContentChange.Series -> _uiState.value.series?.id?.let { it in ids } == true
        is ContentChange.Books -> {
            val shown = (_uiState.value.books.orEmpty() + selectionBooks.orEmpty()).map { it.id }
            ids.any { it in shown }
        }
        else -> false
    }

    // Book.progress uses null for unread; 0f means a started book positioned at its first page.
    private fun patchSeriesRead(ids: Set<Int>, read: Boolean): PatchOutcome {
        val series = _uiState.value.series
        if (series?.id?.let { it in ids } != true) return PatchOutcome.Patched
        selectionBooks = selectionBooks?.map { it.copy(progress = if (read) 1f else null) }
        _uiState.update {
            it.copy(
                series = series.copy(
                    progress = if (read) 1f else null,
                    unreadCount = if (read) 0 else series.bookCount,
                ),
                // "Mark series read" also completes every book on the server.
                books = it.books?.map { book -> book.copy(progress = if (read) 1f else null) },
            )
        }
        refreshContinueBook()
        return PatchOutcome.Patched
    }

    private fun patchBooksRead(ids: Set<Int>, read: Boolean): PatchOutcome {
        selectionBooks = selectionBooks?.map { book ->
            if (book.id in ids) book.copy(progress = if (read) 1f else null) else book
        }
        if (_uiState.value.books?.any { it.id in ids } == true) {
            _uiState.update {
                it.copy(books = it.books?.map { book ->
                    if (book.id in ids) book.copy(progress = if (read) 1f else null) else book
                })
            }
        }
        // An unloaded row can still be the next reading target and still changes the series aggregates.
        return PatchOutcome.PendingSettle
    }

    private fun patchBooksProgress(ids: Set<Int>, progress: Float): PatchOutcome {
        selectionBooks = selectionBooks?.map { book ->
            if (book.id in ids) book.copy(progress = progress) else book
        }
        if (_uiState.value.books?.any { it.id in ids } == true) {
            _uiState.update {
                it.copy(books = it.books?.map { book ->
                    if (book.id in ids) book.copy(progress = progress) else book
                })
            }
        }
        return PatchOutcome.PendingSettle
    }

    /** Metadata baseline for editing a book from the series grid (the card only carries the card fields). */
    suspend fun bookMetadata(stableId: Int): BookDetailMeta? =
        detailRepository.bookDtoId(stableId)?.let { dtoId ->
            detailRepository.bookDetail(dtoId)?.toBookDetailMeta()
        }

    /** Book metadata save (the BookEditSheet flow, mirroring saveMetadata): no changes succeed directly. */
    fun saveBookMetadata(stableId: Int, baseTitle: String, draft: BookMetadataDraft, onDone: (Boolean) -> Unit) {
        val bookDtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        // Use the exact snapshot that initialized the editor. Re-fetching here would make untouched
        // stale fields look dirty if another client changed them while this sheet was open.
        val original = draft.baseline ?: return onDone(false)
        val body = draft.toUpdateDto(baseTitle, original) ?: return onDone(true)
        viewModelScope.launch {
            onDone(actionRepository.updateBookMetadata(bookDtoId, body))
        }
    }

    /** Re-analyzes a book (thin wrapper: dtoId lookup + ActionRepository). */
    fun analyzeBook(stableId: Int, onDone: (Boolean) -> Unit) {
        val bookDtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.analyzeBook(bookDtoId)) }
    }

    /** Refreshes the book metadata (thin wrapper). */
    fun refreshBookMetadata(stableId: Int, onDone: (Boolean) -> Unit) {
        val bookDtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.refreshBookMetadata(bookDtoId)) }
    }

    /** Deletes the book files (Komga book deletion = DELETE books/{id}/file; the write signal re-reads the list). */
    fun deleteBook(stableId: Int, onDone: (Boolean) -> Unit) {
        val bookDtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch {
            // Purge this book's cached pages while its page list still exists (see ImageCacheStore.clearBookPages).
            imageCacheStore.clearBookPages(bookDtoId)
            val ok = actionRepository.deleteBook(bookDtoId)
            if (ok) catalogCache.deleteBook(bookDtoId)
            onDone(ok)
        }
    }

    /** Web share link of a book ({baseUrl}/book/{dtoId}). */
    fun bookWebUrl(stableId: Int): String? {
        val bookDtoId = detailRepository.bookDtoId(stableId) ?: return null
        val clients = sessionManager.clients.value ?: return null
        return "${clients.baseUrl}/book/$bookDtoId"
    }

    /** Creates a collection from the picker's selection (Komga refuses empty ones); returns the new entry on success. */
    fun createCollectionEntry(
        name: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) {
        viewModelScope.launch {
            onDone(newCollectionEntry(listRepository, detailRepository, name, ordered, selection.seriesIds))
        }
    }

    /** Creates a read list from the picker's selection (its books, or the books of its series); same contract. */
    fun createReadListEntry(
        name: String,
        summary: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) {
        viewModelScope.launch {
            val entry = newReadListEntry(listRepository, detailRepository, name, summary, ordered, selection)
            if (entry != null) ensureReadListsLoaded()
            onDone(entry)
        }
    }
}

/**
 * A settle re-read within this window of the last read is redundant: SSE re-reads the book list on its own 3s
 * debounce, and a full load may have just landed, which already read the post-write aggregates.
 */
private const val SETTLE_SUPPRESS_MILLIS = 3_000L
private const val SERIES_BOOK_PAGE_SIZE = 50

/** Shared fallback for offline/query failures and for series whose books are all read. */
internal fun continueReadingBook(books: List<Book>): Book? =
    books.firstOrNull { it.progress != null && it.progress < 1f }
        ?: books.firstOrNull { it.progress == null }
        ?: books.firstOrNull()

/** Capability flags the session/profile combine of [SeriesDetailViewModel] pushes into the UI state. */
private data class DetailCapabilities(
    val isAdmin: Boolean,
    val komfAvailable: Boolean,
    val trackerSupported: Boolean,
)
