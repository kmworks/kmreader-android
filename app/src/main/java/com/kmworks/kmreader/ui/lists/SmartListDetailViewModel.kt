package com.kmworks.kmreader.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import android.os.SystemClock
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.BatchOperationController
import com.kmworks.kmreader.core.data.BatchOperationOutcome
import com.kmworks.kmreader.core.data.BookBatchActions
import com.kmworks.kmreader.core.data.BrowseOptionsStore
import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ListRepository
import com.kmworks.kmreader.core.data.SmartListRepository
import com.kmworks.kmreader.core.data.Paged
import com.kmworks.kmreader.core.data.PagedFeed
import com.kmworks.kmreader.core.data.PatchOutcome
import com.kmworks.kmreader.core.data.SeriesBatchActions
import com.kmworks.kmreader.core.data.observeChanges
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.data.toUiSeries
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.server.ServerAdminRepository
import com.kmworks.kmreader.core.server.ServerFeature
import com.kmworks.kmreader.core.server.ServerProfileStore
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.data.SampleData.ListEntry
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.data.SmartListTarget
import com.kmworks.kmreader.ui.components.completionMessage
import com.kmworks.kmreader.ui.components.failureMessage
import com.kmworks.kmreader.ui.components.notificationMessage
import com.kmworks.kmreader.ui.detail.BookBatchMetadataLoadResult
import com.kmworks.kmreader.ui.detail.loadBookBatchMetadata
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Smart list detail state; books/series == null keeps the sample demo UI. */
data class SmartListDetailUiState(
    val hasSession: Boolean = false,
    /** Active account identity used to invalidate loaded DTO ids and selection on direct A → B switches. */
    val instanceKey: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** DTO id resolved through the registry (a real list can be edited/deleted). */
    val hasRealSmartList: Boolean = false,
    val name: String? = null,
    val summary: String? = null,
    val target: SmartListTarget? = null,
    /** Raw server timestamps; SmartListHero applies the locale-aware labels and medium-date formatting. */
    val modifiedLabel: String? = null,
    val createdLabel: String? = null,
    val books: List<Book>? = null,
    val series: List<Series>? = null,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val total: Long? = null,
    /** Server search document, shown as a filter summary in the editor (null while loading). */
    val search: kotlinx.serialization.json.JsonObject? = null,
    /** Stored sharing; the editor prefills it and only admins can change it. */
    val visibility: String = SmartListVisibilityPrivate,
    val sharedWithUserIds: List<String> = emptyList(),
    /** Hero thumbnail (smart-list cover endpoint). */
    val heroThumbnail: String? = null,
    /** Pickers are loaded on demand; membership snapshots disable lists already containing the whole selection. */
    val collections: List<ListEntry>? = null,
    val readLists: List<ListEntry>? = null,
    val collectionMembers: Map<Int, Set<String>> = emptyMap(),
    val readListMembers: Map<Int, Set<String>> = emptyMap(),
    /** Batch Delete Files is admin-only; komf additionally requires the server capability. */
    val isAdmin: Boolean = false,
    /** kmrs `require_owner_or_admin`: a sharee (visibility = read only) cannot edit or delete. */
    val canManage: Boolean = false,
    val komfAvailable: Boolean = false,
)

/** Real smart list detail + hits via the kmrs private endpoints. */
@HiltViewModel
class SmartListDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val smartListRepository: SmartListRepository,
    private val sessionManager: SessionManager,
    private val contentChangeBus: ContentChangeBus,
    private val actionRepository: ActionRepository,
    private val bookBatchActions: BookBatchActions,
    private val seriesBatchActions: SeriesBatchActions,
    private val detailRepository: DetailRepository,
    private val listRepository: ListRepository,
    private val serverAdminRepository: ServerAdminRepository,
    private val serverProfileStore: ServerProfileStore,
    private val serverReachability: ServerReachability,
    private val browseOptionsStore: BrowseOptionsStore,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SmartListDetailUiState())
    val state = _state.asStateFlow()

    private val batchController = BatchOperationController()
    val batchState = batchController.state
    val offline = serverReachability.offline

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var loadedId: Int? = null
    /** Entry the current state content belongs to (content resets when the entry changes;
     *  a forced refresh of the same entry keeps it). */
    private var contentId: Int? = null
    private var currentDtoId: String? = null
    private var currentSearch: JsonObject? = null
    private var currentTarget: SmartListTarget? = null
    private val _browseOptions = MutableStateFlow(defaultBrowseOptions(BrowseContentType.Books))
    val browseOptions: StateFlow<BrowseOptions> = _browseOptions.asStateFlow()
    private var displayedOptions: BrowseOptions? = null
    /**
     * Hit feeds (a smart list is books or series, never both). Both read the current DTO and search document,
     * so a reload of the same list keeps the pages already on screen (see [PagedFeed]).
     */
    private val booksFeed = PagedFeed(
        pageSize = PAGE_SIZE,
        identity = { book: Book -> book.id },
        fetch = { page, size ->
            currentDtoId?.let { dtoId ->
                smartListRepository.smartListBooks(dtoId, _browseOptions.value, page = page, size = size)
                    .let { result ->
                        Paged(result.items.map { dto -> dto.toUiBook() }, result.hasMore, result.totalElements)
                    }
            }
        },
    )
    private val seriesFeed = PagedFeed(
        pageSize = PAGE_SIZE,
        identity = { series: Series -> series.id },
        fetch = { page, size ->
            currentDtoId?.let { dtoId ->
                smartListRepository.smartListSeries(dtoId, _browseOptions.value, page = page, size = size)
                    .let { result ->
                        Paged(result.items.map { dto -> dto.toUiSeries() }, result.hasMore, result.totalElements)
                    }
            }
        },
    )
    /** Bumped on every whole-list load: a load-more that lands on top of one must not overwrite it. */
    private var generation = 0
    private var loadJob: kotlinx.coroutines.Job? = null
    private var contentJob: kotlinx.coroutines.Job? = null
    private var listTargetsJob: kotlinx.coroutines.Job? = null

    /** [SystemClock.elapsedRealtime] of the last read, used to skip a redundant settle re-read. */
    private var lastLoadAtMs = 0L

    init {
        observeContentChanges()
        viewModelScope.launch {
            // Follow the active session: destructive writes and komf availability must not leak across servers.
            combine(
                serverAdminRepository.adminStatus,
                serverProfileStore.profile,
            ) { isAdmin, profile ->
                isAdmin to (isAdmin && profile?.features?.contains(ServerFeature.Komf) == true)
            }.collect { (isAdmin, komfAvailable) ->
                _state.update { it.copy(isAdmin = isAdmin, komfAvailable = komfAvailable) }
            }
        }
        viewModelScope.launch {
            var instanceKey = sessionManager.clients.value?.cacheNamespace
            sessionManager.clients.collect { clients ->
                val nextKey = clients?.cacheNamespace
                if (nextKey == instanceKey) return@collect
                instanceKey = nextKey
                val stableId = loadedId
                // A stable SmartList id may coincidentally exist on both servers. Never keep the old DTO rows
                // merely because the route id did not change; reload the same route against the new session.
                loadedId = null
                contentId = null
                currentDtoId = null
                currentSearch = null
                currentTarget = null
                listTargetsJob?.cancel()
                val capabilities = _state.value
                _state.value = SmartListDetailUiState(
                    hasSession = clients != null,
                    instanceKey = nextKey,
                    isAdmin = capabilities.isAdmin,
                    komfAvailable = capabilities.komfAvailable,
                )
                if (stableId != null) load(stableId)
            }
        }
        viewModelScope.launch {
            downloadRepository.downloadedIndex.collect {
                if (_browseOptions.value.downloadFilter != BrowseDownloadFilter.All) reloadDetail()
            }
        }
    }

    /**
     * Writes issued here or on another screen: read state of the hits on screen is patched in place,
     * and changes this page cannot represent (its own metadata/conditions) re-read the list.
     */
    private fun observeContentChanges() {
        contentJob = viewModelScope.launch {
            contentChangeBus.observeChanges(
                patch = { patchContentChange(it) },
                reload = { reloadDetail() },
                settle = { settlePage() },
            )
        }
    }

    /** Applies the overlay to the current hit feed without mutating the stored smart-list document. */
    fun setBrowseOptions(options: BrowseOptions) {
        if (_browseOptions.value == options) return
        _browseOptions.value = options
        reloadDetail()
    }

    private fun reloadDetail() {
        val stableId = loadedId ?: return
        loadedId = null
        load(stableId)
    }

    /**
     * A smart list is either books or series, never both. On a series list a book write leaves the series rows'
     * aggregates stale (the server computes them out of the books), so it settles; a books list has nothing above
     * the row that could go stale.
     */
    private fun patchContentChange(change: ContentChange): PatchOutcome {
        if (!patchInPlace(change)) return PatchOutcome.Declined
        val aggregatesMoved = change is ContentChange.Books &&
            (change.kind == ContentChangeKind.ReadStateChanged ||
                change.kind == ContentChangeKind.ProgressChanged)
        return if (aggregatesMoved && currentTarget == SmartListTarget.Series) {
            PatchOutcome.PendingSettle
        } else {
            PatchOutcome.Patched
        }
    }

    /**
     * Re-reads the first page of a series smart list and merges it by id. Merging keeps what a reload would drop:
     * the pages already loaded and the scroll position.
     *
     * Skipped when the page was read just now; that read already saw the post-write numbers.
     */
    private fun settlePage() {
        if (SystemClock.elapsedRealtime() - lastLoadAtMs < SETTLE_SUPPRESS_MILLIS) return
        if (currentTarget != SmartListTarget.Series) return
        val dtoId = currentDtoId ?: return
        viewModelScope.launch {
            val page = runCatching {
                smartListRepository.smartListSeries(dtoId, _browseOptions.value, page = 0, size = PAGE_SIZE)
            }.getOrNull() ?: return@launch
            val byId = page.items.mapNotNull { dto ->
                DetailIdRegistry.seriesStableId(dto.id)?.let { it to dto.toUiSeries() }
            }.toMap()
            lastLoadAtMs = SystemClock.elapsedRealtime()
            _state.update { st ->
                st.copy(series = st.series?.map { row -> byId[row.id] ?: row })
            }
        }
    }

    private fun patchInPlace(change: ContentChange): Boolean = when (change) {
        is ContentChange.Books -> {
            val ids = change.dtoIds.mapNotNull { DetailIdRegistry.bookStableId(it) }.toSet()
            when (change.kind) {
                ContentChangeKind.ReadStateChanged -> patchBooksRead(ids, change.read ?: return true)
                ContentChangeKind.ProgressChanged -> patchBooksProgress(ids, change.progress ?: return true)
                // Renamed, deleted or re-analyzed: only the server knows the new rows.
                else -> !showsAnyBook(ids)
            }
        }
        is ContentChange.Series -> {
            val ids = change.dtoIds.mapNotNull { DetailIdRegistry.seriesStableId(it) }.toSet()
            when (change.kind) {
                ContentChangeKind.ReadStateChanged -> patchSeriesRead(ids, change.read ?: return true)
                else -> !showsAnySeries(ids)
            }
        }
        is ContentChange.SmartLists -> {
            // This list's own name/conditions: re-read. Its deletion closes the page,
            // so there is nothing left to refresh.
            val dtoId = currentDtoId
            dtoId == null || dtoId !in change.dtoIds || change.kind == ContentChangeKind.Deleted
        }
        // Collections and read lists are not this page's subject.
        else -> true
    }

    private fun showsAnyBook(ids: Set<Int>): Boolean =
        ids.isNotEmpty() && _state.value.books.orEmpty().any { it.id in ids }

    private fun showsAnySeries(ids: Set<Int>): Boolean =
        ids.isNotEmpty() && _state.value.series.orEmpty().any { it.id in ids }

    private fun patchBooksRead(ids: Set<Int>, read: Boolean): Boolean {
        if (!showsAnyBook(ids)) return true
        _state.update { state ->
            state.copy(
                books = state.books.orEmpty().map { book ->
                    if (book.id in ids) book.copy(progress = if (read) 1f else null) else book
                },
            )
        }
        return true
    }

    private fun patchBooksProgress(ids: Set<Int>, progress: Float): Boolean {
        if (!showsAnyBook(ids)) return true
        _state.update { state ->
            state.copy(
                books = state.books.orEmpty().map { book ->
                    if (book.id in ids) book.copy(progress = progress) else book
                },
            )
        }
        return true
    }

    private fun patchSeriesRead(ids: Set<Int>, read: Boolean): Boolean {
        if (!showsAnySeries(ids)) return true
        _state.update { state ->
            state.copy(
                series = state.series.orEmpty().map { series ->
                    if (series.id in ids) {
                        series.copy(
                            progress = if (read) 1f else null,
                            unreadCount = if (read) 0 else series.bookCount,
                        )
                    } else {
                        series
                    }
                },
            )
        }
        return true
    }

    /** Load once per stable id; no session or unknown id keeps the demo fallback. */
    fun load(stableId: Int) {
        if (loadedId == stableId) return
        loadedId = stableId
        val gen = ++generation
        val hasSession = sessionManager.clients.value != null
        loadJob?.cancel()
        if (contentId != stableId) {
            listTargetsJob?.cancel()
            val capabilities = _state.value
            _state.value = SmartListDetailUiState(
                hasSession = hasSession,
                instanceKey = sessionManager.clients.value?.cacheNamespace,
                isAdmin = capabilities.isAdmin,
                komfAvailable = capabilities.komfAvailable,
            )
        }
        if (!hasSession) {
            _state.update { it.copy(hasSession = false, loading = false) }
            return
        }
        val dtoId = smartListRepository.smartListDtoId(stableId)
        if (dtoId == null) {
            _state.update { it.copy(hasSession = true, loading = false) }
            return
        }
        // Captured before the reset below: a reload of the same list re-reads the pages it had, while a new list
        // starts from page 0.
        val previousTarget = currentTarget
        val previousOptions = displayedOptions
        val previousPages = if (previousTarget == SmartListTarget.Series) seriesFeed.page else booksFeed.page
        val sameContent = contentId == stableId
        currentDtoId = dtoId
        currentSearch = null
        currentTarget = null
        lastLoadAtMs = SystemClock.elapsedRealtime()
        loadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    hasSession = true,
                    loading = true,
                    error = null,
                    hasRealSmartList = true,
                    // Only a different smart list drops its rows; a reload of the same one keeps them on screen.
                    books = if (sameContent) it.books else null,
                    series = if (sameContent) it.series else null,
                    hasMore = if (sameContent) it.hasMore else false,
                    search = null,
                    visibility = SmartListVisibilityPrivate,
                    sharedWithUserIds = emptyList(),
                )
            }
            try {
                val detail = smartListRepository.smartListDetail(dtoId) ?: run {
                    _state.update { it.copy(loading = false) }
                    return@launch
                }
                val target = if (detail.target == "SERIES") SmartListTarget.Series else SmartListTarget.Book
                if (previousTarget != target) {
                    // A target change switches panels; adopt that panel's remembered options instead
                    // of resetting to defaults (the screen's PersistentBrowseOptions owns the writes).
                    val scope = if (target == SmartListTarget.Series) {
                        BrowseOptionsScope.SmartListSeries
                    } else {
                        BrowseOptionsScope.SmartListBooks
                    }
                    _browseOptions.value = browseOptionsStore.options(scope).first()
                }
                currentSearch = detail.search
                currentTarget = target
                // Same smart list, target and overlay is the same query; any change starts from page 0.
                val sameQuery = sameContent && previousTarget == target && previousOptions == _browseOptions.value
                val keepPages = if (sameQuery) previousPages else 0
                val books = if (target == SmartListTarget.Book) {
                    val current = if (sameQuery) _state.value.books.orEmpty() else emptyList()
                    booksFeed.reload(current, keepPages, newQuery = !sameQuery)
                } else {
                    emptyList()
                }
                val series = if (target == SmartListTarget.Series) {
                    val current = if (sameQuery) _state.value.series.orEmpty() else emptyList()
                    seriesFeed.reload(current, keepPages, newQuery = !sameQuery)
                } else {
                    emptyList()
                }
                if (gen != generation) return@launch
                val userId = runCatching { serverAdminRepository.currentUserId() }.getOrNull()
                _state.update {
                    it.copy(
                        loading = false,
                        canManage = it.isAdmin ||
                            (userId != null && detail.ownerId.isNotBlank() && detail.ownerId == userId),
                        name = detail.name,
                        summary = detail.summary.ifBlank { null },
                        target = target,
                        modifiedLabel = detail.lastModifiedDate,
                        createdLabel = detail.createdDate,
                        books = books,
                        series = series,
                        hasMore = if (target == SmartListTarget.Book) booksFeed.hasMore else seriesFeed.hasMore,
                        total = if (target == SmartListTarget.Book) booksFeed.total else seriesFeed.total,
                        search = detail.search,
                        visibility = detail.visibility,
                        sharedWithUserIds = detail.sharedWithUserIds,
                        heroThumbnail = smartListRepository.smartListThumbnailUrl(dtoId),
                    )
                }
                displayedOptions = _browseOptions.value
                contentId = stableId
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    fun loadMore() {
        val gen = generation
        val state = _state.value
        if (currentDtoId == null) return
        val target = currentTarget ?: return
        if (state.loading || state.loadingMore || !state.hasMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                if (target == SmartListTarget.Book) {
                    val books = booksFeed.append(state.books.orEmpty())
                    if (gen != generation) { // a newer load owns the window; only clear this page's spinner
                        _state.update { it.copy(loadingMore = false) }
                        return@launch
                    }
                    _state.update { st ->
                        // A whole-list reload started meanwhile and owns the window: this page must not
                        // overwrite it (the reload's deeper page count already covers it).
                        if (st.loading) {
                            st.copy(loadingMore = false)
                        } else {
                            st.copy(loadingMore = false, books = books, hasMore = booksFeed.hasMore)
                        }
                    }
                } else {
                    val series = seriesFeed.append(state.series.orEmpty())
                    if (gen != generation) { // a newer load owns the window; only clear this page's spinner
                        _state.update { it.copy(loadingMore = false) }
                        return@launch
                    }
                    _state.update { st ->
                        // A whole-list reload started meanwhile and owns the window: this page must not
                        // overwrite it (the reload's deeper page count already covers it).
                        if (st.loading) {
                            st.copy(loadingMore = false)
                        } else {
                            st.copy(loadingMore = false, series = series, hasMore = seriesFeed.hasMore)
                        }
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(loadingMore = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    /**
     * Batch actions operate on the loaded rows supplied by the screen. The controller executes DTO ids in display
     * order, and completion retains only failed or unmapped stable ids so a retry never repeats successful writes.
     */
    fun markSelected(
        stableIds: Set<Int>,
        read: Boolean,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val target = currentTarget ?: return false
        val targets = targetsFor(target, stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(if (read) R.string.book_mark_read else R.string.book_mark_unread),
            onComplete = onComplete,
            revalidateAfter = true,
        ) {
            when (target) {
                SmartListTarget.Book -> bookBatchActions.mark(
                    targets.map { it.second }, read, batchController,
                )
                SmartListTarget.Series -> seriesBatchActions.mark(
                    targets.map { it.second }, read, batchController,
                )
            }
        }
    }

    fun deleteSelected(stableIds: Set<Int>, onComplete: (Set<Int>) -> Unit): Boolean {
        if (!_state.value.isAdmin) return false
        val target = currentTarget ?: return false
        val targets = targetsFor(target, stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.selection_delete_files),
            onComplete = onComplete,
            successMessageRes = when (target) {
                SmartListTarget.Book -> R.string.batch_books_deleted
                SmartListTarget.Series -> R.string.batch_series_deleted
            },
        ) {
            when (target) {
                SmartListTarget.Book -> bookBatchActions.deleteFiles(
                    targets.map { it.second }, batchController,
                )
                SmartListTarget.Series -> seriesBatchActions.deleteFiles(
                    targets.map { it.second }, batchController,
                )
            }
        }
    }

    fun matchSelectedWithKomf(stableIds: Set<Int>, onComplete: (Set<Int>) -> Unit): Boolean {
        if (currentTarget != SmartListTarget.Series || !_state.value.komfAvailable) return false
        val targets = targetsFor(SmartListTarget.Series, stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.komf_match),
            onComplete = onComplete,
            successMessageRes = R.string.batch_series_komf_queued,
        ) {
            seriesBatchActions.matchWithKomf(targets.map { it.second }, batchController) { _, state ->
                state.notificationMessage(context)?.let { message ->
                    viewModelScope.launch { _events.emit(message) }
                }
            }
        }
    }

    /** Real BookDto baselines: display models do not contain the locks and raw metadata needed by the editor. */
    suspend fun loadSelectedBookMetadata(stableIds: Set<Int>): BookBatchMetadataLoadResult {
        val dtoIds = selectedBookDtoIds(stableIds)
        if (sessionManager.clients.value == null || serverReachability.offline.value) {
            return BookBatchMetadataLoadResult(failedIds = dtoIds)
        }
        return detailRepository.loadBookBatchMetadata(dtoIds)
    }

    fun selectedBookDtoIds(stableIds: Set<Int>): List<String> =
        targetsFor(SmartListTarget.Book, stableIds).map { it.second }

    fun selectedSeriesDtoIds(stableIds: Set<Int>): List<String> =
        targetsFor(SmartListTarget.Series, stableIds).map { it.second }

    fun updateSelectedBookMetadata(
        stableIds: Set<Int>,
        bodies: Map<String, JsonObject>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(SmartListTarget.Book, stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.menu_edit_metadata),
            onComplete = onComplete,
            successMessageRes = R.string.batch_books_updated,
        ) {
            bookBatchActions.updateMetadata(targets.map { it.second }, bodies, batchController)
        }
    }

    fun updateSelectedSeriesMetadata(
        stableIds: Set<Int>,
        body: JsonObject,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(SmartListTarget.Series, stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.menu_edit_metadata),
            onComplete = onComplete,
            successMessageRes = R.string.batch_series_updated,
        ) {
            seriesBatchActions.updateMetadata(targets.map { it.second }, body, batchController)
        }
    }

    /** Loads picker targets independently of the smart-list query so opening selection never revalidates members. */
    fun ensureBatchListsLoaded() {
        if (sessionManager.clients.value == null || serverReachability.offline.value) return
        // Refresh on every picker opening; a prior snapshot predating a create/add can otherwise linger forever.
        listTargetsJob?.cancel()
        val clients = sessionManager.clients.value ?: return
        listTargetsJob = viewModelScope.launch {
            try {
                val (collectionDtos, readListDtos) = coroutineScope {
                    val collections = async { listRepository.collections() }
                    val readLists = async { listRepository.readLists() }
                    collections.await() to readLists.await()
                }
                // A server switch while the picker was loading must not install the previous server's targets.
                if (sessionManager.clients.value?.cacheNamespace != clients.cacheNamespace) return@launch
                val collections = collectionDtos.map { it.toListEntry() }
                val readLists = readListDtos.map { it.toListEntry() }
                val collectionMembers = collections.zip(collectionDtos).associate { (entry, dto) ->
                    entry.id to dto.seriesIds.toSet()
                }
                val readListMembers = readLists.zip(readListDtos).associate { (entry, dto) ->
                    entry.id to dto.bookIds.toSet()
                }
                _state.update {
                    it.copy(
                        collections = collections,
                        readLists = readLists,
                        collectionMembers = collectionMembers,
                        readListMembers = readListMembers,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(
                    context.getString(
                        R.string.common_action_failed_retry,
                        context.getString(R.string.lists_add_to_list_title),
                    ),
                )
            }
        }
    }

    fun listsAlreadyContaining(stableIds: Set<Int>): Set<Int> {
        val target = currentTarget ?: return emptySet()
        val targets = targetsFor(target, stableIds)
        if (targets.size != stableIds.size) return emptySet()
        val selectedDtoIds = targets.map { it.second }.toSet()
        if (selectedDtoIds.isEmpty()) return emptySet()
        val members = when (target) {
            SmartListTarget.Book -> _state.value.readListMembers
            SmartListTarget.Series -> _state.value.collectionMembers
        }
        return members.filterValues { it.containsAll(selectedDtoIds) }.keys
    }

    /** List membership is one bulk read-modify-write, not one request per selected row. */
    fun addSelectedBooksToReadList(
        entry: ListEntry,
        stableIds: Set<Int>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        if (!canWriteSelection()) return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        val targets = targetsFor(SmartListTarget.Book, stableIds)
        if (targets.isEmpty()) return false
        viewModelScope.launch {
            val outcome = batchController.run(listOf(readListDtoId)) {
                if (!actionRepository.addBooksToReadList(readListDtoId, targets.map { it.second })) {
                    throw IllegalStateException("Read list membership update failed")
                }
            }
            val ok = outcome.failed.isEmpty()
            if (!ok) {
                val action = context.getString(R.string.menu_add_to_read_list)
                _events.emit(context.getString(R.string.common_action_failed_retry, action))
            }
            onComplete(if (ok) stableIds - targets.map { it.first }.toSet() else stableIds)
        }
        return true
    }

    /** List membership is one bulk read-modify-write, not one request per selected row. */
    fun addSelectedSeriesToCollection(
        entry: ListEntry,
        stableIds: Set<Int>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        if (!canWriteSelection()) return false
        val collectionDtoId = detailRepository.collectionDtoId(entry.id) ?: return false
        val targets = targetsFor(SmartListTarget.Series, stableIds)
        if (targets.isEmpty()) return false
        viewModelScope.launch {
            val outcome = batchController.run(listOf(collectionDtoId)) {
                if (!actionRepository.addSeriesToCollection(collectionDtoId, targets.map { it.second })) {
                    throw IllegalStateException("Collection membership update failed")
                }
            }
            val ok = outcome.failed.isEmpty()
            if (!ok) {
                val action = context.getString(R.string.menu_add_to_collection)
                _events.emit(context.getString(R.string.common_action_failed_retry, action))
            }
            onComplete(if (ok) stableIds - targets.map { it.first }.toSet() else stableIds)
        }
        return true
    }

    /** Create a collection already holding the selected series, as the shared picker expects. */
    fun createCollectionEntry(
        name: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) {
        if (!canWriteSelection()) {
            onDone(null)
            return
        }
        viewModelScope.launch {
            onDone(newCollectionEntry(listRepository, detailRepository, name, ordered, selection.seriesIds))
        }
    }

    /** Create a read list already holding the selected books, as the shared picker expects. */
    fun createReadListEntry(
        name: String,
        summary: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) {
        if (!canWriteSelection()) {
            onDone(null)
            return
        }
        viewModelScope.launch {
            onDone(newReadListEntry(listRepository, detailRepository, name, summary, ordered, selection))
        }
    }

    private fun targetsFor(target: SmartListTarget, stableIds: Set<Int>): List<Pair<Int, String>> =
        when (target) {
            SmartListTarget.Book -> _state.value.books.orEmpty()
                .filter { it.id in stableIds }
                .mapNotNull { book -> detailRepository.bookDtoId(book.id)?.let { book.id to it } }
            SmartListTarget.Series -> _state.value.series.orEmpty()
                .filter { it.id in stableIds }
                .mapNotNull { series -> detailRepository.seriesDtoId(series.id)?.let { series.id to it } }
        }

    private fun canWriteSelection(): Boolean = _state.value.isAdmin &&
        sessionManager.clients.value != null &&
        _state.value.instanceKey == sessionManager.clients.value?.cacheNamespace &&
        !serverReachability.offline.value &&
        _state.value.hasRealSmartList

    private fun startBatch(
        selectedIds: Set<Int>,
        targets: List<Pair<Int, String>>,
        actionLabel: String,
        onComplete: (Set<Int>) -> Unit,
        revalidateAfter: Boolean = false,
        successMessageRes: Int? = null,
        operation: suspend () -> BatchOperationOutcome,
    ): Boolean {
        if (targets.isEmpty() || !canWriteSelection()) return false
        val batchListDtoId = currentDtoId
        viewModelScope.launch {
            val outcome = operation()
            if (batchListDtoId != currentDtoId) {
                onComplete(emptySet())
                return@launch
            }
            val message = successMessageRes?.let { outcome.completionMessage(context, it) }
                ?: outcome.failureMessage(context)
            message?.let { _events.emit("$actionLabel\n$it") }
            val visibleIds = buildSet {
                addAll(_state.value.books.orEmpty().map { it.id })
                addAll(_state.value.series.orEmpty().map { it.id })
            }
            val retryInput = selectedIds.filter { it in visibleIds }.toSet()
            val mappedIds = targets.map { it.first }.toSet()
            val failedDtoIds = outcome.failed.toSet()
            val failedStableIds = targets.filter { it.second in failedDtoIds && it.first in visibleIds }.map { it.first }
            // Unmapped visible rows stay; rows removed by revalidation are not reintroduced.
            onComplete((retryInput - mappedIds) + failedStableIds)
            if (revalidateAfter && !serverReachability.offline.value) {
                // Stored smart-list predicates may be read-status based even when the visible overlay is not.
                // Revalidate the server query so departed rows disappear and newly matching rows can arrive.
                reloadDetail()
            }
        }
        return true
    }

    /** Update name/summary/conditions; the write signal re-reads the detail and hits. */
    fun save(
        name: String,
        summary: String,
        search: kotlinx.serialization.json.JsonObject?,
        visibility: String?,
        sharedWithUserIds: List<String>?,
        onDone: (Boolean) -> Unit,
    ) {
        val stableId = loadedId ?: return onDone(false)
        val dtoId = smartListRepository.smartListDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch {
            onDone(
                smartListRepository.updateSmartList(
                    dtoId = dtoId,
                    name = name,
                    summary = summary,
                    search = search,
                    visibility = visibility,
                    sharedWithUserIds = sharedWithUserIds,
                ),
            )
        }
    }

    // Single-row variants for the shared card menus. The batch operations take one-element id sets;
    // analysis/refresh/share have no batch equivalent and go straight through the repositories.
    fun analyzeBook(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.analyzeBook(dtoId)) }
    }

    fun refreshBookMetadata(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.refreshBookMetadata(dtoId)) }
    }

    fun analyzeSeries(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.seriesDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.analyzeSeries(dtoId)) }
    }

    fun refreshSeriesMetadata(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.seriesDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.refreshSeriesMetadata(dtoId)) }
    }

    fun bookWebUrl(stableId: Int): String? {
        val clients = sessionManager.clients.value ?: return null
        val dtoId = detailRepository.bookDtoId(stableId) ?: return null
        return "${clients.baseUrl}/book/$dtoId"
    }

    fun seriesWebUrl(stableId: Int): String? {
        val clients = sessionManager.clients.value ?: return null
        val dtoId = detailRepository.seriesDtoId(stableId) ?: return null
        return "${clients.baseUrl}/series/$dtoId"
    }

    /** Delete the current smart list; on success the UI navigates back. */
    fun delete(onDeleted: () -> Unit) {
        val dtoId = loadedId?.let { smartListRepository.smartListDtoId(it) } ?: return
        viewModelScope.launch {
            if (smartListRepository.deleteSmartList(dtoId)) onDeleted()
        }
    }

    private companion object {
        const val PAGE_SIZE = 50

        /**
         * A settle re-read within this window of the last read is redundant: that read already saw the state the
         * settle was waiting for.
         */
        const val SETTLE_SUPPRESS_MILLIS = 3_000L
    }
}
