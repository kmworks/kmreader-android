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
import com.kmworks.kmreader.core.data.BookBatchActions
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
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.canRemoveSelectedMembers
import com.kmworks.kmreader.core.data.leafCondition
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.data.observeChanges
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.server.ServerAdminRepository
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BookDetailMeta
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.SampleData.ListEntry
import com.kmworks.kmreader.ui.components.completionMessage
import com.kmworks.kmreader.ui.components.failureMessage
import com.kmworks.kmreader.ui.detail.BookBatchMetadataLoadResult
import com.kmworks.kmreader.ui.detail.BookMetadataDraft
import com.kmworks.kmreader.ui.detail.loadBookBatchMetadata
import com.kmworks.kmreader.ui.detail.toBookDetailMeta
import com.kmworks.kmreader.ui.detail.toUpdateDto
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Read list detail state; the UI falls back to sample data while books is null. */
data class ReadListDetailUiState(
    val hasSession: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val name: String? = null,
    val summary: String? = null,
    val ordered: Boolean? = null,
    val createdDate: String? = null,
    val lastModifiedDate: String? = null,
    val books: List<Book>? = null,
    /** Full server membership in read-list order, including books outside the loaded paging window. */
    val bookDtoIds: List<String> = emptyList(),
    /** Picker target stable id to its complete book membership; partial batches are not disabled. */
    val readListMembers: Map<Int, Set<String>> = emptyMap(),
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    /** Read list cover (server thumbnail endpoint). */
    val heroThumbnail: String? = null,
    /** Whether the current account is an admin (gates file deletion and member management). */
    val isAdmin: Boolean = false,
    val isLocal: Boolean = false,
    /**
     * May rename, delete and remove members. A server gates that on the admin role; On My Device has
     * no roles and the catalog is the user's own, so it always can.
     */
    val canManageMembers: Boolean = false,
    /** A membership PATCH is in flight; rows are changed only after its server result arrives. */
    val memberRemovalRunning: Boolean = false,
)

/** Read list detail data: resolves the DTO; books are fetched in order via
 *  GET api/v1/readlists/{id}/books (with real readProgress). */
@HiltViewModel
class ReadListDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionManager: SessionManager,
    private val detailRepository: DetailRepository,
    private val searchRepository: SearchRepository,
    private val actionRepository: ActionRepository,
    private val bookBatchActions: BookBatchActions,
    private val listRepository: ListRepository,
    private val downloadRepository: DownloadRepository,
    private val contentChangeBus: ContentChangeBus,
    private val contentRowRefresher: ContentRowRefresher,
    private val serverAdminRepository: ServerAdminRepository,
    private val serverReachability: ServerReachability,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReadListDetailUiState())
    val uiState: StateFlow<ReadListDetailUiState> = _uiState.asStateFlow()

    private val batchController = BatchOperationController()
    val batchState = batchController.state
    val offline = serverReachability.offline

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    /** On My Device: the read list is derived from ComicInfo, so nothing on this page may edit it. */
    private fun isLocalSession() = sessionManager.activeSession.value is ActiveSession.Local

    /** Whether the book list currently shows the read list's own sequence, ascending. */
    private fun showingListOrder(): Boolean {
        val options = _options.value
        return options.sortField == listOrderTokenFor(BrowseContentType.Books) && options.sortAscending
    }

    private val _readLists = MutableStateFlow<List<ListEntry>?>(null)
    val readLists: StateFlow<List<ListEntry>?> = _readLists.asStateFlow()

    private var loadedId: Int? = null
    /** Entry the current state content belongs to (content resets when the entry changes;
     *  a forced refresh of the same entry keeps it). */
    private var contentId: Int? = null
    private var currentDtoId: String? = null
    // Persisted by BrowseOptionsScope.ReadListDetail in the screen; list order is that scope's default.
    private val _options = MutableStateFlow(defaultListOrderOptions(BrowseContentType.Books))
    val options: StateFlow<BrowseOptions> = _options.asStateFlow()
    private var displayedOptions: BrowseOptions? = null
    /**
     * Book feed. The DTO is resolved on every call, so the fetch reads [currentDtoId] instead of capturing it:
     * a reload of the same read list then keeps the pages already on screen (see [PagedFeed]).
     */
    private val booksFeed = PagedFeed(
        pageSize = PAGE_SIZE,
        identity = { book: Book -> book.id },
        fetch = { page, size ->
            currentDtoId?.let { dtoId ->
                val currentOptions = _options.value
                searchRepository.browseBooksPage(
                    libraryIds = null,
                    options = currentOptions,
                    page = page,
                    size = size,
                    extraConditions = listOf(leafCondition("readListId", "is", dtoId)),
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
            // Follow the active session: the admin role gates the book card menus.
            serverAdminRepository.adminStatus.collect { isAdmin ->
                // The saved server's role is not this device's: a local read list is managed by
                // whoever holds the device.
                val local = isLocalSession()
                _uiState.update {
                    it.copy(isAdmin = isAdmin && !local, isLocal = local, canManageMembers = isAdmin || local)
                }
            }
        }
        viewModelScope.launch {
            downloadRepository.downloadedIndex.collect {
                if (_options.value.downloadFilter != BrowseDownloadFilter.All) reloadBooks()
            }
        }
        observeContentChanges()
    }

    /**
     * Writes issued here or on another screen, plus server-side changes forwarded from SSE. Read state of the books
     * on screen is patched in place; a server-side change to a shown book re-reads just that row (the payload
     * carries ids only); everything else re-reads the list.
     */
    private fun observeContentChanges() {
        contentJob = viewModelScope.launch {
            contentChangeBus.observeChanges(
                patch = { patchContentChange(it) },
                reload = { change ->
                    if (change.kind == ContentChangeKind.Touched && change is ContentChange.Books) {
                        applyTouchedBooks(change)
                    } else {
                        reloadBooks()
                    }
                },
            )
        }
    }

    /** Fetch the touched book rows on screen and swap them in; ids not shown cost nothing. */
    private suspend fun applyTouchedBooks(change: ContentChange) {
        if (!showsAny(detailRepository.stableIdsOf(change))) return
        val rows = contentRowRefresher.books(change.dtoIds)
        if (rows.isEmpty()) return
        _uiState.update { state ->
            state.copy(books = state.books.orEmpty().map { row -> rows[row.id] ?: row })
        }
    }

    private fun patchContentChange(change: ContentChange): PatchOutcome {
        // Ids without values: a shown book costs one row fetch, this list's own change a reload,
        // anything else is not this page's business.
        if (change.kind == ContentChangeKind.Touched) {
            return when {
                change is ContentChange.Books ->
                    if (showsAny(detailRepository.stableIdsOf(change))) {
                        PatchOutcome.Declined
                    } else {
                        PatchOutcome.Patched
                    }

                change is ContentChange.ReadLists -> PatchOutcome.Declined
                else -> PatchOutcome.Patched
            }
        }
        return if (patchInPlace(change)) PatchOutcome.Patched else PatchOutcome.Declined
    }

    private fun patchInPlace(change: ContentChange): Boolean = when (change) {
        is ContentChange.Books -> {
            val ids = detailRepository.stableIdsOf(change)
            when (change.kind) {
                ContentChangeKind.ReadStateChanged -> patchBooksRead(ids, change.read ?: return true)
                ContentChangeKind.ProgressChanged -> patchBooksProgress(ids, change.progress ?: return true)
                // A member was renamed, moved or deleted: only the server knows the new rows.
                else -> !showsAny(ids)
            }
        }
        is ContentChange.ReadLists -> {
            val dtoId = currentDtoId
            when {
                // Another read list changed: not this page's business.
                dtoId == null || dtoId !in change.dtoIds -> true
                // The page renders only name/summary/ordered, and [save] has already put the
                // written values in the state: re-reading would blank the book list for nothing.
                change.kind == ContentChangeKind.MetadataChanged -> true
                // Membership, or this list's deletion (which closes the page): the server owns
                // the new rows.
                else -> false
            }
        }
        // Collections and smart lists are not this page's subject.
        else -> true
    }

    private fun showsAny(ids: Set<Int>): Boolean =
        ids.isNotEmpty() && _uiState.value.books.orEmpty().any { it.id in ids }

    private fun patchBooksRead(ids: Set<Int>, read: Boolean): Boolean {
        if (!showsAny(ids)) return true
        _uiState.update { state ->
            state.copy(
                books = state.books.orEmpty().map { book ->
                    if (book.id in ids) {
                        book.copy(progress = if (read) 1f else null)
                    } else {
                        book
                    }
                },
            )
        }
        return true
    }

    private fun patchBooksProgress(ids: Set<Int>, progress: Float): Boolean {
        if (!showsAny(ids)) return true
        _uiState.update { state ->
            state.copy(
                books = state.books.orEmpty().map { book ->
                    if (book.id in ids) book.copy(progress = progress) else book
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
        val dtoId = detailRepository.readListDtoId(stableId)
        loadJob?.cancel()
        if (contentId != stableId) {
            val isAdmin = _uiState.value.isAdmin
            displayedOptions = null
            _uiState.value = ReadListDetailUiState(
                hasSession = hasSession,
                isAdmin = isAdmin && !isLocalSession(),
                isLocal = isLocalSession(),
                canManageMembers = isAdmin || isLocalSession(),
            )
            _readLists.value = null
        }
        currentDtoId = dtoId
        if (!hasSession || dtoId == null) {
            _uiState.update { it.copy(hasSession = hasSession, loading = false) }
            return
        }
        // A reload of the same read list keeps the rows and pages it already loaded; the loading flag alone must
        // not blank the list (that flashed the whole list on every server-side change).
        val sameContent = contentId == stableId && displayedOptions == _options.value
        val keepPages = if (sameContent) booksFeed.page else 0
        val current = if (sameContent) _uiState.value.books.orEmpty() else emptyList()
        _uiState.update { it.copy(hasSession = true, loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                val readList = detailRepository.readListDetail(dtoId)
                if (readList == null) {
                    _uiState.update { it.copy(loading = false) }
                    return@launch
                }
                // An unordered read list has no sequence to show: its books sort by release date, so the
                // list-order choice this page defaults to (or an older build stored) must not reach the
                // query. Narrowed here, before the feed runs, so the first page is already the right one
                // and the panel's vocabulary matches what the page can offer.
                val chosen = _options.value
                val narrowed = listOptionsFor(BrowseContentType.Books, chosen, ordered = readList.ordered)
                val narrowedChanged = narrowed != chosen
                if (narrowedChanged) _options.value = narrowed
                // A narrowed sort is a different query over a different order: `newQuery` resets the feed,
                // so the pages loaded for the old order are dropped instead of being kept under it.
                val books = booksFeed.reload(current, keepPages, newQuery = !sameContent || narrowedChanged)
                if (gen != generation) return@launch
                // The detail DTO is the authoritative ordered membership, not the filtered/paged rows.
                // Older/projection-style responses without ids fall back to the unpaged member endpoint.
                val memberIds = if (readList.bookIds.isEmpty() && books.isNotEmpty()) {
                    detailRepository.readListBooks(dtoId, unpaged = true).items.map { it.id }
                } else {
                    readList.bookIds
                }
                registerMembers(memberIds)
                _uiState.update {
                    it.copy(
                        loading = false,
                        name = readList.name,
                        summary = readList.summary,
                        ordered = readList.ordered,
                        createdDate = readList.createdDate,
                        lastModifiedDate = readList.lastModifiedDate,
                        books = books,
                        bookDtoIds = memberIds,
                        hasMore = booksFeed.hasMore,
                        heroThumbnail = detailRepository.readListThumbnailUrl(dtoId),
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
                val books = booksFeed.append(state.books.orEmpty())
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
                        st.copy(loadingMore = false, books = books, hasMore = booksFeed.hasMore)
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(loadingMore = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    /**
     * ADMIN member management, deliberately separate from Delete Files. The server detail is
     * re-read before the guard so a stale loaded window can never remove the final member.
     * No row or membership id is hidden until the PATCH has succeeded.
     */
    fun removeSelectedBooks(stableIds: Set<Int>, onComplete: (Boolean) -> Unit): Boolean {
        val readListDtoId = currentDtoId ?: return false
        val state = _uiState.value
        if (!state.canManageMembers || state.memberRemovalRunning || stableIds.isEmpty()) return false
        _uiState.update { it.copy(memberRemovalRunning = true) }
        viewModelScope.launch {
            val ok = try {
                val detail = detailRepository.readListDetail(readListDtoId)
                if (detail == null) {
                    false
                } else {
                    val fullMemberIds = detail.bookIds
                    registerMembers(fullMemberIds)
                    if (currentDtoId == readListDtoId) {
                        _uiState.update { it.copy(bookDtoIds = fullMemberIds) }
                    }
                    val targets = targetsFor(stableIds)
                    val selectedDtoIds = targets.map { it.second }
                    if (targets.size != stableIds.size ||
                        !canRemoveSelectedMembers(fullMemberIds, selectedDtoIds)
                    ) {
                        false
                    } else {
                        actionRepository.removeBooksFromReadList(readListDtoId, selectedDtoIds)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (ok && currentDtoId == readListDtoId) {
                _uiState.update {
                    it.copy(
                        books = it.books?.filterNot { book -> book.id in stableIds },
                        bookDtoIds = it.bookDtoIds.filterNot { dtoId ->
                            StableIds.book(dtoId) in stableIds
                        },
                    )
                }
            }
            if (currentDtoId == readListDtoId) {
                _uiState.update { it.copy(memberRemovalRunning = false) }
            }
            if (!ok) {
                _events.emit(
                    context.getString(
                        R.string.common_action_failed_retry,
                        context.getString(R.string.list_batch_remove_from_read_list),
                    ),
                )
            }
            // Completion is deliberately after the server answer: failure retains every selected row.
            onComplete(ok)
        }
        return true
    }

    /** Sequential full-membership read/unread batch; only failed or unmapped ids stay selected. */
    fun markSelectedBooks(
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
                patchBooksRead(succeededStableIds, read)
            },
        ) {
            bookBatchActions.mark(targets.map { it.second }, read, batchController)
        }
    }

    /** Downloads also cover selected members whose rows have not been paged into the UI yet. */
    fun downloadSelectedBooks(
        stableIds: Set<Int>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.lists_download_selected_books),
            onComplete = onComplete,
        ) {
            batchController.run(targets.map { it.second }) { bookDtoId ->
                val book = detailRepository.bookDetail(bookDtoId)
                    ?: throw IllegalStateException("Book $bookDtoId was not found")
                downloadRepository.enqueueBook(
                    book.id,
                    book.metadata.title.ifBlank { book.name },
                    book.media.pagesCount,
                    mediaType = book.media.mediaType,
                    epubDivinaCompatible = book.media.epubDivinaCompatible,
                    seriesDtoId = book.seriesId,
                )
            }
        }
    }

    /** Batch-add in read-list order with one repository read-modify-write cycle. */
    fun addSelectedBooksToReadList(
        entry: ListEntry,
        stableIds: Set<Int>,
        onComplete: (Boolean) -> Unit,
    ): Boolean {
        val local = isLocalSession()
        if (!_uiState.value.canManageMembers || serverReachability.offline.value) return false
        if (sessionManager.clients.value == null && !local) return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        val targets = targetsFor(stableIds)
        // A single PATCH cannot report an unmapped subset; retain the whole selection instead of dropping it.
        if (targets.isEmpty() || targets.size != stableIds.size) return false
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
            onComplete(ok)
        }
        return true
    }

    /**
     * Real DTO baselines, including selected books outside the composed rows. Failed loads stay
     * addressable by shared fields and are reported separately so the editor can offer an in-place retry.
     */
    suspend fun loadSelectedBookMetadata(stableIds: Set<Int>): BookBatchMetadataLoadResult {
        val dtoIds = targetsFor(stableIds).map { it.second }
        return try {
            detailRepository.loadBookBatchMetadata(dtoIds)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            BookBatchMetadataLoadResult(failedIds = dtoIds)
        }
    }

    fun updateSelectedBookMetadata(
        stableIds: Set<Int>,
        bodies: Map<String, JsonObject>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        val targets = targetsFor(stableIds)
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

    /** Delete Files is a full-batch action; it never stands in for membership removal. */
    fun deleteSelectedBooks(stableIds: Set<Int>, onComplete: (Set<Int>) -> Unit): Boolean {
        if (!_uiState.value.isAdmin) return false
        val targets = targetsFor(stableIds)
        return startBatch(
            selectedIds = stableIds,
            targets = targets,
            actionLabel = context.getString(R.string.selection_delete_files),
            onComplete = onComplete,
            successMessageRes = R.string.batch_books_deleted,
            after = { outcome ->
                val succeeded = outcome.succeeded.toSet()
                val removedStableIds = targets.filter { it.second in succeeded }.map { it.first }.toSet()
                if (removedStableIds.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            books = it.books?.filterNot { book -> book.id in removedStableIds },
                            bookDtoIds = it.bookDtoIds.filterNot { dtoId ->
                                StableIds.book(dtoId) in removedStableIds
                            },
                        )
                    }
                }
            },
        ) {
            bookBatchActions.deleteFiles(targets.map { it.second }, batchController)
        }
    }

    /** Stable ids in full member/display order for the picker's seeded-create flow. */
    fun selectedBooksInListOrder(stableIds: Set<Int>): List<Int> = targetsFor(stableIds).map { it.first }

    /** Every selected DTO id in list order, including books whose edit baseline failed to load. */
    fun selectedBookDtoIds(stableIds: Set<Int>): List<String> = targetsFor(stableIds).map { it.second }

    /** Mark one row read/unread; demo data keeps its existing local fallback in the screen. */
    fun markBooksRead(stableIds: Set<Int>, read: Boolean): Boolean {
        val bookDtoIds = stableIds.mapNotNull { detailRepository.bookDtoId(it) }
        if (bookDtoIds.isEmpty()) return false
        viewModelScope.launch {
            val results = bookDtoIds.map { dtoId ->
                if (read) actionRepository.markBookRead(dtoId)
                else actionRepository.markBookUnread(dtoId)
            }
            if (results.any { it }) {
                _uiState.update { st ->
                    st.copy(books = st.books?.map {
                        if (it.id in stableIds) it.copy(progress = if (read) 1f else null) else it
                    })
                }
            }
        }
        return true
    }

    /** Download one row from its context menu. Full selection uses [downloadSelectedBooks]. */
    fun downloadBooks(stableIds: Set<Int>, onDone: (Boolean) -> Unit) {
        val books = _uiState.value.books.orEmpty().filter { it.id in stableIds }
        if (books.size != stableIds.size) return onDone(false)
        viewModelScope.launch {
            val ok = books.all { book ->
                val dtoId = detailRepository.bookDtoId(book.id)
                if (dtoId == null) {
                    false
                } else {
                    downloadRepository.enqueueBook(
                        dtoId,
                        book.title,
                        book.pageCount,
                        mediaType = book.mediaType,
                        epubDivinaCompatible = book.epubDivinaCompatible,
                        seriesDtoId = book.seriesDtoId,
                    )
                    true
                }
            }
            onDone(ok)
        }
    }

    /** Register deterministic ids for unloaded members too, so seeded list creation loses no selection. */
    private fun registerMembers(memberIds: List<String>) {
        memberIds.forEach { dtoId ->
            DetailIdRegistry.registerBook(StableIds.book(dtoId), dtoId)
        }
    }

    /**
     * Resolve against full membership plus the currently loaded rows. The latter covers a member
     * added after the detail snapshot; an id that is neither current nor loaded is never resurrected
     * from the global registry for a stale destructive action.
     */
    private fun targetsFor(stableIds: Set<Int>): List<Pair<Int, String>> = buildList {
        val loadedDtoIds = _uiState.value.books.orEmpty().mapNotNull { DetailIdRegistry.bookDtoId(it.id) }
        (_uiState.value.bookDtoIds + loadedDtoIds).distinct().forEach { dtoId ->
            val stableId = StableIds.book(dtoId)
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
            val currentMembers = _uiState.value.bookDtoIds.map(StableIds::book).toSet()
            val retryInput = selectedIds.filter { it in currentMembers }.toSet()
            val mappedIds = targets.map { it.first }.toSet()
            val failedDtoIds = outcome.failed.toSet()
            val failedStableIds = targets.filter { it.second in failedDtoIds && it.first in currentMembers }
                .map { it.first }
            val retained = (retryInput - mappedIds) + failedStableIds
            if (successMessageRes != null) {
                // Metadata/delete completion follows iOS: count a full success, but keep a partial
                // failure focused on its detailed diagnostic rather than adding an action/success line.
                outcome.completionMessage(context, successMessageRes)?.let { _events.emit(it) }
            } else {
                outcome.failureMessage(context)?.let { message ->
                    _events.emit("$actionLabel\n$message")
                }
            }
            // Former members and unmapped rows that disappeared are never reintroduced into retry selection.
            onComplete(retained)
        }
        return true
    }

    /** Resolve the stableId of the series a book belongs to, for the iOS BooksListView "Open Series". */
    fun seriesStableIdForBook(bookStableId: Int, onResult: (Int?) -> Unit) {
        viewModelScope.launch {
            onResult(detailRepository.seriesStableIdForBook(bookStableId))
        }
    }

    /**
     * Refresh read-list targets on every picker opening. The full membership snapshot makes a target
     * disabled only when it contains the entire selection, and cannot linger after an earlier create/add.
     */
    fun ensureReadListsLoaded() {
        val clients = sessionManager.clients.value
        // On My Device has no client at all; its catalog is read from disk, not from a server.
        if (clients == null && !isLocalSession()) return
        if (serverReachability.offline.value) return
        listTargetsJob?.cancel()
        listTargetsJob = viewModelScope.launch {
            try {
                val dtos = listRepository.readLists()
                if (sessionManager.clients.value?.cacheNamespace != clients?.cacheNamespace) return@launch
                // The mapper registers stableId → DTO id; hand-built entries make add calls unresolvable.
                val entries = dtos.map { it.toListEntry() }
                val members = entries.zip(dtos).associate { (entry, dto) ->
                    entry.id to dto.bookIds.toSet()
                }
                _uiState.update { it.copy(readListMembers = members) }
                _readLists.value = entries
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the last usable snapshot; opening the picker again always attempts a refresh.
            }
        }
    }

    /** Targets containing only part of the selection remain enabled for an idempotent full-batch add. */
    fun listsAlreadyContaining(stableIds: Set<Int>): Set<Int> {
        val targets = targetsFor(stableIds)
        if (targets.size != stableIds.size) return emptySet()
        val selectedDtoIds = targets.map { it.second }.toSet()
        if (selectedDtoIds.isEmpty()) return emptySet()
        return _uiState.value.readListMembers.filterValues { it.containsAll(selectedDtoIds) }.keys
    }

    /** Add a book to another read list; returns false when there is no DTO mapping. */
    fun addBookToReadList(entry: ListEntry, bookStableId: Int): Boolean {
        val bookDtoId = detailRepository.bookDtoId(bookStableId) ?: return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        viewModelScope.launch {
            actionRepository.addBookToReadList(readListDtoId, bookDtoId)
        }
        return true
    }

    /**
     * Commit the member order a drag produced, in stable ids of the visible window.
     *
     * Only the loaded rows moved: their slots in the full membership are filled in the new sequence,
     * so a list longer than one page never loses the members it has not paged in yet. The write is one
     * read-modify-write (a local renumber, or a single PATCH), not one request per moved row.
     *
     * Like the kmrs webui's `EditReadListBooks`, the write carries the *whole* ordered `bookIds`
     * array: kmrs numbers members by their index in that array. An unchanged membership set is not a
     * no-op — only an unchanged sequence is (the webui's `dirty` check compares `saved[i] !== id`).
     */
    fun reorderBooks(orderedStableIds: List<Int>, originalStableIds: List<Int> = orderedStableIds) {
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
        val full = _uiState.value.bookDtoIds
        // Resolve slots against the untouched membership; see [projectMemberOrder] for why the
        // lookup must not run on the mutable result.
        val reordered = projectMemberOrder(
            full = full,
            orderedStableIds = orderedStableIds,
            originalStableIds = originalStableIds,
            stableOf = StableIds::book,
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
        // Optimistic: the release must not snap the rows back while the write is in flight. A failed
        // write restores the real order with a reload instead of leaving a phantom sequence behind.
        val rows = _uiState.value.books.orEmpty().associateBy { it.id }
        _uiState.update {
            it.copy(bookDtoIds = reordered, books = orderedStableIds.mapNotNull { stableId -> rows[stableId] })
        }
        // Diagnostic for "release snaps back": the order we commit, then whether the server took it.
        com.kmworks.kmreader.core.logging.AppLog.i(
            "Lists",
            "reorder " + dtoId + " first=" + reordered.take(3) + " count=" + reordered.size,
        )
        viewModelScope.launch {
            val ok = actionRepository.reorderReadListBooks(dtoId, reordered)
            com.kmworks.kmreader.core.logging.AppLog.i("Lists", "reorder write ok=$ok count=${reordered.size}")
            if (!ok) {
                _events.emit(
                    context.getString(
                        R.string.common_action_failed_retry,
                        context.getString(R.string.lists_reorder_action),
                    ),
                )
                reloadBooks()
            }
        }
    }

    /**
     * Rename/reorder the read list (PATCH api/v1/readlists/{id}). The new values are applied to the
     * state here so the content-change broadcast can be patched instead of forcing a reload.
     */
    fun save(name: String, summary: String, ordered: Boolean, onDone: (Boolean) -> Unit) {
        val dtoId = currentDtoId ?: return onDone(false)
        viewModelScope.launch {
            val wasOrdered = _uiState.value.ordered
            val ok = listRepository.updateReadList(dtoId, name, summary, ordered)
            if (ok) {
                _uiState.update { it.copy(name = name, summary = summary, ordered = ordered) }
                // `ordered` decides both the sort the page can offer and the order it shows, so a flip
                // re-reads the books from the first page instead of keeping rows sorted by an order the
                // page no longer has (the iOS app reloads on the same toggle).
                if (wasOrdered != ordered) {
                    _options.value = listOptionsAfterOrderedChange(
                        BrowseContentType.Books,
                        _options.value,
                        ordered,
                    )
                    reloadBooks()
                }
            }
            onDone(ok)
        }
    }

    /** Delete the read list; the caller closes the page when the write succeeds. */
    fun delete(onDone: (Boolean) -> Unit) {
        val dtoId = currentDtoId ?: return onDone(false)
        viewModelScope.launch { onDone(listRepository.deleteReadList(dtoId)) }
    }

    /** Create a read list from the picker's selection (its books, or the books of its series); reports the new entry. */
    fun createReadListEntry(
        name: String,
        summary: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) {
        viewModelScope.launch {
            onDone(newReadListEntry(listRepository, detailRepository, name, summary, ordered, selection))
        }
    }

    /** Metadata baseline for editing a book from the read list rows (the row only carries the card fields). */
    suspend fun bookMetadata(stableId: Int): BookDetailMeta? =
        detailRepository.bookDtoId(stableId)?.let { dtoId ->
            detailRepository.bookDetail(dtoId)?.toBookDetailMeta()
        }

    /** Save book metadata (BookEditSheet flow, mirrors BookDetailViewModel.saveMetadata):
     *  succeeds immediately when nothing changed; the write signal re-reads the list. */
    fun saveBookMetadata(stableId: Int, baseTitle: String, draft: BookMetadataDraft, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        val original = draft.baseline ?: return onDone(false)
        val body = draft.toUpdateDto(baseTitle, original) ?: return onDone(true)
        viewModelScope.launch {
            onDone(actionRepository.updateBookMetadata(dtoId, body))
        }
    }

    /** Re-analyze a book (thin wrapper: dtoId lookup + ActionRepository). */
    fun analyzeBook(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.analyzeBook(dtoId)) }
    }

    /** Refresh book metadata (thin wrapper: dtoId lookup + ActionRepository). */
    fun refreshBookMetadata(stableId: Int, onDone: (Boolean) -> Unit) {
        val dtoId = detailRepository.bookDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.refreshBookMetadata(dtoId)) }
    }

    /** Web share link for a book ({baseUrl}/book/{dtoId}). */
    fun bookWebUrl(stableId: Int): String? {
        val dtoId = detailRepository.bookDtoId(stableId) ?: return null
        val clients = sessionManager.clients.value ?: return null
        return "${clients.baseUrl}/book/$dtoId"
    }

    /** Force-reload the current list (load deduplicates the same entry, so clear loadedId first). */
    /** Applies the overlay to the readListId query while preserving manual order unless sort is chosen. */
    fun setOptions(options: BrowseOptions) {
        if (_options.value == options) return
        _options.value = options
        reloadBooks()
    }

    private fun reloadBooks() {
        val stableId = loadedId ?: return
        loadedId = null
        load(stableId)
    }

    private companion object {
        const val PAGE_SIZE = 50
    }
}
