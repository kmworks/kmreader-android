package com.kmworks.kmreader.core.local.catalog

import android.content.Context
import com.kmworks.kmreader.core.local.content.pageCountOf
import com.kmworks.kmreader.core.local.content.LocalEpub
import com.kmworks.kmreader.core.local.importer.ComicInfoParser
import com.kmworks.kmreader.core.local.importer.toLocalMetadata
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.AuthorDto
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.BookMetadataAggregationDto
import com.kmworks.kmreader.core.api.model.BookMetadataDto
import com.kmworks.kmreader.core.api.model.CollectionDto
import com.kmworks.kmreader.core.api.model.LibraryDto
import com.kmworks.kmreader.core.api.model.MediaDto
import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.api.model.ReadListDto
import com.kmworks.kmreader.core.api.model.ReadProgressDto
import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.api.model.SeriesMetadataDto
import com.kmworks.kmreader.core.data.LocalCoverRegistry
import com.kmworks.kmreader.core.data.Paged
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalCollectionEntity
import com.kmworks.kmreader.core.local.db.LocalImportJobDao
import com.kmworks.kmreader.core.local.db.LocalImportJobEntity
import com.kmworks.kmreader.core.local.db.LocalReadListEntity
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCache
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import com.kmworks.kmreader.core.local.importer.LocalSeriesMetadata
import com.kmworks.kmreader.core.local.reconcile.LocalLibraryReconciler
import com.kmworks.kmreader.core.local.session.LocalInstance
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.ReadStatus
import com.kmworks.kmreader.data.listOrderTokenFor
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The On My Device catalog, projected into the Komga DTOs the app already speaks.
 *
 * This is the whole reason Local Mode needs no second set of screens: a local book is a [BookDto]
 * with a `local-book-` id, so the existing mappers, cover registry, detail page and reader work
 * unchanged. What stays local is the *source*: rows from `kmreader_local.db` instead of a server.
 *
 * Reads are plain queries; every write goes through [LocalLibraryReconciler] so file ownership keeps
 * one owner.
 */
@Singleton
class LocalCatalogRepository @Inject constructor(
    private val dao: LocalCatalogDao,
    private val importJobs: LocalImportJobDao,
    private val pages: LocalPageProvider,
    private val reconciler: LocalLibraryReconciler,
    private val metadataCache: LocalMetadataCache,
    private val bookBackfill: LocalBookBackfill,
    @ApplicationContext private val context: Context,
) {

    // ---- Series / books ----

    /** The single On My Device library, in the shape every list screen already understands. */
    suspend fun library(): LibraryDto = withContext(Dispatchers.IO) {
        LibraryDto(id = LocalInstance.DEFAULT_LIBRARY_ID, name = managedLibraryName())
    }

    /** The managed shelf's display name, localized like every other On My Device label. */
    private fun managedLibraryName(): String = context.getString(R.string.local_title)

    /**
     * Every library of this instance: the managed one plus each linked folder. The scope picker and
     * every `libraryIds` filter speak this list, so a linked folder is a first-class library instead
     * of a hidden second shelf.
     */
    suspend fun libraries(): List<LibraryDto> = withContext(Dispatchers.IO) {
        // A shelf load is the first place every session reaches: use it to drain the one-time
        // re-analysis (comic page lists, then the file's reading direction), so pre-existing books
        // route and read correctly without a manual rescan.
        bookBackfill.schedule()
        // The managed shelf is always listed, even before the first import writes its source row:
        // it is where 导入 puts books. Returning only the rows that exist made the shelf vanish the
        // moment a linked folder was added, and the imported books became unreachable — they live in
        // `local-default`, which was no longer in the picker at all.
        // The managed shelf is localized at read time, not from the stored display name: rows
        // written by an English build must not keep showing "On My Device" in a Chinese UI.
        val managed = dao.source(LocalInstance.DEFAULT_LIBRARY_ID)
            ?.let { LibraryDto(id = it.libraryId, name = managedLibraryName()) }
            ?: library()
        buildList {
            add(managed)
            dao.sources().forEach { source ->
                if (source.libraryId != LocalInstance.DEFAULT_LIBRARY_ID) {
                    add(LibraryDto(id = source.libraryId, name = source.displayName))
                }
            }
        }
    }

    suspend fun books(): List<BookDto> = withContext(Dispatchers.IO) {
        rows().map { bookDto(it) }
    }

    suspend fun booksOfSeries(seriesId: String): List<BookDto> = withContext(Dispatchers.IO) {
        rows(seriesId).map { bookDto(it) }
    }

    suspend fun book(bookId: String): BookDto? = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext null
        // Same projection as rows(): without the progress row, bookDetail() answers with
        // readProgress=null and the reader can neither resume the page nor know the book was
        // already in progress (which also relaxes the progress-recording gate to one page).
        // The series title must be resolved the same way, or a linked-folder book loses it here.
        val series = book.seriesId?.let { dao.series(it) }
        bookDto(row(book, dao.progress(bookId), series), file = dao.fileForBook(bookId))
    }

    /**
     * One page of books for the library grid and the search tab.
     *
     * Filtering and ordering run over the whole catalog before the page is cut (see [LocalBrowse]),
     * so a "load more" never repeats a row when the order is by read date or title.
     */
    suspend fun booksPage(
        page: Int = 0,
        size: Int = 50,
        options: BrowseOptions? = null,
        term: String? = null,
        seriesId: String? = null,
        libraryIds: Collection<String>? = null,
    ): Paged<BookDto> = withContext(Dispatchers.IO) {
        LocalBrowse.books(rows(seriesId), options, term, libraryIds = libraryIds).pageOf(page, size) { bookDto(it) }
    }

    suspend fun seriesPage(
        page: Int = 0,
        size: Int = 50,
        options: BrowseOptions? = null,
        term: String? = null,
        excludeOneshot: Boolean = false,
        libraryIds: Collection<String>? = null,
    ): Paged<SeriesDto> = withContext(Dispatchers.IO) {
        LocalBrowse.series(seriesRows(), options, term, excludeOneshot, libraryIds)
            .pageOf(page, size) { seriesDto(it) }
    }

    suspend fun seriesById(seriesId: String): SeriesDto? = withContext(Dispatchers.IO) {
        val series = dao.series(seriesId) ?: return@withContext null
        seriesDto(LocalBrowse.SeriesRow(series, rows(seriesId)))
    }

    // ---- Collections / read lists ----
    //
    // The files declare lists (ComicInfo `<SeriesGroup>`, `<AlternateSeries>`, `<StoryArc>`) and the
    // user can edit them: a collection is created from the picker, a member is added or taken out, a
    // list is renamed or deleted. Reads merge both halves, so the screens never know who owns a row.

    /**
     * Every collection, in name order.
     *
     * A collection holds *series*, matching Komga: the field is read from one volume, but the
     * membership it implies is that volume's series. Lists are catalog-wide, so a scope only filters
     * which of them have a member in the selected libraries.
     */
    suspend fun collections(libraryIds: Collection<String>? = null): List<CollectionDto> =
        withContext(Dispatchers.IO) {
            val rows = seriesRowsById()
            dao.collections().filterNot { it.deleted }.mapNotNull { collection ->
                val members = membersOf(collection, rows)
                if (!inScope(members.map { rows[it]?.series?.libraryId }, libraryIds)) {
                    return@mapNotNull null
                }
                collectionDto(collection, members, rows)
            }
        }

    suspend fun collectionsPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
        term: String = "",
    ): Paged<CollectionDto> = collections(libraryIds)
        .filter { term.isBlank() || it.name.contains(term.trim(), ignoreCase = true) }
        .pageOf(page, size) { it }

    suspend fun collection(collectionId: String): CollectionDto? = withContext(Dispatchers.IO) {
        val collection = dao.collection(collectionId)?.takeUnless { it.deleted } ?: return@withContext null
        val rows = seriesRowsById()
        collectionDto(collection, membersOf(collection, rows), rows)
    }

    suspend fun collectionSeries(
        collectionId: String,
        page: Int = 0,
        size: Int = 50,
        unpaged: Boolean = false,
        options: BrowseOptions? = null,
    ): Paged<SeriesDto> = withContext(Dispatchers.IO) {
        val collection = dao.collection(collectionId)?.takeUnless { it.deleted }
            ?: return@withContext Paged(emptyList(), hasMore = false)
        val rows = seriesRowsById()
        val memberRows = membersOf(collection, rows).mapNotNull { rows[it] }
        // List order is Komga's `collection.number` property and has a direction; any other field
        // sorts with the normal catalogue rules.
        val orderedRows = when {
            options == null -> memberRows
            options.sortField == listOrderTokenFor(BrowseContentType.Series) ->
                if (options.sortAscending) memberRows else memberRows.asReversed()
            else -> LocalBrowse.series(memberRows, options, "")
        }
        val members = orderedRows.map(::seriesDto)
        if (unpaged) {
            Paged(members, hasMore = false, totalElements = members.size.toLong())
        } else {
            members.pageOf(page, size) { it }
        }
    }

    /** A series' collections, for the detail page's ownership row. */
    suspend fun collectionsOfSeries(seriesId: String): List<CollectionDto> = withContext(Dispatchers.IO) {
        val memberships = dao.collectionSeriesForSeries(seriesId).filterNot { it.removed }
        if (memberships.isEmpty()) return@withContext emptyList()
        val rows = seriesRowsById()
        memberships.distinctBy { it.collectionId }.mapNotNull { membership ->
            dao.collection(membership.collectionId)?.takeUnless { it.deleted }?.let { collection ->
                collectionDto(collection, membersOf(collection, rows), rows)
            }
        }
    }

    /** Every read list, in name order. */
    suspend fun readLists(libraryIds: Collection<String>? = null): List<ReadListDto> =
        withContext(Dispatchers.IO) {
            val booksById = dao.allBooks().associateBy { it.bookId }
            dao.readLists().filterNot { it.deleted }.mapNotNull { readList ->
                val entries = entriesOf(readList, booksById)
                if (!inScope(entries.map { booksById[it]?.libraryId }, libraryIds)) return@mapNotNull null
                readListDto(readList, entries, booksById)
            }
        }

    suspend fun readListsPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
        term: String = "",
    ): Paged<ReadListDto> = readLists(libraryIds)
        .filter { term.isBlank() || it.name.contains(term.trim(), ignoreCase = true) }
        .pageOf(page, size) { it }

    suspend fun readList(readListId: String): ReadListDto? = withContext(Dispatchers.IO) {
        val readList = dao.readList(readListId)?.takeUnless { it.deleted } ?: return@withContext null
        val booksById = dao.allBooks().associateBy { it.bookId }
        readListDto(readList, entriesOf(readList, booksById), booksById)
    }

    suspend fun readListBooks(
        readListId: String,
        page: Int = 0,
        size: Int = 50,
        unpaged: Boolean = false,
        options: BrowseOptions? = null,
    ): Paged<BookDto> = withContext(Dispatchers.IO) {
        val header = dao.readList(readListId)?.takeUnless { it.deleted }
            ?: return@withContext Paged(emptyList(), hasMore = false)
        val rows = rows().associateBy { it.book.bookId }
        // Reuse the rows just read instead of querying the whole table a second time.
        val booksById = rows.mapValues { it.value.book }
        val memberRows = entriesOf(header, booksById).mapNotNull { rows[it] }
        val orderedRows = when {
            options == null -> memberRows
            options.sortField == listOrderTokenFor(BrowseContentType.Books) ->
                if (options.sortAscending) memberRows else memberRows.asReversed()
            else -> LocalBrowse.books(memberRows, options, "", null)
        }
        val members = orderedRows.map { bookDto(it, file = dao.fileForBook(it.book.bookId)) }
        if (unpaged) {
            Paged(members, hasMore = false, totalElements = members.size.toLong())
        } else {
            members.pageOf(page, size) { it }
        }
    }

    /** A book's read lists, for the detail page's ownership row. */
    suspend fun readListsOfBook(bookId: String): List<ReadListDto> = withContext(Dispatchers.IO) {
        val memberships = dao.readListBooksForBook(bookId).filterNot { it.removed }
        if (memberships.isEmpty()) return@withContext emptyList()
        val booksById = dao.allBooks().associateBy { it.bookId }
        memberships.distinctBy { it.readListId }.mapNotNull { membership ->
            dao.readList(membership.readListId)?.takeUnless { it.deleted }?.let { readList ->
                readListDto(readList, entriesOf(readList, booksById), booksById)
            }
        }
    }

    // ---- List edits ----

    suspend fun createCollection(name: String, ordered: Boolean, seriesIds: List<String>): CollectionDto? =
        withContext(Dispatchers.IO) {
            val collectionId = reconciler.createCollection(name, ordered, seriesIds) ?: return@withContext null
            collection(collectionId)
        }

    suspend fun updateCollection(collectionId: String, name: String, ordered: Boolean): Boolean =
        withContext(Dispatchers.IO) { reconciler.renameCollection(collectionId, name, ordered) }

    suspend fun deleteCollection(collectionId: String): Boolean =
        withContext(Dispatchers.IO) { reconciler.deleteCollection(collectionId) }

    suspend fun addSeriesToCollection(collectionId: String, seriesIds: Collection<String>): Boolean =
        withContext(Dispatchers.IO) { reconciler.addSeriesToCollection(collectionId, seriesIds) }

    suspend fun removeSeriesFromCollection(collectionId: String, seriesIds: Collection<String>): Boolean =
        withContext(Dispatchers.IO) { reconciler.removeSeriesFromCollection(collectionId, seriesIds) }

    suspend fun createReadList(
        name: String,
        summary: String,
        ordered: Boolean,
        bookIds: List<String>,
    ): ReadListDto? = withContext(Dispatchers.IO) {
        val readListId = reconciler.createReadList(name, summary, ordered, bookIds)
            ?: return@withContext null
        readList(readListId)
    }

    suspend fun updateReadList(readListId: String, name: String, summary: String, ordered: Boolean): Boolean =
        withContext(Dispatchers.IO) { reconciler.renameReadList(readListId, name, summary, ordered) }

    suspend fun deleteReadList(readListId: String): Boolean =
        withContext(Dispatchers.IO) { reconciler.deleteReadList(readListId) }

    suspend fun addBooksToReadList(readListId: String, bookIds: Collection<String>): Boolean =
        withContext(Dispatchers.IO) { reconciler.addBooksToReadList(readListId, bookIds) }

    suspend fun removeBooksFromReadList(readListId: String, bookIds: Collection<String>): Boolean =
        withContext(Dispatchers.IO) { reconciler.removeBooksFromReadList(readListId, bookIds) }

    /**
     * The local equivalent of Komga's "refresh metadata": read the file again, refresh the metadata
     * and page count, and rebuild the cover. A user's metadata edit still wins over the file.
     */
    suspend fun refreshBookMetadata(bookId: String): Boolean = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext false
        val source = pages.source(bookId) ?: return@withContext false
        val file = source.randomAccessFile() ?: return@withContext false
        val mediaType = book.mediaType
        val epub = if (LocalBookFormat.isEpub(mediaType)) LocalEpub.parse(file) else null
        val metadata = if (book.metadataEdited) {
            LocalMetadataCodec.decode(book.metadataJson)
        } else {
            epub?.toLocalMetadata() ?: ComicInfoParser.parse(file, mediaType) ?: LocalBookMetadata()
        }
        val pageCount = pageCountOf(file, mediaType).takeIf { it > 0 } ?: book.pageCount
        // A refresh is also the moment the file may have been replaced: re-run the comic heuristic
        // so the routing flag and the persisted page list cannot lag behind the bytes.
        val comicPages = if (LocalBookFormat.isEpub(mediaType)) LocalEpub.comicPages(file) else null
        val ok = reconciler.refreshBookMetadata(bookId, metadata, pageCount, comicPages)
        if (ok) {
            // The cover is derived, so a metadata refresh is also a cover refresh: drop it and rebuild.
            pages.deleteDerived(bookId)
            runCatching { pages.coverFile(bookId) }
        }
        ok
    }

    /** A user's metadata edit for a local book (kept across rescans). */
    suspend fun updateBookMetadata(
        bookId: String,
        update: (LocalBookMetadata) -> LocalBookMetadata,
    ): Boolean = withContext(Dispatchers.IO) {
        val current = dao.book(bookId) ?: return@withContext false
        reconciler.updateBookMetadata(bookId, update(LocalMetadataCodec.decode(current.metadataJson)))
    }

    /** A user's series-level metadata edit (null fields keep the previous override or derived value). */
    suspend fun updateSeriesMetadata(seriesId: String, patch: LocalSeriesMetadata): Boolean =
        withContext(Dispatchers.IO) {
            if (dao.series(seriesId) == null) return@withContext false
            reconciler.updateSeriesMetadata(seriesId, patch)
        }

    /** The member order a drag produced; the whole membership, in its new sequence. */
    suspend fun reorderCollection(collectionId: String, seriesIds: List<String>): Boolean =
        withContext(Dispatchers.IO) { reconciler.reorderCollection(collectionId, seriesIds) }

    suspend fun reorderReadList(readListId: String, bookIds: List<String>): Boolean =
        withContext(Dispatchers.IO) { reconciler.reorderReadList(readListId, bookIds) }

    /** Members of a collection in its own order when it has one, in shelf order otherwise. */
    private suspend fun membersOf(
        collection: LocalCollectionEntity,
        rows: Map<String, LocalBrowse.SeriesRow>,
    ): List<String> {
        val ordered = collection.ordered
        return dao.collectionSeriesFor(collection.collectionId)
            .filterNot { it.removed }
            .sortedWith(
                compareBy(
                    { if (ordered) it.sortNumber else 0f },
                    { rows[it.seriesId]?.series?.title.orEmpty() },
                    { it.seriesId },
                ),
            )
            .map { it.seriesId }
    }

    /**
     * Members of a read list in its own order when it declares one (`ordered`, from the edit sheet or
     * a drag), in volume order otherwise. That declaration is what makes a manual sequence meaningful:
     * an unordered list is sorted, so there is nothing to drag.
     */
    private suspend fun entriesOf(
        readList: LocalReadListEntity,
        booksById: Map<String, LocalBookEntity>,
    ): List<String> = dao.readListBooksFor(readList.readListId)
        .filterNot { it.removed }
        .sortedWith(
            if (readList.ordered) {
                compareBy(
                    { it.sortNumber },
                    { booksById[it.bookId]?.numberSort ?: 0f },
                    { it.bookId },
                )
            } else {
                compareBy(
                    { booksById[it.bookId]?.numberSort ?: 0f },
                    { booksById[it.bookId]?.title.orEmpty() },
                    { it.bookId },
                )
            },
        )
        .map { it.bookId }

    private fun inScope(libraries: List<String?>, libraryIds: Collection<String>?): Boolean {
        if (libraryIds.isNullOrEmpty()) return true
        return libraries.any { it != null && it in libraryIds }
    }

    private fun collectionDto(
        collection: LocalCollectionEntity,
        members: List<String>,
        rows: Map<String, LocalBrowse.SeriesRow>,
    ): CollectionDto {
        // A locally derived list has no thumbnail endpoint: its cover is the first member's, which
        // the cover registry already knows as a file.
        LocalCoverRegistry.put(
            collection.collectionId,
            members.firstNotNullOfOrNull { seriesId -> rows[seriesId]?.let(::seriesCover) },
        )
        return CollectionDto(
            id = collection.collectionId,
            name = collection.name,
            ordered = collection.ordered,
            seriesIds = members,
            createdDate = iso(collection.createdAtMs),
            lastModifiedDate = iso(collection.lastModifiedAtMs),
        )
    }

    private fun readListDto(
        readList: LocalReadListEntity,
        members: List<String>,
        booksById: Map<String, LocalBookEntity>,
    ): ReadListDto {
        LocalCoverRegistry.put(
            readList.readListId,
            members.firstNotNullOfOrNull { bookId ->
                booksById[bookId]?.let { pages.existingCoverFile(bookId) }
            },
        )
        return ReadListDto(
            id = readList.readListId,
            name = readList.name,
            summary = readList.summary,
            ordered = readList.ordered,
            bookIds = members,
            createdDate = iso(readList.createdAtMs),
            lastModifiedDate = iso(readList.lastModifiedAtMs),
        )
    }

    /** Series rows keyed by id, with their volumes — the shape a collection grid needs. */
    private suspend fun seriesRowsById(): Map<String, LocalBrowse.SeriesRow> =
        seriesRows().associateBy { it.series.seriesId }


    // ---- Home tab feeds (the same section names the server dashboard uses) ----

    suspend fun keepReadingPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
    ): Paged<BookDto> = readStatePage(page, size, ReadStatus.InProgress, libraryIds)

    suspend fun recentlyReadPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
    ): Paged<BookDto> = readStatePage(page, size, ReadStatus.Read, libraryIds)

    private suspend fun readStatePage(
        page: Int,
        size: Int,
        state: ReadStatus,
        libraryIds: Collection<String>? = null,
    ): Paged<BookDto> =
        withContext(Dispatchers.IO) {
            rows().filter { it.readState == state }
                .filterLibraries(libraryIds)
                .sortedWith(compareByDescending<LocalBrowse.Row> { it.lastReadAtMs ?: 0L }.thenBy { it.book.bookId })
                .pageOf(page, size) { bookDto(it) }
        }

    /** Newly imported books, newest first. */
    suspend fun recentlyAddedPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
    ): Paged<BookDto> =
        withContext(Dispatchers.IO) {
            rows().filterLibraries(libraryIds).sortedWith(
                compareByDescending<LocalBrowse.Row> { it.book.createdAtMs }.thenBy { it.book.bookId },
            ).pageOf(page, size) { bookDto(it) }
        }

    /**
     * First unread volume of every series that has at least one read book, most recently read first
     * (Komga `/books/ondeck`). A series nobody has started is not "on deck": that is what the newly
     * added shelf is for.
     */
    suspend fun onDeckPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
    ): Paged<BookDto> = withContext(Dispatchers.IO) {
        val picks = rows()
            .filterLibraries(libraryIds)
            .groupBy { it.book.seriesId ?: it.book.bookId }
            .values
            .mapNotNull { books ->
                if (books.none { it.completed }) return@mapNotNull null
                val ordered = books.sortedWith(compareBy({ it.book.numberSort }, { it.book.title }))
                val next = ordered.firstOrNull { !it.completed } ?: return@mapNotNull null
                next to (books.mapNotNull { it.lastReadAtMs }.maxOrNull() ?: 0L)
            }
            .sortedWith(compareByDescending<Pair<LocalBrowse.Row, Long>> { it.second }.thenBy { it.first.book.bookId })
            .map { it.first }
        picks.pageOf(page, size) { bookDto(it) }
    }

    suspend fun newlyAddedSeries(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
    ): Paged<SeriesDto> =
        seriesPage(
            page = page,
            size = size,
            options = BrowseOptions(sortField = "createdDate", sortAscending = false),
            excludeOneshot = true,
            libraryIds = libraryIds,
        )

    suspend fun recentlyUpdatedSeries(
        page: Int = 0,
        size: Int = 50,
        libraryIds: Collection<String>? = null,
    ): Paged<SeriesDto> =
        seriesPage(
            page = page,
            size = size,
            options = BrowseOptions(sortField = "lastModifiedDate", sortAscending = false),
            excludeOneshot = true,
            libraryIds = libraryIds,
        )

    suspend fun bookCount(): Int = withContext(Dispatchers.IO) { dao.bookCount() }

    suspend fun pages(bookId: String): List<PageDto> = pages.pages(bookId)

    suspend fun progress(bookId: String): LocalReadingProgressEntity? = withContext(Dispatchers.IO) {
        dao.progress(bookId)
    }

    /**
     * Previous/next volume in the same series. A one-shot (or a series of one) has no neighbours, so
     * the end page shows "finished" instead of an empty card.
     */
    suspend fun adjacent(bookId: String): Pair<BookDto?, BookDto?>? = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext null
        val seriesId = book.seriesId ?: return@withContext null
        val previous = dao.previousInSeries(seriesId, book.numberSort, book.title)
            ?.let { bookDto(row(it), file = dao.fileForBook(it.bookId)) }
        val next = dao.nextInSeries(seriesId, book.numberSort, book.title)
            ?.let { bookDto(row(it), file = dao.fileForBook(it.bookId)) }
        previous to next
    }

    // ---- Catalog rows ----

    private suspend fun rows(seriesId: String? = null): List<LocalBrowse.Row> = withContext(Dispatchers.IO) {
        val books = if (seriesId == null) dao.allBooks() else dao.booksForSeries(seriesId)
        if (books.isEmpty()) return@withContext emptyList()
        val progress = dao.allProgress().associateBy { it.bookId }
        // Every library, not just the managed one: a linked folder's series are series too.
        val series = dao.allSeries().associateBy { it.seriesId }
        books.map { book -> row(book, progress[book.bookId], series[book.seriesId]) }
    }

    private suspend fun seriesRows(): List<LocalBrowse.SeriesRow> = withContext(Dispatchers.IO) {
        val bySeries = rows().groupBy { it.book.seriesId }
        dao.allSeries().map { series ->
            LocalBrowse.SeriesRow(series, bySeries[series.seriesId].orEmpty())
        }
    }

    private fun row(
        book: LocalBookEntity,
        progress: LocalReadingProgressEntity? = null,
        series: LocalSeriesEntity? = null,
    ): LocalBrowse.Row {
        val metadata = metadataCache.get(book)
        return LocalBrowse.Row(
            book = book,
            metadata = metadata,
            seriesTitle = series?.title ?: metadata.seriesTitle,
            page = progress?.page ?: 0,
            completed = progress?.completed == true,
            lastReadAtMs = progress?.lastReadAtMs,
        )
    }

    /** Slice a fully ordered list into one page; totals let the feed stop without an extra probe. */
    private fun <T, R> List<T>.pageOf(page: Int, size: Int, map: (T) -> R): Paged<R> {
        val safeSize = size.coerceAtLeast(1)
        // An "unpaged" caller asks for Int.MAX_VALUE: multiplying it by a page index overflows.
        val from = if (safeSize == Int.MAX_VALUE) 0 else page.coerceAtLeast(0) * safeSize
        if (from >= this.size) return Paged(emptyList(), hasMore = false, totalElements = this.size.toLong())
        val to = minOf(from + safeSize, this.size)
        return Paged(subList(from, to).map(map), hasMore = to < this.size, totalElements = this.size.toLong())
    }

    /** null/empty scope means every library; a chosen scope narrows to those ids. */
    private fun List<LocalBrowse.Row>.filterLibraries(libraryIds: Collection<String>?): List<LocalBrowse.Row> =
        if (libraryIds.isNullOrEmpty()) this else filter { it.book.libraryId in libraryIds }

    // ---- Writes ----

    /** Reading progress from the reader; the same rows the shelf shows as read/unread. */
    suspend fun updateProgress(bookId: String, page: Int, completed: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val book = dao.book(bookId) ?: return@withContext false
            val existing = dao.progress(bookId)
            val now = System.currentTimeMillis()
            val safePage = page.coerceIn(0, book.pageCount.coerceAtLeast(0))
            // Reading time: the gap since the previous report, capped at the reader's own reporting
            // cadence. An app left open for an hour must not count as an hour of reading, and the
            // accumulated seconds are what the local reading stats report as minutes.
            val elapsedSeconds = existing?.lastReadAtMs
                ?.let { last -> ((now - last) / 1000).coerceIn(0, MAX_PROGRESS_GAP_SECONDS) }
                ?: 0
            dao.upsertProgress(
                LocalReadingProgressEntity(
                    bookId = bookId,
                    page = safePage,
                    completed = completed || (book.pageCount > 0 && safePage >= book.pageCount),
                    readingTimeSeconds = (existing?.readingTimeSeconds ?: 0) + elapsedSeconds,
                    lastReadAtMs = now,
                    updatedAtMs = now,
                ),
            )
            true
        }

    suspend fun setCompleted(bookId: String, completed: Boolean): Boolean = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext false
        val existing = dao.progress(bookId)
        dao.upsertProgress(
            LocalReadingProgressEntity(
                bookId = bookId,
                page = if (completed) book.pageCount else 0,
                completed = completed,
                readingTimeSeconds = existing?.readingTimeSeconds ?: 0,
                lastReadAtMs = System.currentTimeMillis(),
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        true
    }

    /** Mark every volume of a series read/unread, mirroring the server's series action. */
    suspend fun setSeriesCompleted(seriesId: String, completed: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val books = dao.booksForSeries(seriesId)
            if (books.isEmpty()) return@withContext false
            val now = System.currentTimeMillis()
            books.forEach { book ->
                dao.upsertProgress(
                    LocalReadingProgressEntity(
                        bookId = book.bookId,
                        page = if (completed) book.pageCount else 0,
                        completed = completed,
                        readingTimeSeconds = dao.progress(book.bookId)?.readingTimeSeconds ?: 0,
                        lastReadAtMs = now,
                        updatedAtMs = now,
                    ),
                )
            }
            true
        }

    /**
     * "Delete from device": the reconciler removes the managed original first and only then the
     * rows, so a failed file deletion can never leave a book the user can no longer reach.
     */
    suspend fun deleteBook(bookId: String): Boolean {
        val deleted = reconciler.deleteManagedBook(bookId)
        if (deleted) {
            pages.deleteDerived(bookId)
            LocalCoverRegistry.remove(bookId)
        }
        return deleted
    }

    suspend fun importJobs(limit: Int = 20): List<LocalImportJobEntity> = withContext(Dispatchers.IO) {
        importJobs.recent(limit)
    }

    // ---- Projection ----

    /**
     * A local row as the DTO every screen already speaks.
     *
     * The cover is only *registered* when it is already derived: generating one here would decode
     * page 1 of every book while the grid waits for its first frame. [LocalPageProvider.coverFile]
     * runs the actual render, once, off the list path.
     */
    private fun bookDto(row: LocalBrowse.Row, file: LocalBookFileEntity? = null): BookDto {
        val book = row.book
        val metadata = row.metadata
        LocalCoverRegistry.put(book.bookId, pages.existingCoverFile(book.bookId))
        return BookDto(
            id = book.bookId,
            libraryId = book.libraryId,
            seriesId = book.seriesId.orEmpty(),
            seriesTitle = row.seriesTitle,
            name = metadata.title.ifBlank { book.title },
            number = metadata.number.toIntOrNull() ?: book.numberSort.toInt(),
            oneshot = book.oneshot,
            media = MediaDto(
                mediaType = book.mediaType,
                pagesCount = book.pageCount,
                status = book.mediaStatus,
                // A comic EPUB is DIVINA content, so the reader route (Book.readerFormat) sends it to
                // the comic reader; a text EPUB stays on the WebPub path.
                epubDivinaCompatible = book.epubDivinaCompatible == true,
                mediaProfile = when {
                    LocalBookFormat.isPdf(book.mediaType) -> "PDF"
                    LocalBookFormat.isEpub(book.mediaType) && book.epubDivinaCompatible != true -> "EPUB"
                    else -> "DIVINA"
                },
            ),
            metadata = metadata.toBookMetadataDto(),
            readProgress = row.toReadProgressDto(),
            sizeBytes = file?.sizeBytes ?: 0L,
            created = iso(book.createdAtMs),
            lastModified = iso(book.lastModifiedAtMs),
            fileLastModified = iso(book.lastModifiedAtMs),
            fileHash = file?.fullHash.orEmpty(),
        )
    }

    private fun seriesDto(row: LocalBrowse.SeriesRow): SeriesDto {
        val series = row.series
        val metadata = row.books.map { it.metadata }
        val authors = metadata.flatMap { it.writers }.distinct().map { AuthorDto(name = it, role = "writer") }
        val tags = metadata.flatMap { it.genres }.distinct().toSet()
        val first = metadata.firstOrNull()
        // A user's series edit overrides the values derived from the books, field by field.
        val override = if (series.metadataEdited) LocalMetadataCodec.decodeSeries(series.metadataJson) else null
        val title = override?.title?.takeIf { it.isNotBlank() } ?: series.title
        val summary = override?.summary ?: first?.summary.orEmpty()
        val publisher = override?.publisher ?: first?.publisher.orEmpty()
        val genres = override?.genres?.toSet() ?: tags
        val seriesAuthors = override?.writers?.map { AuthorDto(name = it, role = "writer") } ?: authors
        LocalCoverRegistry.put(series.seriesId, seriesCover(row))
        return SeriesDto(
            id = series.seriesId,
            libraryId = series.libraryId,
            name = title,
            oneshot = row.oneshot,
            booksCount = row.bookCount,
            booksReadCount = row.readCount,
            booksInProgressCount = row.inProgressCount,
            booksUnreadCount = row.bookCount - row.readCount,
            created = iso(series.createdAtMs),
            lastModified = iso(series.lastModifiedAtMs),
            fileLastModified = iso(series.lastModifiedAtMs),
            metadata = SeriesMetadataDto(
                title = title,
                readingDirection = series.readDirection ?: "LEFT_TO_RIGHT",
                summary = summary,
                publisher = publisher,
                genres = genres,
                status = "ONGOING",
                totalBookCount = row.bookCount,
            ),
            booksMetadata = BookMetadataAggregationDto(
                authors = seriesAuthors,
                summary = summary,
                tags = genres,
            ),
        )
    }

    /** A series cover is the first volume that already has one, in reading order. */
    private fun seriesCover(row: LocalBrowse.SeriesRow): File? {
        for (book in row.books) {
            pages.existingCoverFile(book.book.bookId)?.let { return it }
        }
        return null
    }

    private fun LocalBookMetadata.toBookMetadataDto(): BookMetadataDto = BookMetadataDto(
        title = title,
        number = number,
        numberSort = number.toFloatOrNull() ?: 0f,
        summary = summary,
        authors = writers.map { AuthorDto(name = it, role = "writer") },
        tags = genres.toSet(),
        releaseDate = year?.let { "$it-01-01" },
    )

    private fun LocalBrowse.Row.toReadProgressDto(): ReadProgressDto? {
        if (page <= 0 && !completed) return null
        return ReadProgressDto(
            page = page,
            completed = completed,
            readDate = lastReadAtMs?.let(::iso).orEmpty(),
            lastModified = lastReadAtMs?.let(::iso) ?: iso(book.lastModifiedAtMs),
            created = lastReadAtMs?.let(::iso) ?: iso(book.lastModifiedAtMs),
        )
    }

    private fun iso(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

    private companion object {
        /**
         * Longest gap a single progress report may count as reading. The readers report on page
         * turns, so a two-minute cap keeps an idle app from inflating the reading-time total while
         * still crediting a reader who spends a while on one page.
         */
        const val MAX_PROGRESS_GAP_SECONDS = 120L
    }
}

/** True when a DTO id names a local book (the dispatch test used by the repositories). */
fun String?.isLocalBookId(): Boolean = LocalIds.isBook(this)

fun String?.isLocalSeriesId(): Boolean = LocalIds.isSeries(this)
