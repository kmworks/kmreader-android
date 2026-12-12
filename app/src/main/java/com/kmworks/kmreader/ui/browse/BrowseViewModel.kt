package com.kmworks.kmreader.ui.browse

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.api.model.LibraryDto
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.data.LibraryRepository
import com.kmworks.kmreader.core.data.ListRepository
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.data.CatalogCache
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ThumbnailCache
import com.kmworks.kmreader.core.data.ImageCacheStore
import com.kmworks.kmreader.core.data.SearchRepository
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.server.ServerAdminRepository
import com.kmworks.kmreader.core.data.libraryChanges
import com.kmworks.kmreader.core.data.PatchOutcome
import com.kmworks.kmreader.core.data.observeChanges
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.settings.AppSettingsStore
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.defaultSearchOptions
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.SampleData
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.resolveLibraryScopeIds
import com.kmworks.kmreader.ui.detail.toBookDetailMeta
import com.kmworks.kmreader.ui.detail.toEditValues
import com.kmworks.kmreader.ui.detail.toUpdateDto
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Search scope chips of the browse tab. */
enum class SearchScope(@param:StringRes val labelRes: Int) {
    All(R.string.common_all),
    Series(R.string.common_series),
    Books(R.string.browse_scope_books),
    Collections(R.string.browse_scope_collections),
    ReadLists(R.string.browse_scope_readlists),
}

/** Browse (search) tab state; series/books/readLists/collections are accumulated result pages. */
data class BrowseUiState(
    val hasSession: Boolean = false,
    /** On My Device: collections and read lists are server objects, so their scopes are not offered. */
    val isLocal: Boolean = false,
    /** Server role behind the shared card-menu capability set. */
    val isAdmin: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val libraries: List<LibraryDto> = emptyList(),
    val series: List<Series> = emptyList(),
    val books: List<Book> = emptyList(),
    val readLists: List<SampleData.ListEntry> = emptyList(),
    val collections: List<SampleData.ListEntry> = emptyList(),
    val seriesHasMore: Boolean = false,
    val booksHasMore: Boolean = false,
    val readListsHasMore: Boolean = false,
    val collectionsHasMore: Boolean = false,
    /** Server-side totals of the current query, shown next to the grouped section titles (null = unknown). */
    val seriesTotal: Long? = null,
    val booksTotal: Long? = null,
    val readListsTotal: Long? = null,
    val collectionsTotal: Long? = null,
    /** Whether the current scope has another page (for bottom-of-list detection). */
    val hasMore: Boolean = false,
    /** Library scope (pinned/all/library:{id}; mirrors iOS LibraryBrowseScope, persisted per server, defaults to all). */
    val libraryScope: String = AppSettingsStore.SCOPE_ALL,
    /** Pinned library ids (resolved into a libraryIds filter for the pinned scope). */
    val pinnedIds: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = series.isEmpty() && books.isEmpty() && readLists.isEmpty() && collections.isEmpty()
}

private data class SearchRequest(
    val query: String,
    val scope: SearchScope,
    val libraryIds: List<String>?,
    val hasSession: Boolean,
    /**
     * Which instance the results belong to. The request must carry it: `hasSession` alone is unchanged by a
     * switch (both instances are signed in), so `distinctUntilChanged` below would keep the previous
     * instance's hits on screen — local series after leaving On My Device, for instance.
     */
    val instanceKey: String? = null,
    /**
     * Search filters (session-scoped, not persisted; mirrors the search tab's own browseOptions on
     * iOS). Series and books keep separate sets like the library tabs do: the series set carries the
     * publisher/genre/series-status dimensions a book query cannot express, and each group sorts by
     * its own vocabulary.
     */
    val seriesOptions: BrowseOptions = defaultSearchOptions(BrowseContentType.Series),
    val booksOptions: BrowseOptions = defaultSearchOptions(BrowseContentType.Books),
) {
    /**
     * Filters only apply in the dedicated scopes: the mixed All scope, and the collections/read lists
     * scopes whose endpoints take no filter conditions, run unfiltered. Keeping the nullable shape means
     * a disabled filter chip can never leak a condition into a query.
     */
    val seriesFilters: BrowseOptions? get() = seriesOptions.takeIf { scope == SearchScope.Series }
    val bookFilters: BrowseOptions? get() = booksOptions.takeIf { scope == SearchScope.Books }
}

/** Search state: 300ms debounce, per-scope fan-out, paged results with bottom load-more. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class BrowseViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val searchRepository: SearchRepository,
    private val libraryRepository: LibraryRepository,
    private val listRepository: ListRepository,
    private val actionRepository: ActionRepository,
    private val appSettings: AppSettingsStore,
    private val sessionManager: SessionManager,
    private val contentChangeBus: ContentChangeBus,
    private val serverAdminRepository: ServerAdminRepository,
    private val detailRepository: DetailRepository,
    private val downloadRepository: DownloadRepository,
    private val thumbnailCache: ThumbnailCache,
    private val catalogCache: CatalogCache,
    private val imageCacheStore: ImageCacheStore,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val scope = MutableStateFlow(SearchScope.All)
    private val seriesBrowseOptions = MutableStateFlow(defaultSearchOptions(BrowseContentType.Series))
    private val booksBrowseOptions = MutableStateFlow(defaultSearchOptions(BrowseContentType.Books))

    private val _state = MutableStateFlow(BrowseUiState())
    val state = _state.asStateFlow()

    private var currentRequest: SearchRequest? = null
    private var loadingMore = false
    private var seriesPage = 0
    private var booksPage = 0
    private var readListsPage = 0
    private var collectionsPage = 0

    /**
     * The effective query each kind's visible list was fetched with (keyed by the dedicated scope of
     * that kind). A scope switch that reproduces the same query keeps the accumulated pages instead
     * of refetching from page 0 — e.g. All -> Series with untouched filters, and back.
     */
    private val kindSignatures = mutableMapOf<SearchScope, String>()

    init {
        // The shared card-menu capability set reads the same role every other tab does.
        viewModelScope.launch {
            serverAdminRepository.adminStatus.collect { admin -> _state.update { it.copy(isAdmin = admin) } }
        }
        // library list for the scope menu (on failure fall back to an empty list, no error state)
        viewModelScope.launch {
            // `contentSession`: `LibraryRepository.libraries()` answers with an empty list while a server's client
            // is still being built, and this collector never ran again once it arrived — the scope menu stayed
            // empty after leaving On My Device.
            sessionManager.contentSession.collectLatest { session ->
                if (!session.isSignedIn) {
                    _state.update {
                        it.copy(hasSession = false, isLocal = false, libraries = emptyList())
                    }
                } else {
                    val libraries = try {
                        libraryRepository.libraries()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                    _state.update {
                        it.copy(
                            hasSession = true,
                            isLocal = session is ActiveSession.Local,
                            libraries = libraries,
                        )
                    }
                }
            }
        }
        // A library was added, renamed or removed elsewhere: the scope menu shows the names, so re-read.
        viewModelScope.launch {
            contentChangeBus.libraryChanges().collect {
                val libraries = runCatching { libraryRepository.libraries() }.getOrDefault(emptyList())
                _state.update { it.copy(libraries = libraries) }
            }
        }
        // debounced search pipeline (library scope persisted as searchBrowseScope per server, default all)
        viewModelScope.launch {
            combine(
                combine(
                    query.debounce(300),
                    scope,
                    appSettings.searchBrowseScope,
                    appSettings.pinnedLibraryIds,
                    // `contentSession`: querying this repository while the client of a freshly chosen server
                    // is still being built answers with nothing, and `distinctUntilChanged` would then keep
                    // that empty (or the previous instance's) answer until the query text changed.
                    sessionManager.contentSession,
                ) { q, s, libraryScope, pinned, session ->
                    SearchRequest(
                        query = q.trim(),
                        scope = s,
                        libraryIds = resolveLibraryScopeIds(libraryScope, pinned),
                        hasSession = session.isSignedIn,
                        instanceKey = session.cacheNamespace,
                    )
                },
                seriesBrowseOptions,
                booksBrowseOptions,
            ) { request, seriesOptions, booksOptions ->
                request.copy(seriesOptions = seriesOptions, booksOptions = booksOptions)
            }
                .distinctUntilChanged()
                .collectLatest { request -> performSearch(request) }
        }
        // The search filter is session state, not a persisted setting: it must not follow the user to another
        // server, where its authors/tags/library ids (and the read-status semantics under a different account)
        // would silently narrow the result set. Drop both sets whenever the session's instance changes.
        viewModelScope.launch {
            sessionManager.activeSession
                .map { it.cacheNamespace }
                .distinctUntilChanged()
                .collect {
                    seriesBrowseOptions.value = defaultSearchOptions(BrowseContentType.Series)
                    booksBrowseOptions.value = defaultSearchOptions(BrowseContentType.Books)
                }
        }
        // Card-menu writes (analyze, refresh, edit, delete) are announced by ActionRepository; the
        // search results are a live query, so one debounced re-query shows their effect everywhere.
        viewModelScope.launch {
            contentChangeBus.observeChanges(
                patch = { PatchOutcome.Declined },
                reload = { refreshSearch() },
            )
        }
        // sync library scope / pinned ids into UI state (for the scope menu and the pin-editing sheet)
        viewModelScope.launch {
            combine(
                appSettings.searchBrowseScope,
                appSettings.pinnedLibraryIds,
            ) { s, p -> s to p }
                .collect { (s, p) ->
                    _state.update { it.copy(libraryScope = s, pinnedIds = p) }
                }
        }
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onScopeChange(value: SearchScope) {
        scope.value = value
    }

    /** Filters per content type. They are reset by [resetBrowseOptions] when this Search surface is disposed. */
    val seriesBrowseOptionsFlow = seriesBrowseOptions.asStateFlow()
    val booksBrowseOptionsFlow = booksBrowseOptions.asStateFlow()

    fun setBrowseOptions(contentType: BrowseContentType, options: BrowseOptions) {
        when (contentType) {
            BrowseContentType.Series -> seriesBrowseOptions.value = options
            BrowseContentType.Books -> booksBrowseOptions.value = options
        }
    }

    /** Leaving Search discards per-tab filters; scope and query remain independent user state. */
    fun resetBrowseOptions() {
        seriesBrowseOptions.value = defaultSearchOptions(BrowseContentType.Series)
        booksBrowseOptions.value = defaultSearchOptions(BrowseContentType.Books)
    }

    /** Collections and read lists the add-to-list picker offers, loaded once per session. */
    private val _listTargets = MutableStateFlow<Pair<List<SampleData.ListEntry>, List<SampleData.ListEntry>>?>(null)
    val listTargets = _listTargets.asStateFlow()

    fun ensureListTargets() {
        if (_listTargets.value != null) return
        viewModelScope.launch {
            _listTargets.value =
                listRepository.collections().map { it.toListEntry() } to listRepository.readLists().map { it.toListEntry() }
        }
    }

    fun markSeriesRead(series: Series, read: Boolean) {
        val dtoId = DetailIdRegistry.seriesDtoId(series.id) ?: return
        viewModelScope.launch {
            if (read) actionRepository.markSeriesRead(dtoId) else actionRepository.markSeriesUnread(dtoId)
        }
    }

    fun markBookRead(book: Book, read: Boolean) {
        val dtoId = DetailIdRegistry.bookDtoId(book.id) ?: return
        viewModelScope.launch {
            if (read) actionRepository.markBookRead(dtoId) else actionRepository.markBookUnread(dtoId)
        }
    }

    // Card-menu actions: the same set the dashboard, library and detail pages expose. Which of them
    // are offered is decided once by CardMenuCapabilities, not per tab.
    private fun onSeries(series: Series, action: suspend (String) -> Unit) {
        val dtoId = DetailIdRegistry.seriesDtoId(series.id) ?: return
        viewModelScope.launch { action(dtoId) }
    }

    private fun onBook(book: Book, action: suspend (String) -> Unit) {
        val dtoId = DetailIdRegistry.bookDtoId(book.id) ?: return
        viewModelScope.launch { action(dtoId) }
    }

    fun analyzeSeries(series: Series) = onSeries(series) { actionRepository.analyzeSeries(it) }

    fun refreshSeriesMetadata(series: Series) = onSeries(series) { actionRepository.refreshSeriesMetadata(it) }

    fun analyzeBook(book: Book) = onBook(book) { actionRepository.analyzeBook(it) }

    fun refreshBookMetadata(book: Book) = onBook(book) { actionRepository.refreshBookMetadata(it) }

    fun downloadBook(book: Book) {
        val dtoId = DetailIdRegistry.bookDtoId(book.id) ?: return
        downloadRepository.enqueueBook(
            bookDtoId = dtoId,
            title = book.title,
            pageCount = book.pageCount,
            mediaType = book.mediaType,
            epubDivinaCompatible = book.epubDivinaCompatible,
            seriesDtoId = book.seriesDtoId,
        )
    }

    fun downloadSeries(series: Series) {
        val dtoId = DetailIdRegistry.seriesDtoId(series.id) ?: return
        viewModelScope.launch {
            val books = detailRepository.seriesBooks(dtoId)
            books.forEach { book ->
                downloadRepository.enqueueBook(
                    book.id,
                    book.metadata.title.ifBlank { book.name },
                    book.media.pagesCount,
                    mediaType = book.media.mediaType,
                    epubDivinaCompatible = book.media.epubDivinaCompatible,
                    libraryId = book.libraryId,
                    seriesDtoId = dtoId,
                    seriesBookCount = books.size,
                )
            }
        }
    }

    /** Clear the cached cover; the next display re-fetches it. */
    fun refreshCover(stableId: Int): Boolean = thumbnailCache.refresh(stableId)

    fun readListWebUrl(entry: SampleData.ListEntry): String? {
        val base = sessionManager.clients.value?.baseUrl ?: return null
        val dtoId = DetailIdRegistry.readListDtoId(entry.id) ?: return null
        return "$base/readlist/$dtoId"
    }

    fun seriesWebUrl(series: Series): String? {
        val base = sessionManager.clients.value?.baseUrl ?: return null
        val dtoId = DetailIdRegistry.seriesDtoId(series.id) ?: return null
        return "$base/series/$dtoId"
    }

    fun bookWebUrl(book: Book): String? {
        val base = sessionManager.clients.value?.baseUrl ?: return null
        val dtoId = DetailIdRegistry.bookDtoId(book.id) ?: return null
        return "$base/book/$dtoId"
    }

    /** Metadata baseline for editing a series from a card (full values plus locks). */
    suspend fun seriesEditValues(stableId: Int): com.kmworks.kmreader.ui.detail.SeriesEditValues? =
        DetailIdRegistry.seriesDtoId(stableId)?.let { dtoId ->
            detailRepository.seriesDetail(dtoId)?.metadata?.toEditValues()
        }

    /** Metadata baseline for editing a book from a card (grid cards carry card fields only). */
    suspend fun bookMetadata(stableId: Int): com.kmworks.kmreader.data.BookDetailMeta? =
        DetailIdRegistry.bookDtoId(stableId)?.let { dtoId ->
            detailRepository.bookDetail(dtoId)?.toBookDetailMeta()
        }

    fun saveSeriesMetadata(stableId: Int, body: kotlinx.serialization.json.JsonObject?, onDone: (Boolean) -> Unit) {
        if (body == null) return onDone(true)
        val dtoId = DetailIdRegistry.seriesDtoId(stableId) ?: return onDone(false)
        viewModelScope.launch { onDone(actionRepository.updateSeriesMetadata(dtoId, body)) }
    }

    fun deleteSeries(series: Series, onDone: (Boolean) -> Unit) = onSeries(series) { dtoId ->
        val ok = actionRepository.deleteSeries(dtoId)
        if (ok) catalogCache.deleteSeries(dtoId)
        onDone(ok)
    }

    fun deleteBook(book: Book, onDone: (Boolean) -> Unit) = onBook(book) { dtoId ->
        imageCacheStore.clearBookPages(dtoId)
        val ok = actionRepository.deleteBook(dtoId)
        if (ok) catalogCache.deleteBook(dtoId)
        onDone(ok)
    }

    fun saveBookMetadata(stableId: Int, baseTitle: String, draft: com.kmworks.kmreader.ui.detail.BookMetadataDraft, onDone: (Boolean) -> Unit) {
        val dtoId = DetailIdRegistry.bookDtoId(stableId) ?: return onDone(false)
        val original = draft.baseline ?: return onDone(false)
        val body = draft.toUpdateDto(baseTitle, original) ?: return onDone(true)
        viewModelScope.launch { onDone(actionRepository.updateBookMetadata(dtoId, body)) }
    }

    /** Add a series to a collection, or a book to a read list, from a search result's menu. */
    fun addToList(entry: SampleData.ListEntry, series: Series?, book: Book?, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = when {
                series != null -> {
                    val collectionDtoId = DetailIdRegistry.collectionDtoId(entry.id)
                    val seriesDtoId = DetailIdRegistry.seriesDtoId(series.id)
                    collectionDtoId != null && seriesDtoId != null &&
                        actionRepository.addSeriesToCollection(collectionDtoId, listOf(seriesDtoId))
                }
                book != null -> {
                    val readListDtoId = DetailIdRegistry.readListDtoId(entry.id)
                    val bookDtoId = DetailIdRegistry.bookDtoId(book.id)
                    readListDtoId != null && bookDtoId != null &&
                        actionRepository.addBookToReadList(readListDtoId, bookDtoId)
                }
                else -> false
            }
            onDone(ok)
        }
    }

    /** Komga read lists hold books, so adding a series adds all of its books in one request. */
    fun addSeriesToReadList(entry: SampleData.ListEntry, series: Series) {
        val seriesDtoId = DetailIdRegistry.seriesDtoId(series.id) ?: return
        val readListDtoId = DetailIdRegistry.readListDtoId(entry.id) ?: return
        viewModelScope.launch {
            val bookIds = detailRepository.seriesBooks(seriesDtoId).map { it.id }
            if (bookIds.isNotEmpty()) actionRepository.addBooksToReadList(readListDtoId, bookIds)
        }
    }

    /**
     * Re-run the current query after content changed elsewhere. [performSearch] normally keeps the pages a kind
     * already loaded when the query signature is unchanged; that reuse makes sense for a scope switch that lands
     * on the same query, but it turns a refresh into a no-op. Force every in-scope kind back to page 0 here.
     */
    private fun refreshSearch() {
        val request = currentRequest ?: return
        viewModelScope.launch { performSearch(request, force = true) }
    }

    /** Pin/unpin a collection or read list straight from a search result's long-press menu. */
    fun togglePinned(scope: SearchScope, entry: SampleData.ListEntry) {
        viewModelScope.launch {
            when (scope) {
                SearchScope.Collections -> DetailIdRegistry.collectionDtoId(entry.id)?.let { dtoId ->
                    val current = appSettings.pinnedCollectionIds.first()
                    appSettings.setPinnedCollectionIds(if (dtoId in current) current - dtoId else current + dtoId)
                }
                SearchScope.ReadLists -> DetailIdRegistry.readListDtoId(entry.id)?.let { dtoId ->
                    val current = appSettings.pinnedReadListIds.first()
                    appSettings.setPinnedReadListIds(if (dtoId in current) current - dtoId else current + dtoId)
                }
                else -> Unit
            }
            // The pin lives in the per-instance settings, not on the server: repaint it in place.
            _state.update { st ->
                when (scope) {
                    SearchScope.Collections -> st.copy(collections = st.collections.map {
                        if (it.id == entry.id) it.copy(pinned = !it.pinned) else it
                    })
                    SearchScope.ReadLists -> st.copy(readLists = st.readLists.map {
                        if (it.id == entry.id) it.copy(pinned = !it.pinned) else it
                    })
                    else -> st
                }
            }
        }
    }

    fun saveCollection(entry: SampleData.ListEntry, name: String, ordered: Boolean, onDone: (Boolean) -> Unit) {
        val dtoId = DetailIdRegistry.collectionDtoId(entry.id) ?: return onDone(false)
        viewModelScope.launch {
            val ok = listRepository.updateCollection(dtoId, name, ordered)
            if (ok) refreshSearch()
            onDone(ok)
        }
    }

    fun saveReadList(entry: SampleData.ListEntry, name: String, summary: String, ordered: Boolean, onDone: (Boolean) -> Unit) {
        val dtoId = DetailIdRegistry.readListDtoId(entry.id) ?: return onDone(false)
        viewModelScope.launch {
            val ok = listRepository.updateReadList(dtoId, name, summary, ordered)
            if (ok) refreshSearch()
            onDone(ok)
        }
    }

    fun deleteCollection(entry: SampleData.ListEntry, onDone: (Boolean) -> Unit) {
        val dtoId = DetailIdRegistry.collectionDtoId(entry.id) ?: return onDone(false)
        viewModelScope.launch {
            val ok = listRepository.deleteCollection(dtoId)
            if (ok) refreshSearch()
            onDone(ok)
        }
    }

    fun deleteReadList(entry: SampleData.ListEntry, onDone: (Boolean) -> Unit) {
        val dtoId = DetailIdRegistry.readListDtoId(entry.id) ?: return onDone(false)
        viewModelScope.launch {
            val ok = listRepository.deleteReadList(dtoId)
            if (ok) refreshSearch()
            onDone(ok)
        }
    }

    /** Library scope switch (pinned/all/library:{id}, persisted; mirrors iOS @AppStorage("searchBrowseScope")). */
    fun onLibraryScopeChange(scope: String) {
        viewModelScope.launch { appSettings.setSearchBrowseScope(scope) }
    }

    /** Replace the pinned id set (saved from the pin-editing sheet). */
    fun setPinnedLibraries(ids: Set<String>) {
        viewModelScope.launch { appSettings.setPinnedLibraryIds(ids) }
    }

    /** Load the next page of the current scope on bottom reach (concurrency guard + early return when no more). */
    fun loadMore() {
        val request = currentRequest ?: return
        if (loadingMore || !_state.value.hasMore) return
        loadingMore = true
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                val state = _state.value
                val nextSeries = if (request.scope != SearchScope.Books && state.seriesHasMore) {
                    seriesPage + 1
                } else {
                    null
                }
                val nextBooks = if (request.scope != SearchScope.Series && state.booksHasMore) {
                    booksPage + 1
                } else {
                    null
                }
                val nextReadLists = if (request.scope == SearchScope.All || request.scope == SearchScope.ReadLists) {
                    if (state.readListsHasMore) readListsPage + 1 else null
                } else {
                    null
                }
                val nextCollections = if (request.scope == SearchScope.All || request.scope == SearchScope.Collections) {
                    if (state.collectionsHasMore) collectionsPage + 1 else null
                } else {
                    null
                }
                coroutineScope {
                    val series = async {
                        nextSeries?.let {
                            searchRepository.searchSeriesPage(
                                request.query,
                                request.libraryIds,
                                request.seriesFilters,
                                it,
                                SERIES_PAGE_SIZE,
                            )
                        }
                    }
                    val books = async {
                        nextBooks?.let {
                            searchRepository.searchBooksPage(
                                request.query,
                                request.libraryIds,
                                request.bookFilters,
                                it,
                                BOOKS_PAGE_SIZE,
                            )
                        }
                    }
                    val readLists = async {
                        nextReadLists?.let {
                            searchRepository.searchReadListsPage(request.query, request.libraryIds, it, LISTS_PAGE_SIZE)
                        }
                    }
                    val collections = async {
                        nextCollections?.let {
                            searchRepository.searchCollectionsPage(request.query, request.libraryIds, it, LISTS_PAGE_SIZE)
                        }
                    }
                    val seriesResult = series.await()
                    val booksResult = books.await()
                    val readListsResult = readLists.await()
                    val collectionsResult = collections.await()
                    // Drop this page if the search criteria changed while the request was in flight,
                    // so stale results are never appended to a new query
                    if (currentRequest != request) return@coroutineScope
                    if (nextSeries != null) seriesPage = nextSeries
                    if (nextBooks != null) booksPage = nextBooks
                    if (nextReadLists != null) readListsPage = nextReadLists
                    if (nextCollections != null) collectionsPage = nextCollections
                    _state.update { st ->
                        val seriesItems = st.series +
                            seriesResult?.items.orEmpty().filterNot { item ->
                                st.series.any { it.id == item.id }
                            }
                        val bookItems = st.books +
                            booksResult?.items.orEmpty().filterNot { item ->
                                st.books.any { it.id == item.id }
                            }
                        val readListItems = st.readLists +
                            readListsResult?.items.orEmpty().filterNot { item ->
                                st.readLists.any { it.id == item.id }
                            }
                        val collectionItems = st.collections +
                            collectionsResult?.items.orEmpty().filterNot { item ->
                                st.collections.any { it.id == item.id }
                            }
                        st.copy(
                            loadingMore = false,
                            series = seriesItems,
                            books = bookItems,
                            readLists = readListItems,
                            collections = collectionItems,
                            seriesHasMore = seriesResult?.hasMore ?: st.seriesHasMore,
                            booksHasMore = booksResult?.hasMore ?: st.booksHasMore,
                            readListsHasMore = readListsResult?.hasMore ?: st.readListsHasMore,
                            collectionsHasMore = collectionsResult?.hasMore ?: st.collectionsHasMore,
                            seriesTotal = seriesResult?.totalElements ?: st.seriesTotal,
                            booksTotal = booksResult?.totalElements ?: st.booksTotal,
                            readListsTotal = readListsResult?.totalElements ?: st.readListsTotal,
                            collectionsTotal = collectionsResult?.totalElements ?: st.collectionsTotal,
                            hasMore = computeHasMore(
                                st.copy(
                                    seriesHasMore = seriesResult?.hasMore ?: st.seriesHasMore,
                                    booksHasMore = booksResult?.hasMore ?: st.booksHasMore,
                                    readListsHasMore = readListsResult?.hasMore ?: st.readListsHasMore,
                                    collectionsHasMore = collectionsResult?.hasMore ?: st.collectionsHasMore,
                                ),
                                request.scope,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loadingMore = false, error = e.message ?: context.getString(R.string.common_load_more_failed))
                }
            } finally {
                loadingMore = false
            }
        }
    }

    // Default options run the same query as no options (library condition + the type's default
    // sort), so they do not distinguish a kind's signature: untouched filters reuse, real filters refetch.
    /**
     * Identity of a kind's visible list: the query, the scope's library ids and its filters — plus the instance,
     * because every one of those can be identical on two instances (both unfiltered, same text). Without it a
     * switch "reproduced the exact query", the kind was reused and the previous instance's hits stayed on screen
     * while the search never ran against the new one.
     */
    private fun seriesKey(request: SearchRequest): String = listOf(
        request.instanceKey,
        request.query,
        request.libraryIds?.joinToString(","),
        request.seriesFilters?.takeIf { it != defaultSearchOptions(BrowseContentType.Series) },
    ).joinToString("|")

    private fun booksKey(request: SearchRequest): String = listOf(
        request.instanceKey,
        request.query,
        request.libraryIds?.joinToString(","),
        request.bookFilters?.takeIf { it != defaultSearchOptions(BrowseContentType.Books) },
    ).joinToString("|")

    private fun listsKey(request: SearchRequest): String =
        listOf(request.instanceKey, request.query, request.libraryIds?.joinToString(",")).joinToString("|")

    private fun resetKind(kind: SearchScope) {
        kindSignatures.remove(kind)
        when (kind) {
            SearchScope.Series -> seriesPage = 0
            SearchScope.Books -> booksPage = 0
            SearchScope.ReadLists -> readListsPage = 0
            SearchScope.Collections -> collectionsPage = 0
            SearchScope.All -> Unit
        }
    }

    /** Load the next page of one result kind (the grouped strips page independently of each other). */
    fun loadMoreKind(kind: SearchScope) {
        if (kind == SearchScope.All) return
        val request = currentRequest ?: return
        if (loadingMore) return
        val state = _state.value
        val hasMore = when (kind) {
            SearchScope.Series -> state.seriesHasMore
            SearchScope.Books -> state.booksHasMore
            SearchScope.ReadLists -> state.readListsHasMore
            SearchScope.Collections -> state.collectionsHasMore
            SearchScope.All -> false
        }
        if (!hasMore) return
        loadingMore = true
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                when (kind) {
                    SearchScope.Series -> {
                        val next = seriesPage + 1
                        val result = searchRepository.searchSeriesPage(
                            request.query, request.libraryIds, request.seriesFilters, next, SERIES_PAGE_SIZE,
                        )
                        if (currentRequest != request) return@launch
                        seriesPage = next
                        _state.update { st ->
                            val items = st.series + result.items.filterNot { item -> st.series.any { it.id == item.id } }
                            st.copy(
                                loadingMore = false,
                                series = items,
                                seriesHasMore = result.hasMore,
                                seriesTotal = result.totalElements ?: st.seriesTotal,
                                hasMore = computeHasMore(st.copy(seriesHasMore = result.hasMore), request.scope),
                            )
                        }
                    }
                    SearchScope.Books -> {
                        val next = booksPage + 1
                        val result = searchRepository.searchBooksPage(
                            request.query, request.libraryIds, request.bookFilters, next, BOOKS_PAGE_SIZE,
                        )
                        if (currentRequest != request) return@launch
                        booksPage = next
                        _state.update { st ->
                            val items = st.books + result.items.filterNot { item -> st.books.any { it.id == item.id } }
                            st.copy(
                                loadingMore = false,
                                books = items,
                                booksHasMore = result.hasMore,
                                booksTotal = result.totalElements ?: st.booksTotal,
                                hasMore = computeHasMore(st.copy(booksHasMore = result.hasMore), request.scope),
                            )
                        }
                    }
                    SearchScope.ReadLists -> {
                        val next = readListsPage + 1
                        val result = searchRepository.searchReadListsPage(
                            request.query, request.libraryIds, next, LISTS_PAGE_SIZE,
                        )
                        if (currentRequest != request) return@launch
                        readListsPage = next
                        _state.update { st ->
                            val items = st.readLists + result.items.filterNot { item -> st.readLists.any { it.id == item.id } }
                            st.copy(
                                loadingMore = false,
                                readLists = items,
                                readListsHasMore = result.hasMore,
                                readListsTotal = result.totalElements ?: st.readListsTotal,
                                hasMore = computeHasMore(st.copy(readListsHasMore = result.hasMore), request.scope),
                            )
                        }
                    }
                    SearchScope.Collections -> {
                        val next = collectionsPage + 1
                        val result = searchRepository.searchCollectionsPage(
                            request.query, request.libraryIds, next, LISTS_PAGE_SIZE,
                        )
                        if (currentRequest != request) return@launch
                        collectionsPage = next
                        _state.update { st ->
                            val items = st.collections + result.items.filterNot { item -> st.collections.any { it.id == item.id } }
                            st.copy(
                                loadingMore = false,
                                collections = items,
                                collectionsHasMore = result.hasMore,
                                collectionsTotal = result.totalElements ?: st.collectionsTotal,
                                hasMore = computeHasMore(st.copy(collectionsHasMore = result.hasMore), request.scope),
                            )
                        }
                    }
                    SearchScope.All -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loadingMore = false, error = e.message ?: context.getString(R.string.common_load_more_failed))
                }
            } finally {
                loadingMore = false
            }
        }
    }

    private suspend fun performSearch(request: SearchRequest, force: Boolean = false) {
        val previousRequest = currentRequest
        currentRequest = request
        // A forced re-read must not reuse anything: the rows behind the signature changed, not the query.
        if (force) kindSignatures.clear()
        // No session or blank query: clear results and let the screen show its empty state (no fake-data fallback)
        if (!request.hasSession || request.query.isBlank()) {
            kindSignatures.clear()
            seriesPage = 0
            booksPage = 0
            readListsPage = 0
            collectionsPage = 0
            _state.update {
                it.copy(
                    loading = false,
                    loadingMore = false,
                    error = null,
                    series = emptyList(),
                    books = emptyList(),
                    readLists = emptyList(),
                    collections = emptyList(),
                    seriesHasMore = false,
                    booksHasMore = false,
                    readListsHasMore = false,
                    collectionsHasMore = false,
                    seriesTotal = null,
                    booksTotal = null,
                    readListsTotal = null,
                    collectionsTotal = null,
                    hasMore = false,
                )
            }
            return
        }

        val wantsSeries = request.scope == SearchScope.All || request.scope == SearchScope.Series
        val wantsBooks = request.scope == SearchScope.All || request.scope == SearchScope.Books
        val wantsReadLists = request.scope == SearchScope.All || request.scope == SearchScope.ReadLists
        val wantsCollections = request.scope == SearchScope.All || request.scope == SearchScope.Collections

        // Another instance owns none of the hits on screen. The reuse keys already refuse to carry them over,
        // but the lists themselves have to go too: a search that fails against the new instance used to leave the
        // previous one's rows and counts under it, with only an error banner to say they were not its own.
        if (previousRequest?.instanceKey != request.instanceKey) {
            kindSignatures.clear()
            seriesPage = 0
            booksPage = 0
            readListsPage = 0
            collectionsPage = 0
            _state.update { st ->
                st.copy(
                    series = emptyList(),
                    books = emptyList(),
                    readLists = emptyList(),
                    collections = emptyList(),
                    seriesHasMore = false,
                    booksHasMore = false,
                    readListsHasMore = false,
                    collectionsHasMore = false,
                    seriesTotal = null,
                    booksTotal = null,
                    readListsTotal = null,
                    collectionsTotal = null,
                    hasMore = false,
                )
            }
        }

        // A kind keeps its accumulated pages when this request reproduces the exact query its
        // visible list was fetched with; anything else goes back to page 0.
        val reuseSeries = wantsSeries && kindSignatures[SearchScope.Series] == seriesKey(request)
        val reuseBooks = wantsBooks && kindSignatures[SearchScope.Books] == booksKey(request)
        val reuseReadLists = wantsReadLists && kindSignatures[SearchScope.ReadLists] == listsKey(request)
        val reuseCollections = wantsCollections && kindSignatures[SearchScope.Collections] == listsKey(request)
        if (!reuseSeries) resetKind(SearchScope.Series)
        if (!reuseBooks) resetKind(SearchScope.Books)
        if (!reuseReadLists) resetKind(SearchScope.ReadLists)
        if (!reuseCollections) resetKind(SearchScope.Collections)
        val fetchSeries = wantsSeries && !reuseSeries
        val fetchBooks = wantsBooks && !reuseBooks
        val fetchReadLists = wantsReadLists && !reuseReadLists
        val fetchCollections = wantsCollections && !reuseCollections

        if (!fetchSeries && !fetchBooks && !fetchReadLists && !fetchCollections) {
            // Every in-scope kind is reused: only out-of-scope leftovers need clearing.
            _state.update { st ->
                val updated = st.copy(
                    loading = false,
                    loadingMore = false,
                    error = null,
                    series = if (wantsSeries) st.series else emptyList(),
                    books = if (wantsBooks) st.books else emptyList(),
                    readLists = if (wantsReadLists) st.readLists else emptyList(),
                    collections = if (wantsCollections) st.collections else emptyList(),
                    seriesHasMore = if (wantsSeries) st.seriesHasMore else false,
                    booksHasMore = if (wantsBooks) st.booksHasMore else false,
                    readListsHasMore = if (wantsReadLists) st.readListsHasMore else false,
                    collectionsHasMore = if (wantsCollections) st.collectionsHasMore else false,
                )
                updated.copy(hasMore = computeHasMore(updated, request.scope))
            }
            return
        }

        _state.update { it.copy(loading = true, error = null) }
        try {
            val seriesResult = coroutineScope {
                val series = async {
                    if (fetchSeries) {
                        searchRepository.searchSeriesPage(
                            request.query,
                            request.libraryIds,
                            request.seriesFilters,
                            page = 0,
                            size = SERIES_PAGE_SIZE,
                        )
                    } else {
                        null
                    }
                }
                val books = async {
                    if (fetchBooks) {
                        searchRepository.searchBooksPage(
                            request.query,
                            request.libraryIds,
                            request.bookFilters,
                            page = 0,
                            size = BOOKS_PAGE_SIZE,
                        )
                    } else {
                        null
                    }
                }
                val readLists = async {
                    if (fetchReadLists) {
                        searchRepository.searchReadListsPage(
                            request.query,
                            request.libraryIds,
                            page = 0,
                            size = LISTS_PAGE_SIZE,
                        )
                    } else {
                        null
                    }
                }
                val collections = async {
                    if (fetchCollections) {
                        searchRepository.searchCollectionsPage(
                            request.query,
                            request.libraryIds,
                            page = 0,
                            size = LISTS_PAGE_SIZE,
                        )
                    } else {
                        null
                    }
                }
                SearchResults(
                    series = series.await(),
                    books = books.await(),
                    readLists = readLists.await(),
                    collections = collections.await(),
                )
            }
            if (fetchSeries) kindSignatures[SearchScope.Series] = seriesKey(request)
            if (fetchBooks) kindSignatures[SearchScope.Books] = booksKey(request)
            if (fetchReadLists) kindSignatures[SearchScope.ReadLists] = listsKey(request)
            if (fetchCollections) kindSignatures[SearchScope.Collections] = listsKey(request)
            _state.update { st ->
                val updated = st.copy(
                    loading = false,
                    loadingMore = false,
                    series = if (fetchSeries) seriesResult.series?.items.orEmpty() else if (wantsSeries) st.series else emptyList(),
                    books = if (fetchBooks) seriesResult.books?.items.orEmpty() else if (wantsBooks) st.books else emptyList(),
                    readLists = if (fetchReadLists) seriesResult.readLists?.items.orEmpty() else if (wantsReadLists) st.readLists else emptyList(),
                    collections = if (fetchCollections) seriesResult.collections?.items.orEmpty() else if (wantsCollections) st.collections else emptyList(),
                    seriesHasMore = if (fetchSeries) seriesResult.series?.hasMore ?: false else if (wantsSeries) st.seriesHasMore else false,
                    booksHasMore = if (fetchBooks) seriesResult.books?.hasMore ?: false else if (wantsBooks) st.booksHasMore else false,
                    readListsHasMore = if (fetchReadLists) seriesResult.readLists?.hasMore ?: false else if (wantsReadLists) st.readListsHasMore else false,
                    collectionsHasMore = if (fetchCollections) seriesResult.collections?.hasMore ?: false else if (wantsCollections) st.collectionsHasMore else false,
                    seriesTotal = if (fetchSeries) seriesResult.series?.totalElements else if (wantsSeries) st.seriesTotal else null,
                    booksTotal = if (fetchBooks) seriesResult.books?.totalElements else if (wantsBooks) st.booksTotal else null,
                    readListsTotal = if (fetchReadLists) seriesResult.readLists?.totalElements else if (wantsReadLists) st.readListsTotal else null,
                    collectionsTotal = if (fetchCollections) seriesResult.collections?.totalElements else if (wantsCollections) st.collectionsTotal else null,
                )
                updated.copy(hasMore = computeHasMore(updated, request.scope))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.message ?: context.getString(R.string.browse_search_failed)) }
        }
    }

    private fun computeHasMore(state: BrowseUiState, searchScope: SearchScope): Boolean = when (searchScope) {
        SearchScope.All -> state.seriesHasMore || state.booksHasMore ||
            state.readListsHasMore || state.collectionsHasMore
        SearchScope.Series -> state.seriesHasMore
        SearchScope.Books -> state.booksHasMore
        SearchScope.ReadLists -> state.readListsHasMore
        SearchScope.Collections -> state.collectionsHasMore
    }

    private data class SearchResults(
        val series: com.kmworks.kmreader.core.data.Paged<Series>?,
        val books: com.kmworks.kmreader.core.data.Paged<Book>?,
        val readLists: com.kmworks.kmreader.core.data.Paged<SampleData.ListEntry>?,
        val collections: com.kmworks.kmreader.core.data.Paged<SampleData.ListEntry>?,
    )

    private companion object {
        /** Uniform 50 items per page, matching the infinite-scroll policy of every list. */
        const val SERIES_PAGE_SIZE = 50
        const val BOOKS_PAGE_SIZE = 50
        const val LISTS_PAGE_SIZE = 50
    }
}
