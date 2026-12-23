package com.kmworks.kmreader.ui.lists

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.kmworks.kmreader.data.listOrderTokenFor
import com.kmworks.kmreader.data.listOptionsAfterOrderedChange
import com.kmworks.kmreader.data.listOptionsFor
import com.kmworks.kmreader.data.defaultListOrderOptions
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.BatchOperationController
import com.kmworks.kmreader.core.data.BatchOperationOutcome
import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentRowRefresher
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ListRepository
import com.kmworks.kmreader.core.data.PagedFeed
import com.kmworks.kmreader.core.data.PatchOutcome
import com.kmworks.kmreader.core.data.SearchRepository
import com.kmworks.kmreader.core.data.SeriesBatchActions
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.canRemoveSelectedMembers
import com.kmworks.kmreader.core.data.leafCondition
import com.kmworks.kmreader.core.data.observeChanges
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.download.DownloadMark
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.download.firstUnreadBookToDownload
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.server.ServerAdminRepository
import com.kmworks.kmreader.core.server.ServerFeature
import com.kmworks.kmreader.core.server.ServerProfileStore
import com.kmworks.kmreader.data.SampleData.ListEntry
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.completionMessage
import com.kmworks.kmreader.ui.components.failureMessage
import com.kmworks.kmreader.ui.components.notificationMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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

/** Collection detail state; the UI falls back to sample data while series is null. */
data class CollectionDetailUiState(
    val hasSession: Boolean = false,
    /** On My Device: shared card menus must not offer server-only actions. */
    val isLocal: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val name: String? = null,
    val ordered: Boolean? = null,
    val series: List<Series>? = null,
    /** Full ordered collection membership, independent of loaded/filtered grid rows. */
    val seriesDtoIds: List<String> = emptyList(),
    /** Picker target stable id to its complete series membership; partial batches are not disabled. */
    val collectionMembers: Map<Int, Set<String>> = emptyMap(),
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    /** Collection cover (server thumbnail endpoint). */
    val heroThumbnail: String? = null,
    val createdDate: String? = null,
    val lastModifiedDate: String? = null,
    val isAdmin: Boolean = false,
    /**
     * May rename, delete and remove members. A server gates that on the admin role; On My Device has
     * no roles and the catalog is the user's own, so it always can.
     */
    val canManageMembers: Boolean = false,
    /** komf is an admin-only server capability; no Match action is rendered without it. */
    val komfAvailable: Boolean = false,
    val memberRemovalRunning: Boolean = false,
)

/** Collection detail data: resolves the collection DTO, members fetched via GET api/v1/collections/{id}/series. */
@HiltViewModel
class CollectionDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionManager: SessionManager,
    private val detailRepository: DetailRepository,
    private val searchRepository: SearchRepository,
    private val actionRepository: ActionRepository,
    private val seriesBatchActions: SeriesBatchActions,
    private val listRepository: ListRepository,
    private val downloadRepository: DownloadRepository,
    private val contentChangeBus: ContentChangeBus,
    private val contentRowRefresher: ContentRowRefresher,
    private val serverAdminRepository: ServerAdminRepository,
    private val serverProfileStore: ServerProfileStore,
    private val serverReachability: ServerReachability,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CollectionDetailUiState())
    val uiState: StateFlow<CollectionDetailUiState> = _uiState.asStateFlow()

    private val batchController = BatchOperationController()
    val batchState = batchController.state
    val offline = serverReachability.offline

    private val _downloadUnreadRunning = MutableStateFlow(false)
    val downloadUnreadRunning: StateFlow<Boolean> = _downloadUnreadRunning.asStateFlow()
    private var downloadUnreadJob: kotlinx.coroutines.Job? = null

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private fun isLocalSession() = sessionManager.activeSession.value is ActiveSession.Local

    /** Whether the member list currently shows the collection's own sequence, ascending. */
    private fun showingListOrder(): Boolean {
        val options = _options.value
        return options.sortField == listOrderTokenFor(BrowseContentType.Series) && options.sortAscending
    }

    private val _collections = MutableStateFlow<List<ListEntry>?>(null)
    val collections: StateFlow<List<ListEntry>?> = _collections.asStateFlow()

    private var loadedId: Int? = null
    /** Entry the current state content belongs to (content resets when the entry changes;
     *  a forced refresh of the same entry keeps it). */
    private var contentId: Int? = null
    private var currentDtoId: String? = null
    // Persisted by BrowseOptionsScope.CollectionDetail in the screen; the initial value is that
    // scope's default (list order), so a restore never has to fight a load-time reset.
    private val _options = MutableStateFlow(defaultListOrderOptions(BrowseContentType.Series))
    val options: StateFlow<BrowseOptions> = _options.asStateFlow()
    private var displayedOptions: BrowseOptions? = null
    /**
     * Member feed. The DTO is resolved on every call, so the fetch reads [currentDtoId] instead of capturing it:
     * a reload of the same collection then keeps the pages already on screen (see [PagedFeed]).
     */
    private val seriesFeed = PagedFeed(
        pageSize = PAGE_SIZE,
        identity = { series: Series -> series.id },
        fetch = { page, size ->
            currentDtoId?.let { dtoId ->
                searchRepository.browseSeriesPage(
                    libraryIds = null,
                    options = _options.value,
                    page = page,
                    size = size,
                    extraConditions = listOf(leafCondition("collectionId", "is", dtoId)),
                    sortOverride = null,
                )
            }
        },
    )
    /** Bumped on every whole-list load: a load-more that lands on top of one must not overwrite it. */
    private var generation = 0
    private var loadJob: kotlinx.coroutines.Job? = null
    private var contentJob: kotlinx.coroutines.Job? = null
    private var listTargetsJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            combine(
                serverAdminRepository.adminStatus,
                serverProfileStore.profile,
            ) { isAdmin, profile ->
                isAdmin to (isAdmin && profile?.features?.contains(ServerFeature.Komf) == true)
            }.collect { (isAdmin, komfAvailable) ->
                // The saved server's role is not this device's: a local collection is managed by
                // whoever holds the device, and nothing on it may require a server capability.
                val local = isLocalSession()
                val admin = isAdmin && !local
                _uiState.update {
                    it.copy(
                        isAdmin = admin,
                        isLocal = local,
                        canManageMembers = admin || local,
                        komfAvailable = admin && komfAvailable,
                    )
                }
            }
        }
        viewModelScope.launch {
            downloadRepository.downloadedIndex.collect {
                if (_options.value.downloadFilter != BrowseDownloadFilter.All) reloadDetail()
            }
        }
        observeContentChanges()
    }

    /**
     * Writes issued here or on another screen, plus server-side changes forwarded from SSE. Member read state is
     * patched into the rows on screen; a server-side change to a shown member re-reads just that row (the payload
     * carries ids only); everything else re-reads the collection.
     */
    private fun observeContentChanges() {
        contentJob = viewModelScope.launch {
            contentChangeBus.observeChanges(
                patch = { patchContentChange(it) },
                reload = { change ->
                    if (change.kind == ContentChangeKind.Touched && change is ContentChange.Series) {
                        applyTouchedSeries(change)
                    } else {
                        reloadDetail()
                    }
                },
            )
        }
    }

    /** Fetch the touched member rows on screen and swap them in; ids not shown cost nothing. */
    private suspend fun applyTouchedSeries(change: ContentChange) {
        val ids = detailRepository.stableIdsOf(change)
        if (!showsAny(ids)) return
        val rows = contentRowRefresher.series(change.dtoIds)
        if (rows.isEmpty()) return
        _uiState.update { state ->
            state.copy(series = state.series.orEmpty().map { row -> rows[row.id] ?: row })
        }
    }

    /** Rebuilds the member query with collectionId still ANDed ahead of every user condition. */
    fun setOptions(options: BrowseOptions) {
        if (_options.value == options) return
        _options.value = options
        reloadDetail()
    }

    private fun reloadDetail() {
        val stableId = loadedId ?: return
        loadedId = null
        load(stableId)
    }

    private fun patchContentChange(change: ContentChange): PatchOutcome {
        // Ids without values: a shown member costs one row fetch, this collection's own change a reload,
        // anything else is not this page's business.
        if (change.kind == ContentChangeKind.Touched) {
            return when {
                change is ContentChange.Series ->
                    if (showsAny(detailRepository.stableIdsOf(change))) {
                        PatchOutcome.Declined
                    } else {
                        PatchOutcome.Patched
                    }

                change is ContentChange.Collections -> PatchOutcome.Declined
                else -> PatchOutcome.Patched
            }
        }
        return if (patchInPlace(change)) PatchOutcome.Patched else PatchOutcome.Declined
    }

    private fun patchInPlace(change: ContentChange): Boolean = when (change) {
        is ContentChange.Series -> {
            val ids = detailRepository.stableIdsOf(change)
            when (change.kind) {
                ContentChangeKind.ReadStateChanged -> patchSeriesRead(ids, change.read ?: return true)
                // A member was renamed or its files were deleted: only the server knows the new rows.
                else -> !showsAny(ids)
            }
        }
        is ContentChange.Collections -> {
            val dtoId = currentDtoId
            when {
                // Some other collection changed: not this page's business.
                dtoId == null || dtoId !in change.dtoIds -> true
                // The page renders only the name/ordered pair, and [save] has already put the
                // written values in the state: re-reading would blank the grid for nothing.
                change.kind == ContentChangeKind.MetadataChanged -> true
                // Membership, or this collection's deletion (which closes the page): the server
                // owns the new rows.
                else -> false
            }
        }
        // Books and read lists are not this page's subject.
        else -> true
    }

    private fun showsAny(ids: Set<Int>): Boolean =
        ids.isNotEmpty() && _uiState.value.series.orEmpty().any { it.id in ids }

    private fun patchSeriesRead(ids: Set<Int>, read: Boolean): Boolean {
        if (!showsAny(ids)) return true
        _uiState.update { state ->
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

    fun load(stableId: Int) {
        if (loadedId == stableId) return
        loadedId = stableId
        val gen = ++generation
        val clients = sessionManager.clients.value
        val hasSession = clients != null || isLocalSession()
        val dtoId = detailRepository.collectionDtoId(stableId)
        loadJob?.cancel()
        if (contentId != stableId) {
            val capabilities = _uiState.value.let { it.isAdmin to it.komfAvailable }
            displayedOptions = null
            _uiState.value = CollectionDetailUiState(
                hasSession = hasSession,
                isAdmin = capabilities.first && !isLocalSession(),
                isLocal = isLocalSession(),
                canManageMembers = capabilities.first || isLocalSession(),
                komfAvailable = capabilities.second,
            )
            _collections.value = null
        }
        currentDtoId = dtoId
        if (!hasSession || dtoId == null) {
            _uiState.update { it.copy(hasSession = hasSession, loading = false) }
            return
        }
        // A reload of the same collection keeps the rows and the pages it already loaded; the loading flag alone
        // must not blank the grid (that flashed the whole list on every server-side change).
        val sameContent = contentId == stableId && displayedOptions == _options.value
        val keepPages = if (sameContent) seriesFeed.page else 0
        val current = if (sameContent) _uiState.value.series.orEmpty() else emptyList()
        _uiState.update { it.copy(hasSession = true, loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                val collection = detailRepository.collectionDetail(dtoId)
                if (collection == null) {
                    _uiState.update { it.copy(loading = false) }
                    return@launch
                }
                // An unordered collection has no sequence to show: its members sort by title, so the
                // list-order choice this page defaults to (or an older build stored) must not reach the
                // query. Narrowed here, before the feed runs, so the first page is already the right one
                // and the panel's vocabulary matches what the page can offer.
                val chosen = _options.value
                val narrowed = listOptionsFor(BrowseContentType.Series, chosen, ordered = collection.ordered)
                val narrowedChanged = narrowed != chosen
                if (narrowedChanged) _options.value = narrowed
                // A narrowed sort is a different query over a different order: `newQuery` resets the feed,
                // so the pages loaded for the old order are dropped instead of being kept under it.
                val series = seriesFeed.reload(current, keepPages, newQuery = !sameContent || narrowedChanged)
                if (gen != generation) return@launch
                // Selection belongs to the DTO's complete ordered membership, not this paging window.
                val memberIds = if (collection.seriesIds.isEmpty() && series.isNotEmpty()) {
                    detailRepository.collectionSeries(dtoId, unpaged = true).items.map { it.id }
                } else {
                    collection.seriesIds
                }
                registerMembers(memberIds)
                _uiState.update {
                    it.copy(
                        loading = false,
                        name = collection.name,
                        ordered = collection.ordered,
                        series = series,
                        seriesDtoIds = memberIds,
                        hasMore = seriesFeed.hasMore,
                        heroThumbnail = detailRepository.collectionThumbnailUrl(dtoId),
                        createdDate = collection.createdDate,
                        lastModifiedDate = collection.lastModifiedDate,
                    )
                }
                displayedOptions = _options.value
                contentId = stableId
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(loading = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    fun loadMore() {
        val gen = generation
        val state = _uiState.value
        if (currentDtoId == null) return
        if (state.loading || state.loadingMore || !state.hasMore) return
        _uiState.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val series = seriesFeed.append(state.series.orEmpty())
                if (gen != generation) { // a newer load owns the window; only clear this page's spinner
                    _uiState.update { it.copy(loadingMore = false) }
                    return@launch
                }
                _uiState.update { st ->
                    // A whole-list reload started meanwhile and owns the window: this page must not overwrite it
                    // (the reload's deeper page count already covers it), so only the spinner is cleared.
                    if (st.loading) {
                        st.copy(loadingMore = false)
                    } else {
                        st.copy(loadingMore = false, series = series, hasMore = seriesFeed.hasMore)
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(loadingMore = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    /** Sequential full-membership read/unread batch with failed-only selection retention. */
    fun markSelectedSeries(
        stableIds: Set<Int>,
        read: Boolean,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(if (read) R.string.book_mark_read else R.string.book_mark_unread),
            onComplete = onComplete,
            after = { outcome ->
                val succeeded = outcome.succeeded.toSet()
                val succeededStableIds = targets.filter { it.second in succeeded }.map { it.first }.toSet()
                patchSeriesRead(succeededStableIds, read)
            },
        ) {
            seriesBatchActions.mark(targets.map { it.second }, read, batchController)
        }
    }

    /** Download full selections, resolving books directly from each selected series DTO id. */
    fun downloadSelectedSeries(
        stableIds: Set<Int>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.lists_add_to_download_queue),
            onComplete = onComplete,
        ) {
            batchController.run(targets.map { it.second }) { seriesDtoId ->
                val books = detailRepository.seriesBooks(seriesDtoId)
                if (books.isEmpty()) throw IllegalStateException("Series $seriesDtoId has no downloadable books")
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
            }
        }
    }

    /** Download the first unread volume of every series in the full collection (iOS Download Unread). */
    fun downloadUnread() {
        if (_downloadUnreadRunning.value) return
        val dtoId = currentDtoId ?: return
        _downloadUnreadRunning.value = true
        downloadUnreadJob = viewModelScope.launch {
            var queued = 0
            try {
                // Refresh membership so a series added after the page snapshot is not skipped.
                val memberIds = detailRepository.collectionDetail(dtoId)?.seriesIds?.takeIf { it.isNotEmpty() }
                    ?: _uiState.value.seriesDtoIds
                memberIds.forEach { seriesDtoId ->
                    val books = detailRepository.seriesBooks(seriesDtoId)
                    val book = firstUnreadBookToDownload(books) { bookDtoId ->
                        when (downloadRepository.downloadedIndex.value.bookMark(StableIds.book(bookDtoId))) {
                            DownloadMark.Full, DownloadMark.Queued,
                            DownloadMark.Downloading, DownloadMark.Paused,
                            -> true
                            else -> false
                        }
                    } ?: return@forEach
                    downloadRepository.enqueueBook(
                        bookDtoId = book.id,
                        title = book.metadata.title.ifBlank { book.name },
                        pageCount = book.media.pagesCount,
                        mediaType = book.media.mediaType,
                        epubDivinaCompatible = book.media.epubDivinaCompatible,
                        seriesDtoId = seriesDtoId,
                        seriesBookCount = books.size,
                    )
                    queued++
                }
                _events.emit(
                    if (queued == 0) {
                        context.getString(R.string.download_no_new_books)
                    } else {
                        context.getString(R.string.download_queued_count, queued)
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(context.getString(R.string.common_action_failed_retry, context.getString(R.string.download_unread)))
            } finally {
                _downloadUnreadRunning.value = false
            }
        }
    }

    /**
     * Refresh collection targets on every picker opening, including their full series membership.
     * A snapshot from before a create/add must not decide whether the next batch can use that target.
     */
    fun ensureCollectionsLoaded() {
        val clients = sessionManager.clients.value
        // On My Device has no client at all; its catalog is read from disk, not from a server.
        if (clients == null && !isLocalSession()) return
        if (serverReachability.offline.value) return
        listTargetsJob?.cancel()
        listTargetsJob = viewModelScope.launch {
            try {
                val dtos = listRepository.collections()
                if (sessionManager.clients.value?.cacheNamespace != clients?.cacheNamespace) return@launch
                val entries = dtos.map { it.toListEntry() }
                val members = entries.zip(dtos).associate { (entry, dto) ->
                    entry.id to dto.seriesIds.toSet()
                }
                _uiState.update { it.copy(collectionMembers = members) }
                _collections.value = entries
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the last usable snapshot; opening the picker again always attempts a refresh.
            }
        }
    }

    /** A target is disabled only when every selected series is already in that collection. */
    fun listsAlreadyContaining(stableIds: Set<Int>): Set<Int> {
        val targets = targetsFor(stableIds)
        if (targets.size != stableIds.size) return emptySet()
        val selectedDtoIds = targets.map { it.second }.toSet()
        if (selectedDtoIds.isEmpty()) return emptySet()
        return _uiState.value.collectionMembers.filterValues { it.containsAll(selectedDtoIds) }.keys
    }

    /** Add selected DTO ids in collection/display order; no loaded Series row is required. */
    fun addSelectedSeriesToCollection(
        entry: ListEntry,
        stableIds: Set<Int>,
        onComplete: (Boolean) -> Unit,
    ): Boolean {
        val local = isLocalSession()
        if (!_uiState.value.canManageMembers || serverReachability.offline.value) return false
        if (sessionManager.clients.value == null && !local) return false
        val collectionDtoId = detailRepository.collectionDtoId(entry.id) ?: return false
        val targets = targetsFor(stableIds)
        if (targets.isEmpty() || targets.size != stableIds.size) return false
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
            onComplete(ok)
        }
        return true
    }

    fun selectedSeriesDtoIds(stableIds: Set<Int>): List<String> = targetsFor(stableIds).map { it.second }

    /** Stable ids in member order for a new collection seeded by the picker. */
    fun selectedSeriesInCollectionOrder(stableIds: Set<Int>): List<Int> = targetsFor(stableIds).map { it.first }

    fun updateSelectedSeriesMetadata(
        stableIds: Set<Int>,
        body: JsonObject,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(stableIds)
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

    fun matchSelectedWithKomf(stableIds: Set<Int>, onComplete: (Set<Int>) -> Unit): Boolean {
        if (!_uiState.value.komfAvailable) return false
        val targets = targetsFor(stableIds)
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

    /** Delete Files belongs only to full batch mode, never to member management. */
    fun deleteSelectedSeries(stableIds: Set<Int>, onComplete: (Set<Int>) -> Unit): Boolean {
        if (!_uiState.value.isAdmin) return false
        val targets = targetsFor(stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.selection_delete_files),
            onComplete = onComplete,
            successMessageRes = R.string.batch_series_deleted,
            after = { outcome ->
                val succeeded = outcome.succeeded.toSet()
                val removedStableIds = targets.filter { it.second in succeeded }.map { it.first }.toSet()
                if (removedStableIds.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            series = it.series?.filterNot { series -> series.id in removedStableIds },
                            seriesDtoIds = it.seriesDtoIds.filterNot { dtoId ->
                                StableIds.series(dtoId) in removedStableIds
                            },
                        )
                    }
                }
            },
        ) {
            seriesBatchActions.deleteFiles(targets.map { it.second }, batchController)
        }
    }

    /**
     * ADMIN membership removal. Fresh full membership is guarded in the ViewModel as well as the
     * toolbar; failed requests leave every row visible and selected for retry.
     */
    fun removeSelectedSeries(stableIds: Set<Int>, onComplete: (Boolean) -> Unit): Boolean {
        val collectionDtoId = currentDtoId ?: return false
        val state = _uiState.value
        if (!state.isAdmin || state.memberRemovalRunning || stableIds.isEmpty()) return false
        _uiState.update { it.copy(memberRemovalRunning = true) }
        viewModelScope.launch {
            val ok = try {
                val detail = detailRepository.collectionDetail(collectionDtoId)
                if (detail == null) {
                    false
                } else {
                    val fullMemberIds = detail.seriesIds
                    registerMembers(fullMemberIds)
                    if (currentDtoId == collectionDtoId) {
                        _uiState.update { it.copy(seriesDtoIds = fullMemberIds) }
                    }
                    val targets = targetsFor(stableIds)
                    val selectedDtoIds = targets.map { it.second }
                    if (targets.size != stableIds.size ||
                        !canRemoveSelectedMembers(fullMemberIds, selectedDtoIds)
                    ) {
                        false
                    } else {
                        actionRepository.removeSeriesFromCollection(collectionDtoId, selectedDtoIds)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (ok && currentDtoId == collectionDtoId) {
                _uiState.update {
                    it.copy(
                        series = it.series?.filterNot { series -> series.id in stableIds },
                        seriesDtoIds = it.seriesDtoIds.filterNot { dtoId ->
                            StableIds.series(dtoId) in stableIds
                        },
                    )
                }
            }
            if (currentDtoId == collectionDtoId) {
                _uiState.update { it.copy(memberRemovalRunning = false) }
            }
            if (!ok) {
                _events.emit(
                    context.getString(
                        R.string.common_action_failed_retry,
                        context.getString(R.string.list_batch_remove_from_collection),
                    ),
                )
            }
            onComplete(ok)
        }
        return true
    }

    private fun registerMembers(memberIds: List<String>) {
        memberIds.forEach { dtoId ->
            DetailIdRegistry.registerSeries(StableIds.series(dtoId), dtoId)
        }
    }

    /**
     * Full membership plus loaded rows covers a member added after the detail snapshot. Never
     * registry-resolve an id that is neither current nor loaded for a stale destructive action.
     */
    private fun targetsFor(stableIds: Set<Int>): List<Pair<Int, String>> = buildList {
        val loadedDtoIds = _uiState.value.series.orEmpty().mapNotNull { DetailIdRegistry.seriesDtoId(it.id) }
        (_uiState.value.seriesDtoIds + loadedDtoIds).distinct().forEach { dtoId ->
            val stableId = StableIds.series(dtoId)
            if (stableId in stableIds) add(stableId to dtoId)
        }
    }

    private fun startBatch(
        selectedIds: Set<Int>,
        targets: List<Pair<Int, String>>,
        actionLabel: String,
        onComplete: (Set<Int>) -> Unit,
        @StringRes successMessageRes: Int? = null,
        after: (BatchOperationOutcome) -> Unit = {},
        operation: suspend () -> BatchOperationOutcome,
    ): Boolean {
        if (!_uiState.value.isAdmin || selectedIds.isEmpty() || targets.isEmpty() || sessionManager.clients.value == null ||
            serverReachability.offline.value
        ) {
            return false
        }
        viewModelScope.launch {
            val outcome = operation()
            after(outcome)
            val currentMembers = _uiState.value.seriesDtoIds.map(StableIds::series).toSet()
            val retryInput = selectedIds.filter { it in currentMembers }.toSet()
            val mappedIds = targets.map { it.first }.toSet()
            val failedDtoIds = outcome.failed.toSet()
            val failedStableIds = targets.filter { it.second in failedDtoIds && it.first in currentMembers }
                .map { it.first }
            val retained = (retryInput - mappedIds) + failedStableIds
            if (successMessageRes != null) {
                // Full success reports its count; partial failure reports only the detailed failure.
                outcome.completionMessage(context, successMessageRes)?.let { _events.emit(it) }
            } else {
                outcome.failureMessage(context)?.let { message ->
                    _events.emit("$actionLabel\n$message")
                }
            }
            onComplete(retained)
        }
        return true
    }

    /**
     * Commit the member order a drag produced, in stable ids of the visible window. Only those slots
     * move within the full membership, so a paged collection keeps the series it never loaded.
     *
     * Like the kmrs webui's `EditCollectionMembers`, the write carries the *whole* ordered
     * `seriesIds` array: kmrs numbers members by their index in that array. An unchanged membership
     * set is not a no-op — only an unchanged sequence is (the webui's `dirty` check compares
     * `saved[i] !== id`). See [ActionRepository.reorderCollectionSeries] for the write.
     */
    fun reorderSeries(orderedStableIds: List<Int>, originalStableIds: List<Int> = orderedStableIds) {
        val dtoId = currentDtoId ?: return
        if (!_uiState.value.canManageMembers) {
            com.kmworks.kmreader.core.logging.AppLog.w("Lists", "reorder aborted: cannot manage members")
            return
        }
        // The gesture's slots describe the membership only while the page shows the membership: a field
        // sort or a reversed view would commit an order nobody arranged. The toolbar hides the handles in
        // that case; this is the same rule where the write happens.
        if (!showingListOrder()) {
            com.kmworks.kmreader.core.logging.AppLog.w("Lists", "reorder aborted: page is not showing list order")
            return
        }
        val full = _uiState.value.seriesDtoIds
        // Resolve slots against the untouched membership; see [projectMemberOrder] for why the
        // lookup must not run on the mutable result.
        val reordered = projectMemberOrder(
            full = full,
            orderedStableIds = orderedStableIds,
            originalStableIds = originalStableIds,
            stableOf = StableIds::series,
        )
        if (reordered == null) {
            // A silent no-op here is exactly "release snaps back with no explanation": say why.
            com.kmworks.kmreader.core.logging.AppLog.w(
                "Lists", "reorder aborted: drag window does not match the DTO membership",
            )
            return
        }
        if (reordered == full) {
            com.kmworks.kmreader.core.logging.AppLog.w("Lists", "reorder aborted: order unchanged")
            return
        }
        // Optimistic, like the read list: no snap-back on release, and a failed write restores the
        // real order through a reload instead of leaving the dragged sequence on screen.
        val rows = _uiState.value.series.orEmpty().associateBy { it.id }
        _uiState.update {
            it.copy(
                seriesDtoIds = reordered,
                series = orderedStableIds.mapNotNull { stableId -> rows[stableId] },
            )
        }
        // Diagnostic for "release snaps back": the order we commit, then whether the server took it.
        com.kmworks.kmreader.core.logging.AppLog.i(
            "Lists",
            "reorder " + dtoId + " first=" + reordered.take(3) + " count=" + reordered.size,
        )
        viewModelScope.launch {
            val ok = actionRepository.reorderCollectionSeries(dtoId, reordered)
            com.kmworks.kmreader.core.logging.AppLog.i("Lists", "reorder write ok=$ok count=${reordered.size}")
            if (!ok) {
                _events.emit(
                    context.getString(
                        R.string.common_action_failed_retry,
                        context.getString(R.string.lists_reorder_action),
                    ),
                )
                reloadDetail()
            }
        }
    }

    /**
     * Rename/reorder the collection (PATCH api/v1/collections/{id}). The new values are applied to
     * the state here so the content-change broadcast can be patched instead of forcing a reload.
     */
    fun save(name: String, ordered: Boolean, onDone: (Boolean) -> Unit) {
        val dtoId = currentDtoId ?: return onDone(false)
        viewModelScope.launch {
            val wasOrdered = _uiState.value.ordered
            val ok = listRepository.updateCollection(dtoId, name, ordered)
            if (ok) {
                _uiState.update { it.copy(name = name, ordered = ordered) }
                // `ordered` decides both the sort the page can offer and the order it shows, so a flip
                // re-reads the members from the first page instead of keeping rows sorted by an order
                // the page no longer has (the iOS app reloads on the same toggle).
                if (wasOrdered != ordered) {
                    _options.value = listOptionsAfterOrderedChange(
                        BrowseContentType.Series,
                        _options.value,
                        ordered,
                    )
                    reloadDetail()
                }
            }
            onDone(ok)
        }
    }

    /** Single-row variants for the shared card menu; the batch actions take one-element sets. */
    fun analyzeSeries(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.seriesDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.analyzeSeries(dtoId)) }
    }

    fun refreshSeriesMetadata(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.seriesDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.refreshSeriesMetadata(dtoId)) }
    }

    fun seriesWebUrl(stableId: Int): String? {
        val clients = sessionManager.clients.value ?: return null
        val dtoId = detailRepository.seriesDtoId(stableId) ?: return null
        return "${clients.baseUrl}/series/$dtoId"
    }

    /** Delete the collection; the caller closes the page when the write succeeds. */
    fun delete(onDone: (Boolean) -> Unit) {
        val dtoId = currentDtoId ?: return onDone(false)
        viewModelScope.launch { onDone(listRepository.deleteCollection(dtoId)) }
    }

    /**
     * Create a collection already seeded with the selected series. AddToListSheet subsequently selects
     * the new entry; ActionRepository's idempotent append makes that follow-up a no-op, not a duplicate.
     */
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

    private companion object {
        const val PAGE_SIZE = 50
    }
}
