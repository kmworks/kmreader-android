package com.kmworks.kmreader.ui.detail

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.ReadProgressDto
import com.kmworks.kmreader.core.data.ActionRepository
import com.kmworks.kmreader.core.data.CatalogCache
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.lists.newReadListEntry
import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.DetailRepository
import com.kmworks.kmreader.core.data.ImageCacheStore
import com.kmworks.kmreader.core.data.ListRepository
import com.kmworks.kmreader.core.data.PatchOutcome
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.awaitBody
import com.kmworks.kmreader.core.data.hueFor
import com.kmworks.kmreader.core.data.observeChanges
import com.kmworks.kmreader.core.data.toCreator
import com.kmworks.kmreader.core.data.toListEntry
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.reading.OfflineProgressResolver
import com.kmworks.kmreader.core.reading.OfflineProgressStore
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BookDetailMeta
import com.kmworks.kmreader.data.BookMetadataLocks
import com.kmworks.kmreader.data.NotableEntity
import com.kmworks.kmreader.data.SampleData.ListEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Book/one-shot detail state; the UI falls back to sample data when book/meta is null. */
data class BookDetailUiState(
    val hasSession: Boolean = false,
    /** On My Device: the file already is the book, so there is nothing to download and no web page to share. */
    val isLocal: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val book: Book? = null,
    val meta: BookDetailMeta? = null,
    val thumbnail: String? = null,
    /** Cover saved with this book's download; used when the server thumbnail cannot load (offline/other server). */
    val localCoverFile: File? = null,
    /**
     * Read fraction folded from the durable progress store, for a page that has no DTO to paint at all
     * (offline, and no metadata snapshot yet). The screen applies it to the entry it navigated with.
     */
    val offlineProgress: Float? = null,
    /** Owning read lists (real data; mapped by Mappers.toListEntry, taps bubble up via
     *  onOpenReadList). */
    val readLists: List<ListEntry> = emptyList(),
    /** One-shot series collections; ordinary book details only expose read-list membership. */
    val oneshotCollections: List<ListEntry> = emptyList(),
    /** Whether the current account is an admin (gates the edit/analyze/refresh/delete menus,
     *  mirrors iOS current.isAdmin). */
    val isAdmin: Boolean = false,
    /** Series-side initial values of the oneshot combined editing (straight from the DTO; null
     *  when not oneshot or without a session). */
    val oneshotEditable: SeriesEditValues? = null,
    /** Age rating of the owning series (the rating lives on the series metadata; only a one-shot
     *  detail shows it, mirrors iOS OneShotDetailContentView). */
    val seriesAgeRating: Int? = null,
)

/** Book detail data: resolves the DTO id from the registry, fetches the single book (with
 *  readProgress and media info). */
@HiltViewModel
class BookDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionManager: SessionManager,
    private val detailRepository: DetailRepository,
    private val actionRepository: ActionRepository,
    private val listRepository: ListRepository,
    private val downloadRepository: DownloadRepository,
    private val configStore: ServerConfigStore,
    private val imageCacheStore: ImageCacheStore,
    private val catalogCache: CatalogCache,
    private val contentChangeBus: ContentChangeBus,
    private val progressStore: OfflineProgressStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BookDetailUiState())
    val uiState: StateFlow<BookDetailUiState> = _uiState.asStateFlow()

    private val _readLists = MutableStateFlow<List<ListEntry>?>(null)
    val readLists: StateFlow<List<ListEntry>?> = _readLists.asStateFlow()

    private val _downloaded = MutableStateFlow<Boolean?>(null)

    /** Whether this book is fully downloaded locally (null = unknown/no mapping). */
    val downloaded: StateFlow<Boolean?> = _downloaded.asStateFlow()

    private var loadedId: Int? = null
    /** Entry the current state content belongs to (content resets when the entry changes, and is
     *  kept on a force refresh of the same entry). */
    private var contentId: Int? = null
    private var loadJob: kotlinx.coroutines.Job? = null
    /** DTO id of the series owning the oneshot book (for combined-edit saving; null when not
     *  oneshot). */
    private var seriesDtoId: String? = null
    private var contentJob: kotlinx.coroutines.Job? = null

    init {
        observeContentChanges()
        // The admin role gates the book card/menu entries; follow the active server so switching servers
        // re-evaluates them instead of keeping the previous server's answer.
        viewModelScope.launch {
            var instanceKey: String? = null
            var primed = false
            sessionManager.clients.collect { clients ->
                val key = clients?.cacheNamespace
                val changed = primed && key != instanceKey
                primed = true
                instanceKey = key
                if (!changed || clients == null) return@collect
                _uiState.update { it.copy(isAdmin = resolveIsAdmin(clients)) }
            }
        }
    }

    /**
     * Writes issued here or on another screen, and server-side changes forwarded from SSE. This page shows a
     * single book, so only that book's read state and flushed progress are patched in place; a server-side change
     * to it (ids without values) re-reads that one row, and any other entity's change is ignored.
     */
    private fun observeContentChanges() {
        contentJob = viewModelScope.launch {
            contentChangeBus.observeChanges(
                patch = { patchContentChange(it) },
                reload = { change ->
                    if (change is ContentChange.Books || change is ContentChange.Unknown) reloadDetail()
                },
            )
        }
    }

    private fun patchContentChange(change: ContentChange): PatchOutcome {
        if (change.kind == ContentChangeKind.Touched) {
            // Nothing to patch with: fetch the row if this page shows it, ignore it otherwise.
            val stableId = loadedId ?: return PatchOutcome.Patched
            val touches = stableId in detailRepository.stableIdsOf(change)
            return if (touches && change is ContentChange.Books) PatchOutcome.Declined else PatchOutcome.Patched
        }
        return if (patchInPlace(change)) PatchOutcome.Patched else PatchOutcome.Declined
    }

    private fun patchInPlace(change: ContentChange): Boolean {
        val stableId = loadedId ?: return true
        if (stableId !in detailRepository.stableIdsOf(change)) return true
        return when (change.kind) {
            ContentChangeKind.ReadStateChanged -> {
                val read = change.read ?: return true
                _uiState.update {
                    it.copy(
                        book = it.book?.copy(progress = if (read) 1f else null),
                        // A page with no DTO reads its fraction from here, so the row must move too.
                        offlineProgress = if (read) 1f else null,
                    )
                }
                true
            }
            // A reader flushed its page on exit: the book on this page keeps its own fraction.
            ContentChangeKind.ProgressChanged -> {
                val progress = change.progress ?: return true
                _uiState.update {
                    it.copy(book = it.book?.copy(progress = progress), offlineProgress = progress)
                }
                true
            }
            // This book's own deletion closes the page, so there is nothing left to re-read.
            ContentChangeKind.Deleted -> change is ContentChange.Books
            // Renamed or re-analyzed: re-read the detail.
            else -> false
        }
    }

    private fun reloadDetail() {
        val stableId = loadedId ?: return
        loadedId = null
        load(stableId)
    }

    /**
     * The page's own progress: the server sample folded with the durable offline queue/mirror.
     *
     * A downloaded book read offline has no live `readProgress`, so without this the read button kept
     * saying "Start reading" and the status row "Unread" even though the reader had already recorded
     * pages. The mirror also outranks a snapshot taken at download time (see [newerServerSample]).
     */
    private suspend fun BookDto.withOfflineProgress(dtoId: String): Book {
        val namespace = progressNamespace()
        val local = namespace?.let { runCatching { progressStore.state(it, dtoId) }.getOrNull() }
        val resolved = OfflineProgressResolver.resolve(
            server = OfflineProgressResolver.newerServerSample(readProgress, local?.mirror),
            mirror = local?.mirror,
            pending = local?.pending,
        )
        return toUiBook().copy(
            progress = OfflineProgressResolver.displayFraction(resolved, media.pagesCount),
        )
    }

    /** Instance namespace of the progress store; null when a Komga session does not own the app. */
    private fun progressNamespace(): String? =
        (sessionManager.activeSession.value as? ActiveSession.Komga)?.config?.cacheNamespace

    /**
     * Read fraction known locally, resolved *without* a server sample.
     *
     * This is the only progress a page can show when it has no DTO at all: offline, a downloaded book
     * answers `bookDetail` with null, and a download made before metadata snapshots existed has no
     * cached body either. The screen then paints the entry it navigated with, whose progress is always
     * null — so without this the read button said "Start reading" while the reader had pages stored.
     */
    private suspend fun localProgressFraction(dtoId: String): Float? {
        val namespace = progressNamespace() ?: return null
        if (com.kmworks.kmreader.core.local.LocalIds.isBook(dtoId)) return null
        val local = runCatching { progressStore.state(namespace, dtoId) }.getOrNull() ?: return null
        if (local.pending == null && local.mirror == null) return null
        val pageCount = downloadRepository.downloadedPageCount(dtoId) ?: 0
        val resolved = OfflineProgressResolver.resolve(
            server = null,
            mirror = local.mirror,
            pending = local.pending,
        )
        return OfflineProgressResolver.displayFraction(resolved, pageCount)
    }

    /**
     * Remembers a live `readProgress` for the next offline resume, unless a local write is queued (that
     * write is the user's latest action and must not be replaced by the server's older answer).
     */
    private suspend fun mirrorServerProgress(dtoId: String, readProgress: ReadProgressDto?) {
        val namespace = progressNamespace() ?: return
        if (readProgress == null || (!readProgress.completed && readProgress.page <= 0)) return
        val local = runCatching { progressStore.state(namespace, dtoId) }.getOrNull()
        if (local?.pending != null) return
        runCatching {
            progressStore.updateMirror(
                namespace,
                dtoId,
                OfflineProgressResolver.mirrorFromServer(
                    readProgress,
                    // Komga's BookDto has no WebPub locator; keep the one an EPUB report mirrored.
                    progressionJson = local?.mirror?.progressionJson,
                ),
            )
        }
    }

    /** Admin role of [clients]' session: the recorded role, else a live lookup (an API-key login records none). */
    private suspend fun resolveIsAdmin(clients: ApiClients): Boolean =
        configStore.config.first()?.isAdmin == true ||
            runCatching {
                clients.currentUser.getCurrentUser().awaitBody()?.roles?.contains("ADMIN") == true
            }.getOrDefault(false)

    fun load(stableId: Int) {
        if (loadedId == stableId) return
        loadedId = stableId
        val clients = sessionManager.clients.value
        // On My Device is signed in without a client, so the page must not read "no session" there.
        val session = sessionManager.activeSession.value
        val signedIn = session.isSignedIn
        val isLocal = session is ActiveSession.Local
        val dtoId = detailRepository.bookDtoId(stableId)
        loadJob?.cancel()
        if (contentId != stableId) {
            _uiState.value = BookDetailUiState(hasSession = signedIn, isLocal = isLocal)
            _readLists.value = null
            _downloaded.value = null
        }
        loadJob = viewModelScope.launch {
            // A downloaded book keeps its cover and metadata on disk; resolve both before the session
            // check so the offline shell (and a book from another server) still renders in full.
            val localCover = dtoId?.let { downloadRepository.coverFile(it) }
            // The file scan answers "is this downloaded" and "where did the reader stop" without a
            // network round trip: both must be known before the (possibly failing) detail GET, or the
            // offline page shows a download button and "Start reading" for a book that is on disk.
            if (dtoId != null && !isLocal) {
                _downloaded.value = downloadRepository.isBookDownloaded(dtoId)
                val fraction = localProgressFraction(dtoId)
                _uiState.update { if (it.offlineProgress == fraction) it else it.copy(offlineProgress = fraction) }
            }
            // Cache-first, but only for an entry that has nothing on screen yet: a forced refresh of the
            // page already showing the live answer must not flash the older snapshot over it.
            val cached = if (contentId != stableId) {
                dtoId?.let { runCatching { downloadRepository.cachedBook(it) }.getOrNull() }
            } else {
                null
            }
            if (cached != null && dtoId != null) {
                val cachedBook = cached.withOfflineProgress(dtoId)
                _uiState.update {
                    it.copy(
                        hasSession = signedIn,
                        isLocal = isLocal,
                        loading = false,
                        book = cachedBook,
                        meta = cached.toBookDetailMeta(),
                        thumbnail = detailRepository.bookThumbnailUrl(cached.id),
                        localCoverFile = localCover,
                    )
                }
                contentId = stableId
                _downloaded.value = true
            } else if (localCover != null) {
                _uiState.update { it.copy(localCoverFile = localCover) }
            }
            if (!signedIn || dtoId == null) {
                _uiState.update { it.copy(hasSession = signedIn, loading = false) }
                return@launch
            }
            // Only a page with no cached body shows the spinner; a cached page refreshes underneath.
            _uiState.update {
                it.copy(hasSession = true, isLocal = isLocal, loading = it.book == null, error = null)
            }
            try {
                val isAdmin = clients?.let { resolveIsAdmin(it) } ?: false
                val dto = detailRepository.bookDetail(dtoId)
                if (dto == null) {
                    // Server unreachable: keep the cached page (and cover) instead of blanking it.
                    _uiState.update { it.copy(loading = false, isAdmin = isAdmin) }
                    return@launch
                }
                // The live answer is authoritative: refresh the snapshot for the next offline visit and
                // mirror its progress, so an offline resume does not fall back to the download-time page.
                if (cached != dto) downloadRepository.saveCachedBook(dtoId, dto)
                mirrorServerProgress(dtoId, dto.readProgress)
                val meta = dto.toBookDetailMeta()
                val memberships = detailRepository.bookReadLists(dtoId)
                    .map { it.toListEntry() }
                // oneshot: fetch the owning series metadata as the series-side initial values of
                // the combined editing (failure does not block the detail body)
                seriesDtoId = null
                var seriesAgeRating: Int? = null
                var oneshotCollections = emptyList<ListEntry>()
                val oneshotEditable = if (dto.oneshot) {
                    seriesDtoId = dto.seriesId
                    // OneShotDetailView exposes both the owning series' collections and the book's read lists.
                    oneshotCollections = detailRepository.seriesCollections(dto.seriesId).map { it.toListEntry() }
                    detailRepository.seriesDetail(dto.seriesId)?.metadata?.let { metadata ->
                        seriesAgeRating = metadata.ageRating
                        metadata.toEditValues()
                    }
                } else {
                    null
                }
                val book = dto.withOfflineProgress(dtoId)
                _uiState.update {
                    it.copy(
                        loading = false,
                        book = book,
                        meta = meta,
                        thumbnail = detailRepository.bookThumbnailUrl(dto.id),
                        localCoverFile = localCover,
                        readLists = memberships,
                        oneshotCollections = oneshotCollections,
                        isAdmin = isAdmin,
                        oneshotEditable = oneshotEditable,
                        seriesAgeRating = seriesAgeRating,
                    )
                }
                contentId = stableId
                _downloaded.value = downloadRepository.isBookDownloaded(dto.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(loading = false, error = e.message ?: context.getString(R.string.common_load_failed))
                }
            }
        }
    }

    /** Load the read lists on demand (for the "Add to Read List" picker). */
    fun ensureReadListsLoaded() {
        if (_readLists.value != null) return
        viewModelScope.launch {
            val dtos = runCatching { listRepository.readLists() }.getOrElse { return@launch }
            _readLists.value = dtos.map { dto ->
                ListEntry(
                    id = StableIds.readList(dto.id),
                    title = dto.name,
                    count = dto.bookIds.size,
                    hue = hueFor(dto.id),
                    pinned = false,
                )
            }
        }
    }

    /** Toggle the read state and update local data immediately; false means no DTO mapping
     *  (demo data). */
    fun setRead(read: Boolean): Boolean {
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) } ?: return false
        viewModelScope.launch {
            val ok = if (read) actionRepository.markBookRead(dtoId)
            else actionRepository.markBookUnread(dtoId)
            if (ok) {
                _uiState.update {
                    it.copy(book = it.book?.copy(progress = if (read) 1f else null))
                }
            }
        }
        return true
    }

    /** Add the current book to a read list; false means no DTO mapping. */
    fun addToReadList(entry: ListEntry): Boolean {
        val bookDtoId = loadedId?.let { detailRepository.bookDtoId(it) } ?: return false
        val readListDtoId = detailRepository.readListDtoId(entry.id) ?: return false
        viewModelScope.launch {
            actionRepository.addBookToReadList(readListDtoId, bookDtoId)
        }
        return true
    }

    /** Download the current book; false means no session/no DTO mapping (demo data). */
    fun downloadBook(): Boolean {
        if (sessionManager.clients.value == null) return false
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) } ?: return false
        val book = _uiState.value.book ?: return false
        downloadRepository.enqueueBook(
            bookDtoId = dtoId,
            title = book.title,
            pageCount = book.pageCount,
            mediaType = book.mediaType,
            epubDivinaCompatible = book.epubDivinaCompatible,
            seriesDtoId = book.seriesDtoId,
        )
        return true
    }

    /** Save the metadata edit (submits only changed fields + their locks, mirrors iOS
     *  BookMetadataUpdate.toAPIDict). */
    fun saveMetadata(draft: BookMetadataDraft, onDone: (Boolean) -> Unit) {
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) }
        val state = _uiState.value
        val baseTitle = state.book?.title
        if (dtoId == null || baseTitle == null) {
            onDone(false)
            return
        }
        val body = draft.toUpdateDto(baseTitle, draft.baseline ?: state.meta)
        if (body == null) {
            onDone(true)
            return
        }
        viewModelScope.launch {
            val ok = actionRepository.updateBookMetadata(dtoId, body)
            onDone(ok)
        }
    }

    /**
     * Oneshot combined save (mirrors iOS OneshotEditSheet.saveChanges):
     * save the book metadata first, then the series metadata; when both are null (no change) it
     * succeeds immediately; a failed book save skips the series save; after full success the
     * detail (including the series-side initial values) is reloaded.
     */
    fun saveOneshotMetadata(
        draft: BookMetadataDraft,
        seriesBody: JsonObject?,
        onDone: (Boolean) -> Unit,
    ) {
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) }
        val state = _uiState.value
        val baseTitle = state.book?.title
        if (dtoId == null || baseTitle == null) {
            onDone(false)
            return
        }
        val bookBody = draft.toUpdateDto(baseTitle, draft.baseline ?: state.meta)
        if (bookBody == null && seriesBody == null) {
            onDone(true)
            return
        }
        val sid = seriesDtoId
        viewModelScope.launch {
            var ok = true
            if (bookBody != null) {
                ok = actionRepository.updateBookMetadata(dtoId, bookBody)
            }
            if (ok && seriesBody != null) {
                ok = sid != null && actionRepository.updateSeriesMetadata(sid, seriesBody)
            }
            onDone(ok)
        }
    }

    /** Re-analyze the book (POST /books/{id}/analyze, admin; goes through ActionRepository so screens hear about it). */
    fun analyze(onDone: (Boolean) -> Unit) {
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) }
        if (dtoId == null) {
            onDone(false)
            return
        }
        viewModelScope.launch { onDone(actionRepository.analyzeBook(dtoId)) }
    }

    /** Refresh the metadata (POST /books/{id}/metadata/refresh, admin; the write signal re-reads this page). */
    fun refreshMetadata(onDone: (Boolean) -> Unit) {
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) }
        if (dtoId == null) {
            onDone(false)
            return
        }
        viewModelScope.launch { onDone(actionRepository.refreshBookMetadata(dtoId)) }
    }

    /** Delete the book file (DELETE /books/{id}/file, admin; goes through ActionRepository so screens hear about it). */
    fun deleteBook(onDone: (Boolean) -> Unit) {
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) }
        if (dtoId == null) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            // Purge this book's cached pages while its page list still exists (see ImageCacheStore.clearBookPages).
            imageCacheStore.clearBookPages(dtoId)
            val ok = actionRepository.deleteBook(dtoId)
            if (ok) catalogCache.deleteBook(dtoId)
            onDone(ok)
        }
    }

    /** Komga web URL (for sharing, mirrors iOS KomgaWebLinkBuilder.book). */
    fun bookWebUrl(): String? {
        val clients = sessionManager.clients.value ?: return null
        val dtoId = loadedId?.let { detailRepository.bookDtoId(it) } ?: return null
        return "${clients.baseUrl}/book/$dtoId"
    }

    /** Create a read list from the picker's selection (this book, or the books of a series); returns the new entry. */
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
}

/**
 * Detail/meta snapshot of a book: the server values, without display-only fallbacks. The nullable
 * release date stays null when Komga has none (iOS hides that row); created has its own timestamp.
 * This is also the edit baseline of [BookEditSheet], so a book edited outside its detail page diffs
 * against the real metadata instead of an empty one.
 */
internal fun BookDto.toBookDetailMeta(): BookDetailMeta = BookDetailMeta(
    releaseDate = metadata.releaseDate?.take(10),
    // Komga already supplies its display size and iOS shows it verbatim; sizeBytes is not a second formatter.
    sizeLabel = propertySize,
    format = media.mediaType.uppercase(),
    filePath = url,
    summary = metadata.summary,
    authors = metadata.authors.map { it.toCreator() },
    tags = metadata.tags.toList(),
    number = metadata.number,
    numberSort = metadata.numberSort,
    isbn = metadata.isbn.ifBlank { null },
    links = metadata.links.map { it.label to it.url },
    notableEntities = metadata.notableEntities.map {
        NotableEntity(name = it.name, kind = it.kind.trim().lowercase())
    },
    locks = BookMetadataLocks(
        titleLock = metadata.titleLock,
        numberLock = metadata.numberLock,
        numberSortLock = metadata.numberSortLock,
        releaseDateLock = metadata.releaseDateLock,
        isbnLock = metadata.isbnLock,
        summaryLock = metadata.summaryLock,
        authorsLock = metadata.authorsLock,
        tagsLock = metadata.tagsLock,
        linksLock = metadata.linksLock,
        notableEntitiesLock = metadata.notableEntitiesLock,
    ),
    mediaComment = media.comment.ifBlank { null },
    created = created,
    lastModified = lastModified,
)
