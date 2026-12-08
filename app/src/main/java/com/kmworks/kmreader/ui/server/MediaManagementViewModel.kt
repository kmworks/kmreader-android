package com.kmworks.kmreader.ui.server

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.PageHashKnownDto
import com.kmworks.kmreader.core.api.model.PageHashMatchDto
import com.kmworks.kmreader.core.api.model.PageHashUnknownDto
import com.kmworks.kmreader.core.api.model.ReadProgressDto
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.BatchOperationController
import com.kmworks.kmreader.core.data.BatchOperationOutcome
import com.kmworks.kmreader.core.data.BookBatchActions
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ListRepository
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.libraryChanges
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.server.ServerAdminRepository
import com.kmworks.kmreader.data.SampleData.ListEntry
import com.kmworks.kmreader.ui.components.completionMessage
import com.kmworks.kmreader.ui.components.failureMessage
import com.kmworks.kmreader.ui.detail.BookBatchMetadataRow
import com.kmworks.kmreader.ui.detail.toBookBatchMetadataRow
import com.kmworks.kmreader.ui.lists.ListSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Sections of the media-maintenance page, mirroring the iOS MediaManagementView list. */
enum class MediaSection { Analysis, MissingPosters, Duplicates, Known, Unknown }

/** Triage action recorded for a duplicate page hash (mirrors iOS PageHashAction). */
enum class PageHashAction(val raw: String) {
    DeleteAuto("DELETE_AUTO"),
    DeleteManual("DELETE_MANUAL"),
    Ignore("IGNORE"),
}

data class LibraryFilterOption(val id: String, val name: String)

data class MediaUiState(
    val section: MediaSection = MediaSection.Analysis,
    /** Active account identity; selection and batch completion must never cross this boundary. */
    val instanceKey: String? = null,
    val isAdmin: Boolean = false,
    val isOnline: Boolean = false,
    val loading: Boolean = true,
    val libraries: List<LibraryFilterOption> = emptyList(),
    val selectedLibraryIds: Set<String> = emptySet(),
    val filterError: Boolean = true,
    val filterUnsupported: Boolean = true,
    val filterActions: Set<PageHashAction> = setOf(PageHashAction.DeleteAuto, PageHashAction.DeleteManual),
    val books: List<BookDto> = emptyList(),
    val booksTotal: Long? = null,
    val known: List<PageHashKnownDto> = emptyList(),
    val unknown: List<PageHashUnknownDto> = emptyList(),
    val processedHashes: Set<String> = emptySet(),
    val hasMore: Boolean = false,
    val busy: Boolean = false,
    val matchesHash: String? = null,
    val matches: List<PageHashMatchDto> = emptyList(),
    val matchesLoading: Boolean = false,
    val pendingDeleteMatches: PageHashKnownDto? = null,
    val pendingAutoDelete: PageHashKnownDto? = null,
    /** Read-list picker data is loaded only for the Missing Posters batch action. */
    val readLists: List<ListEntry> = emptyList(),
    val readListMembers: Map<Int, Set<String>> = emptyMap(),
    val messageRes: Int? = null,
    /** Preformatted per-item batch diagnostics and full-success counts. */
    val messageText: String? = null,
) {
    val canAdministerOnline: Boolean get() = isAdmin && isOnline
}

/**
 * Media maintenance, aligned with the iOS media screens: analyzer issues (`media status error /
 * unsupported`), books without a poster, duplicate files grouped by hash, and known/unknown duplicate
 * pages with their triage actions (ignore / manual delete / auto delete), match listing and deletion.
 */
@HiltViewModel
class MediaManagementViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ServerAdminRepository,
    private val actionRepository: ActionRepository,
    private val bookBatchActions: BookBatchActions,
    private val listRepository: ListRepository,
    private val detailRepository: DetailRepository,
    private val contentChangeBus: ContentChangeBus,
) : ViewModel() {

    private val _state = MutableStateFlow(MediaUiState())
    val state: StateFlow<MediaUiState> = _state.asStateFlow()

    private val batchController = BatchOperationController()
    val batchState = batchController.state

    private var page = 0
    private var loaded = false
    private var capabilityGeneration = 0

    private fun isCapabilityCurrent(generation: Int): Boolean =
        generation == capabilityGeneration && _state.value.canAdministerOnline

    init {
        viewModelScope.launch {
            var activeInstance: String? = null
            var couldAdminister = false
            repository.adminCapabilities.collect { capabilities ->
                val generation = ++capabilityGeneration
                val instanceChanged = activeInstance != capabilities.instanceKey
                activeInstance = capabilities.instanceKey
                val shouldLoad = capabilities.canAdministerOnline && (instanceChanged || !couldAdminister)
                couldAdminister = capabilities.canAdministerOnline
                if (instanceChanged || !capabilities.canManageServer) {
                    page = 0
                    loaded = false
                    _state.update { current ->
                        MediaUiState(
                            section = current.section,
                            instanceKey = capabilities.instanceKey,
                            isAdmin = capabilities.canManageServer,
                            isOnline = capabilities.isOnline,
                            loading = capabilities.canAdministerOnline,
                        )
                    }
                } else {
                    _state.update { current ->
                        current.copy(
                            instanceKey = capabilities.instanceKey,
                            isAdmin = capabilities.canManageServer,
                            isOnline = capabilities.isOnline,
                            loading = if (capabilities.canAdministerOnline) current.loading else false,
                            busy = if (capabilities.canAdministerOnline) current.busy else false,
                            matchesLoading = if (capabilities.canAdministerOnline) current.matchesLoading else false,
                        )
                    }
                }
                if (shouldLoad) {
                    viewModelScope.launch {
                        val libraries = repository.libraries().map { LibraryFilterOption(it.id, it.name) }
                        if (!isCapabilityCurrent(generation)) return@launch
                        _state.update { it.copy(libraries = libraries) }
                        load(reset = true)
                    }
                }
            }
        }
        // The library filter shows names: re-read them when the library configuration changes elsewhere.
        viewModelScope.launch {
            contentChangeBus.libraryChanges().collect {
                if (!_state.value.canAdministerOnline) return@collect
                val generation = capabilityGeneration
                val libraries = runCatching { repository.libraries() }.getOrNull() ?: return@collect
                if (!isCapabilityCurrent(generation)) return@collect
                _state.update { it.copy(libraries = libraries.map { lib -> LibraryFilterOption(lib.id, lib.name) }) }
            }
        }
    }

    fun select(section: MediaSection) {
        if (section == _state.value.section) return
        page = 0
        loaded = false
        _state.update {
            it.copy(
                section = section,
                books = emptyList(),
                known = emptyList(),
                unknown = emptyList(),
                processedHashes = emptySet(),
                loading = true,
                hasMore = false,
            )
        }
        load(reset = true)
    }

    fun toggleError() {
        _state.update { it.copy(filterError = !it.filterError) }
        reload()
    }

    fun toggleUnsupported() {
        _state.update { it.copy(filterUnsupported = !it.filterUnsupported) }
        reload()
    }

    fun toggleLibrary(libraryId: String) {
        _state.update {
            val next = if (libraryId in it.selectedLibraryIds) {
                it.selectedLibraryIds - libraryId
            } else {
                it.selectedLibraryIds + libraryId
            }
            it.copy(selectedLibraryIds = next)
        }
        reload()
    }

    fun clearLibraries() {
        if (_state.value.selectedLibraryIds.isEmpty()) return
        _state.update { it.copy(selectedLibraryIds = emptySet()) }
        reload()
    }

    fun toggleAction(action: PageHashAction) {
        _state.update {
            val next = if (action in it.filterActions) {
                it.filterActions - action
            } else {
                it.filterActions + action
            }
            it.copy(filterActions = next)
        }
        reload()
    }

    fun load(reset: Boolean) {
        if (!_state.value.canAdministerOnline) {
            _state.update { it.copy(loading = false) }
            return
        }
        if (!reset && (loaded || _state.value.loading || _state.value.busy)) return
        val generation = capabilityGeneration
        if (reset) {
            page = 0
            loaded = false
            _state.update { it.copy(loading = true, hasMore = false) }
        }
        val snapshot = _state.value
        val section = snapshot.section
        val actions = snapshot.filterActions.map { it.raw }
        if (section == MediaSection.Known && actions.isEmpty()) {
            _state.update { it.copy(known = emptyList(), loading = false, hasMore = false) }
            return
        }
        val statuses = buildList {
            if (snapshot.filterError) add("ERROR")
            if (snapshot.filterUnsupported) add("UNSUPPORTED")
        }
        if (section == MediaSection.Analysis && statuses.isEmpty()) {
            _state.update { it.copy(books = emptyList(), loading = false, hasMore = false) }
            return
        }
        viewModelScope.launch {
            when (section) {
                MediaSection.Analysis,
                MediaSection.MissingPosters,
                MediaSection.Duplicates -> {
                    val paged = when (section) {
                        MediaSection.Analysis -> repository.mediaAnalysisBooks(
                            statuses = statuses,
                            libraryIds = snapshot.selectedLibraryIds.toList().ifEmpty { null },
                            page = page,
                        )
                        MediaSection.MissingPosters -> repository.missingPosterBooks(page)
                        else -> repository.duplicateBooks(page, size = DUPLICATE_PAGE_SIZE)
                    }
                    if (!isCapabilityCurrent(generation)) return@launch
                    if (section == MediaSection.MissingPosters) {
                        // Select All also covers rows not currently composed. Register every loaded DTO now so
                        // CoverArt and the read-list creation helpers can resolve the same stable ids as the rows.
                        paged.items.forEach { it.toUiBook() }
                    }
                    _state.update {
                        it.copy(
                            books = if (reset) paged.items else it.books + paged.items,
                            booksTotal = paged.totalElements,
                            hasMore = paged.hasMore,
                            loading = false,
                        )
                    }
                    page += 1
                    loaded = !paged.hasMore
                }
                MediaSection.Known -> {
                    val paged = repository.knownPageHashes(page, size = HASH_PAGE_SIZE, actions = actions)
                    if (!isCapabilityCurrent(generation)) return@launch
                    _state.update {
                        it.copy(
                            known = if (reset) paged.items else it.known + paged.items,
                            hasMore = paged.hasMore,
                            loading = false,
                        )
                    }
                    page += 1
                    loaded = !paged.hasMore
                }
                MediaSection.Unknown -> {
                    val paged = repository.unknownPageHashes(page, size = HASH_PAGE_SIZE)
                    if (!isCapabilityCurrent(generation)) return@launch
                    _state.update {
                        it.copy(
                            unknown = if (reset) paged.items else it.unknown + paged.items,
                            hasMore = paged.hasMore,
                            loading = false,
                        )
                    }
                    page += 1
                    loaded = !paged.hasMore
                }
            }
        }
    }

    fun openMatches(hash: String) {
        if (!_state.value.canAdministerOnline) return
        val generation = capabilityGeneration
        _state.update { it.copy(matchesHash = hash, matches = emptyList(), matchesLoading = true) }
        viewModelScope.launch {
            val paged = repository.pageHashMatches(hash)
            if (!isCapabilityCurrent(generation)) return@launch
            _state.update { it.copy(matches = paged.items, matchesLoading = false) }
        }
    }

    fun closeMatches() {
        _state.update { it.copy(matchesHash = null, matches = emptyList(), matchesLoading = false) }
    }

    fun thumbnailUrl(bookId: String, pageNumber: Int): String? =
        repository.pageThumbnailUrl(bookId, pageNumber)

    fun bookThumbnailUrl(bookId: String): String? = repository.bookThumbnailUrl(bookId)

    /** Known-hash action change (auto delete asks for confirmation first on the UI side). */
    fun updateKnownAction(entry: PageHashKnownDto, action: PageHashAction) {
        if (!_state.value.canAdministerOnline || _state.value.busy) return
        val generation = capabilityGeneration
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            if (!isCapabilityCurrent(generation)) return@launch
            val ok = repository.updatePageHash(entry.hash, entry.propertySize, action.raw)
            if (!isCapabilityCurrent(generation)) return@launch
            _state.update {
                it.copy(
                    busy = false,
                    messageRes = if (ok) R.string.server_admin_action_queued else R.string.server_admin_action_failed,
                )
            }
            if (ok) reload()
        }
    }

    fun askDeleteMatches(entry: PageHashKnownDto) {
        _state.update { it.copy(pendingDeleteMatches = entry) }
    }

    fun cancelDeleteMatches() {
        _state.update { it.copy(pendingDeleteMatches = null) }
    }

    fun confirmDeleteMatches() {
        val entry = _state.value.pendingDeleteMatches ?: return
        if (!_state.value.canAdministerOnline) return
        val generation = capabilityGeneration
        _state.update { it.copy(pendingDeleteMatches = null, busy = true) }
        viewModelScope.launch {
            if (!isCapabilityCurrent(generation)) return@launch
            val ok = repository.deleteAllPageHashMatches(entry.hash)
            if (!isCapabilityCurrent(generation)) return@launch
            _state.update {
                it.copy(
                    busy = false,
                    messageRes = if (ok) {
                        R.string.server_admin_media_matches_deleted
                    } else {
                        R.string.server_admin_action_failed
                    },
                )
            }
            if (ok) reload()
        }
    }

    fun askAutoDelete(entry: PageHashKnownDto) {
        _state.update { it.copy(pendingAutoDelete = entry) }
    }

    fun cancelAutoDelete() {
        _state.update { it.copy(pendingAutoDelete = null) }
    }

    fun confirmAutoDelete() {
        val entry = _state.value.pendingAutoDelete ?: return
        _state.update { it.copy(pendingAutoDelete = null) }
        updateKnownAction(entry, PageHashAction.DeleteAuto)
    }

    /** Triage one unknown hash; the row stays hidden until the list is exhausted (like iOS). */
    fun markUnknown(entry: PageHashUnknownDto, action: PageHashAction) {
        if (!_state.value.canAdministerOnline || _state.value.busy) return
        val generation = capabilityGeneration
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            if (!isCapabilityCurrent(generation)) return@launch
            val ok = repository.updatePageHash(entry.hash, entry.propertySize, action.raw)
            if (!isCapabilityCurrent(generation)) return@launch
            if (!ok) {
                _state.update {
                    it.copy(busy = false, messageRes = R.string.server_admin_action_failed)
                }
                return@launch
            }
            _state.update {
                it.copy(busy = false, processedHashes = it.processedHashes + entry.hash)
            }
            if (_state.value.unknown.all { it.hash in _state.value.processedHashes }) {
                reload()
            }
        }
    }

    /** Bulk triage of the rows still visible (iOS "Ignore / Manual Delete / Auto Delete Remaining"). */
    fun markAllUnknown(action: PageHashAction) {
        if (!_state.value.canAdministerOnline || _state.value.busy) return
        val generation = capabilityGeneration
        val snapshot = _state.value
        val visible = snapshot.unknown.filter { it.hash !in snapshot.processedHashes }
        if (visible.isEmpty()) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            for (entry in visible) {
                if (!isCapabilityCurrent(generation)) return@launch
                val ok = repository.updatePageHash(entry.hash, entry.propertySize, action.raw)
                if (!isCapabilityCurrent(generation)) return@launch
                if (!ok) {
                    _state.update {
                        it.copy(busy = false, messageRes = R.string.server_admin_action_failed)
                    }
                    return@launch
                }
                _state.update { it.copy(processedHashes = it.processedHashes + entry.hash) }
            }
            _state.update { it.copy(busy = false) }
            reload()
        }
    }

    fun deleteMatch(match: PageHashMatchDto) {
        if (!_state.value.canAdministerOnline) return
        val generation = capabilityGeneration
        val hash = _state.value.matchesHash ?: return
        viewModelScope.launch {
            if (!isCapabilityCurrent(generation)) return@launch
            val ok = repository.deletePageHashMatch(hash, match.bookId, match.pageNumber)
            if (!isCapabilityCurrent(generation)) return@launch
            _state.update {
                if (ok) {
                    it.copy(
                        matches = it.matches.filterNot { row ->
                            row.bookId == match.bookId && row.pageNumber == match.pageNumber
                        },
                        messageRes = R.string.server_admin_media_match_deleted,
                    )
                } else {
                    it.copy(messageRes = R.string.server_admin_action_failed)
                }
            }
        }
    }

    /** Stable ids in display order; Set iteration must never determine read-list or request order. */
    fun loadedBookIds(): List<Int> = _state.value.books.map { StableIds.book(it.id) }

    private data class BookTarget(val stableId: Int, val dtoId: String, val book: BookDto)

    private fun targetsFor(selectedIds: Set<Int>): List<BookTarget> {
        if (_state.value.section != MediaSection.MissingPosters) return emptyList()
        return _state.value.books.mapNotNull { book ->
            val stableId = StableIds.book(book.id)
            if (stableId in selectedIds) BookTarget(stableId, book.id, book) else null
        }
    }

    private fun canStartBatch(selectedIds: Set<Int>): Boolean =
        selectedIds.isNotEmpty() &&
            _state.value.section == MediaSection.MissingPosters &&
            _state.value.canAdministerOnline &&
            !batchState.value.isRunning

    /**
     * Missing-poster search returns complete BookDto objects, including metadata and locks. They are
     * already the editor's real baseline, so no per-book detail fetch is needed on this surface.
     */
    fun selectedBookMetadataRows(selectedIds: Set<Int>): List<BookBatchMetadataRow> =
        targetsFor(selectedIds).map { it.book.toBookBatchMetadataRow() }

    fun markSelected(
        selectedIds: Set<Int>,
        read: Boolean,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean = startBatch(selectedIds, onComplete, onSucceeded = { succeeded ->
        val succeededIds = succeeded.toSet()
        _state.update { current ->
            current.copy(
                books = current.books.map { book ->
                    if (book.id !in succeededIds) return@map book
                    book.copy(
                        readProgress = if (read) {
                            (book.readProgress ?: ReadProgressDto()).copy(
                                completed = true,
                                page = book.media.pagesCount,
                            )
                        } else {
                            null
                        },
                    )
                },
            )
        }
    }) { dtoIds ->
        bookBatchActions.mark(dtoIds, read, batchController)
    }

    fun updateSelectedBookMetadata(
        selectedIds: Set<Int>,
        bodies: Map<String, JsonObject>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean = startBatch(
        selectedIds = selectedIds,
        onComplete = onComplete,
        successMessageRes = R.string.batch_books_updated,
        onSucceeded = { succeeded ->
            // Raw Missing Posters rows are also the next editor baseline. Refresh every successful DTO,
            // including during a partial batch, rather than leaving old values/locks until a full reload.
            val refreshInstance = _state.value.instanceKey
            val refreshed = succeeded.mapNotNull { dtoId ->
                if (_state.value.instanceKey != refreshInstance) return@mapNotNull null
                detailRepository.bookDetail(dtoId)?.let { dtoId to it }
            }.toMap()
            if (refreshed.isNotEmpty() && _state.value.instanceKey == refreshInstance) {
                _state.update { current ->
                    current.copy(books = current.books.map { refreshed[it.id] ?: it })
                }
            }
        },
    ) { dtoIds ->
        bookBatchActions.updateMetadata(dtoIds, bodies, batchController)
    }

    /** The whole page is admin-only, but keep the destructive command's own role guard as well. */
    fun deleteSelected(
        selectedIds: Set<Int>,
        onComplete: (Set<Int>) -> Unit,
    ): Boolean {
        if (!_state.value.isAdmin) return false
        return startBatch(
            selectedIds = selectedIds,
            onComplete = onComplete,
            successMessageRes = R.string.batch_books_deleted,
            onSucceeded = { succeeded ->
                val succeededIds = succeeded.toSet()
                _state.update { current ->
                    current.copy(books = current.books.filterNot { it.id in succeededIds })
                }
            },
        ) { dtoIds ->
            bookBatchActions.deleteFiles(dtoIds, batchController)
        }
    }

    /**
     * Runs one sequential book batch and leaves exactly the failed ids selected. Successful local
     * patches keep retry rows usable until the same paged query has refreshed from the server.
     */
    private fun startBatch(
        selectedIds: Set<Int>,
        onComplete: (Set<Int>) -> Unit,
        @StringRes successMessageRes: Int? = null,
        onSucceeded: suspend (List<String>) -> Unit = {},
        operation: suspend (List<String>) -> BatchOperationOutcome,
    ): Boolean {
        if (!canStartBatch(selectedIds)) return false
        val targets = targetsFor(selectedIds)
        if (targets.isEmpty()) return false
        val instanceKey = _state.value.instanceKey
        viewModelScope.launch {
            val outcome = operation(targets.map { it.dtoId })
            // Connectivity may flap while a write is in flight; per-id outcomes still matter. Only
            // an actual account/section replacement invalidates this completion.
            if (instanceKey != _state.value.instanceKey ||
                _state.value.section != MediaSection.MissingPosters
            ) {
                return@launch
            }
            // A partial batch reports only its failures (including the first diagnostic); the success
            // count is reserved for a fully successful metadata/delete operation, matching iOS.
            val message = if (successMessageRes == null) {
                outcome.failureMessage(context)
            } else {
                outcome.completionMessage(context, successMessageRes)
            }
            if (message != null) {
                _state.update { it.copy(messageRes = null, messageText = message) }
            }
            onSucceeded(outcome.succeeded)
            if (instanceKey != _state.value.instanceKey ||
                _state.value.section != MediaSection.MissingPosters
            ) {
                return@launch
            }
            val mappedIds = targets.map { it.stableId }.toSet()
            val failedDtoIds = outcome.failed.toSet()
            val visibleIds = _state.value.books.map { StableIds.book(it.id) }.toSet()
            val failedStableIds = targets.filter { it.dtoId in failedDtoIds && it.stableId in visibleIds }
                .map { it.stableId }
            val retainedIds = ((selectedIds - mappedIds) + failedStableIds).filter { it in visibleIds }.toSet()
            onComplete(retainedIds)
            // Resetting to page one after a partial failure could remove every retry row from the
            // loaded window. Keep these rows until a fully successful retry, then reload normally.
            if (retainedIds.isEmpty() && _state.value.canAdministerOnline) reload()
        }
        return true
    }

    /** Loads picker candidates without making the media query wait for an unrelated list endpoint. */
    fun refreshReadLists() {
        if (!_state.value.canAdministerOnline) return
        val generation = capabilityGeneration
        viewModelScope.launch {
            val dtos = runCatching { listRepository.readLists() }.getOrNull() ?: return@launch
            if (!isCapabilityCurrent(generation)) return@launch
            val entries = dtos.map { it.toListEntry() }
            val members = entries.zip(dtos).associate { (entry, dto) -> entry.id to dto.bookIds.toSet() }
            _state.update { it.copy(readLists = entries, readListMembers = members) }
        }
    }

    fun listsAlreadyContaining(selectedIds: Set<Int>): Set<Int> {
        val selectedDtoIds = targetsFor(selectedIds).map { it.dtoId }.toSet()
        if (selectedDtoIds.isEmpty()) return emptySet()
        return _state.value.readListMembers.filterValues { it.containsAll(selectedDtoIds) }.keys
    }

    /** Adds in loaded/display order; a failed all-or-nothing list write leaves the whole selection intact. */
    fun addSelectedBooksToReadList(
        entry: ListEntry,
        selectedIds: Set<Int>,
        onComplete: (Boolean) -> Unit,
    ): Boolean {
        if (!canStartBatch(selectedIds)) return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        val targets = targetsFor(selectedIds)
        if (targets.isEmpty()) return false
        val instanceKey = _state.value.instanceKey
        viewModelScope.launch {
            val outcome = batchController.run(listOf(readListDtoId)) {
                if (!actionRepository.addBooksToReadList(readListDtoId, targets.map { it.dtoId })) {
                    throw IllegalStateException("Read list membership update failed")
                }
            }
            val ok = outcome.failed.isEmpty()
            if (instanceKey != _state.value.instanceKey || _state.value.section != MediaSection.MissingPosters) {
                return@launch
            }
            if (!ok) _state.update { it.copy(messageRes = R.string.server_admin_action_failed) }
            onComplete(ok)
            if (ok) refreshReadLists()
        }
        return true
    }

    /** Creates a list with the selected DTO ids directly, preserving their display order. */
    fun createReadListEntry(
        name: String,
        summary: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) {
        val selectedIds = selection.bookIds.toSet()
        if (!canStartBatch(selectedIds)) {
            onDone(null)
            return
        }
        val targets = targetsFor(selectedIds)
        if (targets.isEmpty()) {
            onDone(null)
            return
        }
        val generation = capabilityGeneration
        viewModelScope.launch {
            val dto = listRepository.createReadList(
                name = name,
                summary = summary,
                ordered = ordered,
                bookDtoIds = targets.map { it.dtoId },
            )
            if (!isCapabilityCurrent(generation) || _state.value.section != MediaSection.MissingPosters) {
                onDone(null)
                return@launch
            }
            val entry = dto?.toListEntry()
            if (dto != null && entry != null) {
                _state.update { current ->
                    current.copy(
                        readLists = current.readLists.filterNot { it.id == entry.id } + entry,
                        readListMembers = current.readListMembers + (entry.id to dto.bookIds.toSet()),
                    )
                }
            }
            onDone(entry)
        }
    }

    fun consumeMessage() {
        if (_state.value.messageRes == null && _state.value.messageText == null) return
        _state.update { it.copy(messageRes = null, messageText = null) }
    }

    /** Reloads the current section after a mutation (filters and paging restart from the first page). */
    private fun reload() {
        page = 0
        loaded = false
        load(reset = true)
    }

    private companion object {
        const val DUPLICATE_PAGE_SIZE = 50
        const val HASH_PAGE_SIZE = 10
    }
}
