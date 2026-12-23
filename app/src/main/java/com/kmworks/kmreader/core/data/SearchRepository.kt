package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.PageBookDto
import com.kmworks.kmreader.core.api.model.PageSeriesDto
import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.download.DownloadRepository
import com.kmworks.kmreader.core.download.bookDownloadMatches
import com.kmworks.kmreader.core.download.seriesDownloadMatches
import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.SampleData
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.data.SortCollectionOrder
import com.kmworks.kmreader.data.SortReadListOrder
import com.kmworks.kmreader.data.listOrderTokenFor
import com.kmworks.kmreader.data.SortRelevance
import com.kmworks.kmreader.data.TriState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Cross-type search (series/books/read lists/collections); empty without a session. */
@Singleton
class SearchRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val localCatalog: LocalCatalogRepository,
    private val downloadRepository: DownloadRepository,
) {

    private fun isLocal() = sessionManager.activeSession.value is ActiveSession.Local

    private data class DownloadQueryKey(val source: String, val options: BrowseOptions)

    private val downloadFilterMutex = Mutex()
    private val bookDownloadCursors = mutableMapOf<DownloadQueryKey, DownloadFilteredScanCursor<BookDto>>()
    private val seriesDownloadCursors = mutableMapOf<DownloadQueryKey, DownloadFilteredScanCursor<SeriesDto>>()

    /** A local page speaks the same UI models the server pages do, so no screen needs a second path. */
    private fun Paged<SeriesDto>.toUiSeriesPage(): Paged<Series> =
        Paged(items.map { it.toUiSeries() }, hasMore, totalElements)

    private fun Paged<BookDto>.toUiBookPage(): Paged<Book> =
        Paged(items.map { it.toUiBook() }, hasMore, totalElements)

    /**
     * The series a caller pinned through `extraConditions` (the series detail page asks for its own
     * volumes this way). The local source needs it explicitly instead of building a server condition.
     */
    private fun List<JsonObject>.seriesIdCondition(): String? = conditionValue("seriesId")

    /** The list a caller pinned through `extraConditions` (collection/read list detail pages). */
    private fun List<JsonObject>.conditionValue(key: String): String? = firstNotNullOfOrNull { condition ->
        condition[key]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull
    }

    private fun listSearchApi(): ListSearchApi? =
        sessionManager.clients.value?.let { LocalApiFactory.create(it, ListSearchApi::class.java) }

    /** Thumbnail URL for a series id; null without a session. */
    fun seriesThumbnailUrl(seriesId: String): String? =
        sessionManager.clients.value?.seriesThumbnailUrl(seriesId)

    /** Thumbnail URL for a book id; null without a session. */
    fun bookThumbnailUrl(bookId: String): String? =
        sessionManager.clients.value?.bookThumbnailUrl(bookId)

    /** Series full-text search page (POST api/v1/series/list; library filter is a
     *  hand-built condition, matching the iOS POST-only search). */
    suspend fun searchSeriesPage(
        term: String,
        libraryIds: List<String>? = null,
        options: BrowseOptions? = null,
        page: Int = 0,
        size: Int = 30,
        extraConditions: List<JsonObject> = emptyList(),
        sortOverride: List<String>? = null,
        unpaged: Boolean? = null,
    ): Paged<Series> {
        if (isLocal()) {
            return localCatalog.seriesPage(page, size, options, term, libraryIds = libraryIds).toUiSeriesPage()
        }
        val api = listSearchApi() ?: return Paged(emptyList(), hasMore = false)
        val result = api.series(
            searchBody(
                // When options exist they stack with full-text search (mirrors the filter semantics of the iOS search tab)
                condition = if (options != null) {
                    combinedCondition(seriesConditions(libraryIds, options) + extraConditions)
                } else {
                    combinedCondition(
                        listOfNotNull(
                            libraryIds?.takeIf { it.isNotEmpty() }?.let { libraryCondition(it) },
                        ) + extraConditions,
                    )
                },
                fullTextSearch = term.ifBlank { null },
            ),
            page = page,
            size = size,
            unpaged = unpaged,
            // Relevance (the search tab's default) sends no sort, so Komga ranks the hits
            // (SeriesService.getSeries does the same); a field picked in the sort card is honoured
            // even while a term is present. A section/member query may pin its own native order instead.
            sort = sortOverride ?: options?.takeIf { it.sortField != SortRelevance }?.let { seriesSort(it) },
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), hasMore = false)
        return result.toSeriesPage()
    }

    /** Books full-text search page (POST api/v1/books/list; same library condition). */
    suspend fun searchBooksPage(
        term: String,
        libraryIds: List<String>? = null,
        options: BrowseOptions? = null,
        page: Int = 0,
        size: Int = 30,
        extraConditions: List<JsonObject> = emptyList(),
        sortOverride: List<String>? = null,
        unpaged: Boolean? = null,
    ): Paged<Book> {
        if (isLocal()) {
            // A read list is defined by its membership and its own order, which the local catalog
            // answers directly; the generic browse would hand back the whole catalog.
            extraConditions.conditionValue("readListId")?.let { readListId ->
                return localCatalog.readListBooks(readListId, page = page, size = size).toUiBookPage()
            }
            return localCatalog.booksPage(page, size, options, term, extraConditions.seriesIdCondition(), libraryIds)
                .toUiBookPage()
        }
        val api = listSearchApi() ?: return Paged(emptyList(), hasMore = false)
        val result = api.books(
            searchBody(
                condition = if (options != null) {
                    combinedCondition(bookConditions(libraryIds, options) + extraConditions)
                } else {
                    combinedCondition(
                        listOfNotNull(
                            libraryIds?.takeIf { it.isNotEmpty() }?.let { libraryCondition(it) },
                        ) + extraConditions,
                    )
                },
                fullTextSearch = term.ifBlank { null },
            ),
            page = page,
            size = size,
            unpaged = unpaged,
            // Same as the series call: relevance sends no sort, a picked field always applies.
            sort = sortOverride ?: options?.takeIf { it.sortField != SortRelevance }?.let { bookSort(it) },
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), hasMore = false)
        return result.toBookPage()
    }

    /** Read lists search page (GET api/v1/readlists, native search + library_id). */
    suspend fun searchReadListsPage(
        term: String,
        libraryIds: List<String>? = null,
        page: Int = 0,
        size: Int = 20,
    ): Paged<SampleData.ListEntry> {
        if (isLocal()) {
            val result = localCatalog.readListsPage(page = page, size = size, libraryIds = libraryIds, term = term)
            return Paged(
                result.items.map { it.toListEntry() },
                result.hasMore,
                result.totalElements,
            )
        }
        val api = sessionManager.clients.value?.readlists
            ?: return Paged(emptyList(), hasMore = false)
        val result = api.getReadLists(
            search = term.ifBlank { null },
            libraryId = libraryIds,
            page = page,
            size = size,
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), hasMore = false)
        val items = result.content.orEmpty()
        return Paged(
            items.map { it.toListEntry() },
            hasMore = moreAfter(result.last, items.size),
            totalElements = result.totalElements,
        )
    }

    /** Collections search page (GET api/v1/collections, native search + library_id). */
    suspend fun searchCollectionsPage(
        term: String,
        libraryIds: List<String>? = null,
        page: Int = 0,
        size: Int = 20,
    ): Paged<SampleData.ListEntry> {
        if (isLocal()) {
            val result = localCatalog.collectionsPage(page = page, size = size, libraryIds = libraryIds, term = term)
            return Paged(
                result.items.map { it.toListEntry() },
                result.hasMore,
                result.totalElements,
            )
        }
        val api = sessionManager.clients.value?.collections
            ?: return Paged(emptyList(), hasMore = false)
        val result = api.getCollections(
            search = term.ifBlank { null },
            libraryId = libraryIds,
            page = page,
            size = size,
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), hasMore = false)
        val items = result.content.orEmpty()
        return Paged(
            items.map { it.toListEntry() },
            hasMore = moreAfter(result.last, items.size),
            totalElements = result.totalElements,
        )
    }

    // ---- Dashboard section "More" pages: pagination over the same data source (original DashboardSectionDetailView pageSize 50) ----

    /** Continue-reading (in-progress books) paged; kmrs servers may carry recentReadingCutoff (mirrors iOS keepReading). */
    suspend fun keepReadingPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
        readDateAfter: java.time.Instant? = null,
    ): Paged<Book> {
        if (isLocal()) return localCatalog.keepReadingPage(page, size, libraryIds).toUiBookPage()
        val api = listSearchApi() ?: return Paged(emptyList(), false)
        val condition = combinedCondition(
            listOfNotNull(
                leafCondition("readStatus", "is", "IN_PROGRESS"),
                readDateAfter?.let { dateLeafCondition("readDate", "after", it.toString()) },
                libraryIds?.takeIf { it.isNotEmpty() }?.let(::libraryCondition),
            ),
        )
        val result = api.books(
            searchBody(condition = condition),
            page = page,
            size = size,
            sort = listOf("readProgress.readDate,desc"),
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toBookPage()
    }

    /** Recently read books paged (readStatus READ, sort readProgress.readDate,desc; mirrors iOS recentlyReadBooks). */
    suspend fun recentlyReadBooksPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
    ): Paged<Book> {
        if (isLocal()) return localCatalog.recentlyReadPage(page, size, libraryIds).toUiBookPage()
        val api = listSearchApi() ?: return Paged(emptyList(), false)
        val condition = combinedCondition(
            listOfNotNull(
                leafCondition("readStatus", "is", "READ"),
                libraryIds?.takeIf { it.isNotEmpty() }?.let(::libraryCondition),
            ),
        )
        val result = api.books(
            searchBody(condition = condition),
            page = page,
            size = size,
            sort = listOf("readProgress.readDate,desc"),
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toBookPage()
    }

    /** Recently released books paged (releaseDate after(now-1month), sort metadata.releaseDate,desc; mirrors iOS recentlyReleasedBooks). */
    suspend fun recentlyReleasedBooksPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
    ): Paged<Book> {
        // No local release dates: the section stays empty rather than inventing them.
        if (isLocal()) return Paged(emptyList(), false)
        val api = listSearchApi() ?: return Paged(emptyList(), false)
        val after = java.time.ZonedDateTime.now().minusMonths(1)
        val condition = combinedCondition(
            listOfNotNull(
                dateLeafCondition(
                    "releaseDate", "after",
                    after.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                ),
                libraryIds?.takeIf { it.isNotEmpty() }?.let(::libraryCondition),
            ),
        )
        val result = api.books(
            searchBody(condition = condition),
            page = page,
            size = size,
            sort = listOf("metadata.releaseDate,desc"),
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toBookPage()
    }

    /** On-deck (to read) paged. */
    suspend fun onDeckPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
    ): Paged<Book> {
        if (isLocal()) return localCatalog.onDeckPage(page, size, libraryIds).toUiBookPage()
        val api = sessionManager.clients.value?.books ?: return Paged(emptyList(), false)
        val result = api.getBooksOnDeck(
            libraryId = libraryIds?.takeIf { it.isNotEmpty() },
            page = page,
            size = size,
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toBookPage()
    }

    /** Recently added books paged (with a library scope it switches to POST books/list + createdDate desc, same as iOS). */
    suspend fun latestBooksPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
    ): Paged<Book> {
        if (isLocal()) return localCatalog.recentlyAddedPage(page, size, libraryIds).toUiBookPage()
        if (libraryIds.isNullOrEmpty()) {
            val api = sessionManager.clients.value?.books ?: return Paged(emptyList(), false)
            val result = api.getBooksLatest(page = page, size = size).awaitBodyOrThrow()
                ?: return Paged(emptyList(), false)
            return result.toBookPage()
        }
        val api = listSearchApi() ?: return Paged(emptyList(), false)
        val result = api.books(
            searchBody(condition = libraryCondition(libraryIds)),
            page = page,
            size = size,
            sort = listOf("createdDate,desc"),
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toBookPage()
    }

    /** Recently added series paged (GET /series/new; mirrors iOS recentlyAddedSeries — not latest). */
    suspend fun latestSeriesPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
    ): Paged<Series> {
        if (isLocal()) return localCatalog.newlyAddedSeries(page, size, libraryIds).toUiSeriesPage()
        val api = sessionManager.clients.value?.series ?: return Paged(emptyList(), false)
        val result = api.getSeriesNew(
            libraryId = libraryIds?.takeIf { it.isNotEmpty() },
            page = page,
            size = size,
            // Mirrors iOS: exclude oneshot one-shots
            oneshot = false,
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toSeriesPage()
    }

    /** Recently updated series paged (GET /series/updated). */
    suspend fun recentlyUpdatedSeriesPage(
        page: Int = 0,
        size: Int = 50,
        libraryIds: List<String>? = null,
    ): Paged<Series> {
        if (isLocal()) return localCatalog.recentlyUpdatedSeries(page, size, libraryIds).toUiSeriesPage()
        val api = sessionManager.clients.value?.series ?: return Paged(emptyList(), false)
        val result = api.getSeriesUpdated(
            libraryId = libraryIds?.takeIf { it.isNotEmpty() },
            page = page,
            size = size,
            // Mirrors iOS: exclude oneshot one-shots
            oneshot = false,
        ).awaitBodyOrThrow() ?: return Paged(emptyList(), false)
        return result.toSeriesPage()
    }

    // ---- Library browse filters (BrowseOptionsSheet → POST handwritten conditions, mirrors iOS buildCondition) ----

    /** Series browse: server filters first, then a cursor-based local download filter when requested. */
    suspend fun browseSeriesPage(
        libraryIds: List<String>?,
        options: BrowseOptions,
        page: Int = 0,
        size: Int = 50,
        extraConditions: List<JsonObject> = emptyList(),
        sortOverride: List<String>? = null,
        unpaged: Boolean? = null,
    ): Paged<Series>? {
        val source = downloadSourceKey("series", libraryIds, extraConditions, sortOverride, unpaged)
        return downloadFilteredSeries(
            source = source,
            options = options,
            page = page,
            size = size,
            targetCount = if (unpaged == true) Int.MAX_VALUE else size,
            fetchPage = { at, count ->
                browseSeriesDtoPage(libraryIds, options, at, count, extraConditions, sortOverride, unpaged)
            },
        )?.toUiSeriesPage()
    }

    private suspend fun browseSeriesDtoPage(
        libraryIds: List<String>?,
        options: BrowseOptions,
        page: Int,
        size: Int,
        extraConditions: List<JsonObject>,
        sortOverride: List<String>?,
        unpaged: Boolean?,
    ): Paged<SeriesDto>? {
        if (isLocal()) {
            extraConditions.conditionValue("collectionId")?.let { collectionId ->
                return localCatalog.collectionSeries(
                    collectionId,
                    page = page,
                    size = size,
                    unpaged = unpaged == true,
                    options = options,
                )
            }
            return localCatalog.seriesPage(page, size, options, libraryIds = libraryIds)
        }
        val api = listSearchApi() ?: return null
        val body = searchBody(
            condition = combinedCondition(seriesConditions(libraryIds, options) + extraConditions),
        )
        val result = api.series(
            body,
            page = page,
            size = size,
            sort = sortOverride ?: seriesSort(options),
            unpaged = unpaged,
        ).awaitBodyOrThrow() ?: return null
        return result.toDtoSeriesPage()
    }

    /** Book browse: server filters first, then a cursor-based local download filter when requested. */
    suspend fun browseBooksPage(
        libraryIds: List<String>?,
        options: BrowseOptions,
        page: Int = 0,
        size: Int = 50,
        extraConditions: List<JsonObject> = emptyList(),
        sortOverride: List<String>? = null,
        unpaged: Boolean? = null,
    ): Paged<Book>? {
        val source = downloadSourceKey("books", libraryIds, extraConditions, sortOverride, unpaged)
        return downloadFilteredBooks(
            source = source,
            options = options,
            page = page,
            size = size,
            targetCount = if (unpaged == true) Int.MAX_VALUE else size,
            fetchPage = { at, count ->
                browseBooksDtoPage(libraryIds, options, at, count, extraConditions, sortOverride, unpaged)
            },
        )?.toUiBookPage()
    }

    private suspend fun browseBooksDtoPage(
        libraryIds: List<String>?,
        options: BrowseOptions,
        page: Int,
        size: Int,
        extraConditions: List<JsonObject>,
        sortOverride: List<String>?,
        unpaged: Boolean?,
    ): Paged<BookDto>? {
        if (isLocal()) {
            extraConditions.conditionValue("readListId")?.let { readListId ->
                return localCatalog.readListBooks(
                    readListId,
                    page = page,
                    size = size,
                    unpaged = unpaged == true,
                    options = options,
                )
            }
            val localSize = if (unpaged == true) Int.MAX_VALUE else size
            return localCatalog.booksPage(
                page,
                localSize,
                options,
                seriesId = extraConditions.seriesIdCondition(),
                libraryIds = libraryIds,
            )
        }
        val api = listSearchApi() ?: return null
        val body = searchBody(
            condition = combinedCondition(bookConditions(libraryIds, options) + extraConditions),
        )
        val result = api.books(
            body,
            page = page,
            size = size,
            sort = sortOverride ?: bookSort(options),
            unpaged = unpaged,
        ).awaitBodyOrThrow() ?: return null
        return result.toDtoBookPage()
    }

    /** Shared by SmartListRepository's private book endpoint. */
    suspend fun downloadFilteredBooks(
        source: String,
        options: BrowseOptions,
        page: Int,
        size: Int,
        targetCount: Int = size,
        fetchPage: suspend (page: Int, size: Int) -> Paged<BookDto>?,
    ): Paged<BookDto>? {
        if (options.downloadFilter == BrowseDownloadFilter.All || isLocal()) return fetchPage(page, size)
        val key = DownloadQueryKey(source, options)
        return downloadFilterMutex.withLock {
            val previous = bookDownloadCursors[key]
            val start = if (page == 0) {
                previous?.copy(nextPage = 0, reachedEnd = false) ?: DownloadFilteredScanCursor()
            } else {
                previous ?: DownloadFilteredScanCursor()
            }
            val covered = if (page == 0) previous?.nextPage ?: 0 else 0
            try {
                val (items, cursor) = DownloadFilteredRemoteScanner.scan(
                    cursor = start,
                    coveredPages = covered,
                    targetCount = targetCount,
                    fetchPage = { at, count -> fetchPage(at, count) ?: throw DownloadPageUnavailable() },
                    matching = { items ->
                        val index = downloadRepository.downloadedIndex.value
                        items.filter { bookDownloadMatches(it.id, index, options.downloadFilter) }
                    },
                )
                bookDownloadCursors[key] = cursor
                Paged(items, hasMore = cursor.hasMore, totalElements = null)
            } catch (_: DownloadPageUnavailable) {
                null
            }
        }
    }

    /** Shared by SmartListRepository's private series endpoint. */
    suspend fun downloadFilteredSeries(
        source: String,
        options: BrowseOptions,
        page: Int,
        size: Int,
        targetCount: Int = size,
        fetchPage: suspend (page: Int, size: Int) -> Paged<SeriesDto>?,
    ): Paged<SeriesDto>? {
        if (options.downloadFilter == BrowseDownloadFilter.All || isLocal()) return fetchPage(page, size)
        val key = DownloadQueryKey(source, options)
        return downloadFilterMutex.withLock {
            val previous = seriesDownloadCursors[key]
            val start = if (page == 0) {
                previous?.copy(nextPage = 0, reachedEnd = false) ?: DownloadFilteredScanCursor()
            } else {
                previous ?: DownloadFilteredScanCursor()
            }
            val covered = if (page == 0) previous?.nextPage ?: 0 else 0
            try {
                val (items, cursor) = DownloadFilteredRemoteScanner.scan(
                    cursor = start,
                    coveredPages = covered,
                    targetCount = targetCount,
                    fetchPage = { at, count -> fetchPage(at, count) ?: throw DownloadPageUnavailable() },
                    matching = { items ->
                        val index = downloadRepository.downloadedIndex.value
                        items.filter { seriesDownloadMatches(it.id, index, options.downloadFilter) }
                    },
                )
                seriesDownloadCursors[key] = cursor
                Paged(items, hasMore = cursor.hasMore, totalElements = null)
            } catch (_: DownloadPageUnavailable) {
                null
            }
        }
    }

    private fun downloadSourceKey(
        kind: String,
        libraryIds: List<String>?,
        extraConditions: List<JsonObject>,
        sortOverride: List<String>?,
        unpaged: Boolean?,
    ): String = buildString {
        append(sessionManager.clients.value?.cacheNamespace.orEmpty())
        append('|').append(kind)
        append('|').append(libraryIds.orEmpty().joinToString(","))
        append('|').append(extraConditions)
        append('|').append(sortOverride)
        append('|').append(unpaged)
    }

    private class DownloadPageUnavailable : RuntimeException()

    /** Public sort mapping shared by ordinary list queries and smart-list overlay queries. */
    fun bookSortQuery(options: BrowseOptions): List<String> = bookSort(options)

    /** Public sort mapping shared by ordinary list queries and smart-list overlay queries. */
    fun seriesSortQuery(options: BrowseOptions): List<String> = seriesSort(options)

    /** Book filter conditions (condition keys and operators mirror iOS BookSearch.buildCondition). */
    private fun bookConditions(
        libraryIds: List<String>?,
        options: BrowseOptions,
    ): List<JsonObject> {
        val conditions = mutableListOf<JsonObject>()
        libraryIds?.takeIf { it.isNotEmpty() }?.let { conditions += libraryCondition(it) }
        conditions += readStatusConditions(options)
        if (options.oneshot == TriState.Include) {
            conditions += flagLeafCondition("oneShot", "isTrue")
        }
        if (options.oneshot == TriState.Exclude) {
            conditions += flagLeafCondition("oneShot", "isFalse")
        }
        if (options.deleted == TriState.Include) {
            conditions += flagLeafCondition("deleted", "isTrue")
        }
        if (options.deleted == TriState.Exclude) {
            conditions += flagLeafCondition("deleted", "isFalse")
        }
        if (options.authors.isNotEmpty()) {
            val authorLeaves = options.authors.map(::authorCondition)
            conditions += if (options.authorLogicAnd) {
                allOfCondition(authorLeaves)
            } else {
                anyOfCondition(authorLeaves)
            }
        }
        tagCondition(options)?.let { conditions += it }
        notableEntitiesCondition(options)?.let { conditions += it }
        return conditions
    }

    /** Series filter conditions (the author key matches series too: author is both a book and a
     *  series condition on the server; other keys match the book ones; series-specific metadata
     *  dimensions mirror the original SeriesSearch). */
    private fun seriesConditions(
        libraryIds: List<String>?,
        options: BrowseOptions,
    ): List<JsonObject> {
        val conditions = mutableListOf<JsonObject>()
        libraryIds?.takeIf { it.isNotEmpty() }?.let { conditions += libraryCondition(it) }
        conditions += readStatusConditions(options)
        if (options.oneshot == TriState.Include) {
            conditions += flagLeafCondition("oneShot", "isTrue")
        }
        if (options.oneshot == TriState.Exclude) {
            conditions += flagLeafCondition("oneShot", "isFalse")
        }
        if (options.deleted == TriState.Include) {
            conditions += flagLeafCondition("deleted", "isTrue")
        }
        if (options.deleted == TriState.Exclude) {
            conditions += flagLeafCondition("deleted", "isFalse")
        }
        // Completed flag (series only; mirrors completeFilter of SeriesBrowseOptions)
        if (options.complete == TriState.Include) {
            conditions += flagLeafCondition("complete", "isTrue")
        }
        if (options.complete == TriState.Exclude) {
            conditions += flagLeafCondition("complete", "isFalse")
        }
        if (options.authors.isNotEmpty()) {
            val authorLeaves = options.authors.map(::authorCondition)
            conditions += if (options.authorLogicAnd) {
                allOfCondition(authorLeaves)
            } else {
                anyOfCondition(authorLeaves)
            }
        }
        tagCondition(options)?.let { conditions += it }
        // Series metadata dimensions use their default ALL logic, matching iOS MetadataFilterConfig
        // (the current Android sheet does not expose per-dimension ANY overrides).
        if (options.publishers.isNotEmpty()) {
            conditions += allOfCondition(options.publishers.map { leafCondition("publisher", "is", it) })
        }
        if (options.genres.isNotEmpty()) {
            conditions += allOfCondition(options.genres.map { leafCondition("genre", "is", it) })
        }
        if (options.ageRatings.isNotEmpty()) {
            conditions += allOfCondition(options.ageRatings.mapNotNull(::ageRatingCondition))
        }
        if (options.languages.isNotEmpty()) {
            conditions += allOfCondition(options.languages.map { leafCondition("language", "is", it) })
        }
        val releaseYears = options.releaseYears.mapNotNull { it.trim().toIntOrNull() }
        if (releaseYears.isNotEmpty()) {
            conditions += allOfCondition(releaseYears.map(::releaseYearCondition))
        }
        // Series status: included statuses are one ∧/∨ group, excluded ones share the same wrapper
        // (mirrors includeSeriesStatuses / excludeSeriesStatuses + seriesStatusLogic)
        if (options.seriesStatuses.isNotEmpty()) {
            val leaves = options.seriesStatuses.map { leafCondition("seriesStatus", "is", it.apiName) }
            conditions += if (options.seriesStatusAllMatch) allOfCondition(leaves) else anyOfCondition(leaves)
        }
        if (options.excludedSeriesStatuses.isNotEmpty()) {
            val leaves = options.excludedSeriesStatuses.map { leafCondition("seriesStatus", "isNot", it.apiName) }
            conditions += if (options.seriesStatusAllMatch) allOfCondition(leaves) else anyOfCondition(leaves)
        }
        notableEntitiesCondition(options)?.let { conditions += it }
        return conditions
    }

    /** Notable entity condition: one notableEntity is {kind,name} leaf per entity; ∧ = allOf, ∨ = anyOf (mirrors the original notableEntities branch). */
    private fun notableEntitiesCondition(options: BrowseOptions): JsonObject? {
        if (options.notableEntities.isEmpty()) return null
        val leaves = options.notableEntities.map { notableEntityCondition(it.kind, it.name) }
        return if (options.notableEntitiesAllMatch) allOfCondition(leaves) else anyOfCondition(leaves)
    }

    /** Read-status condition: included statuses become anyOf is, excluded ones each get an isNot (mirrors the original). */
    private fun readStatusConditions(options: BrowseOptions): List<JsonObject> {
        val includes = options.readStatuses
            .filterValues { it == TriState.Include }
            .keys
            .map { leafCondition("readStatus", "is", readStatusApiName(it)) }
        val excludes = options.readStatuses
            .filterValues { it == TriState.Exclude }
            .keys
            .map { leafCondition("readStatus", "isNot", readStatusApiName(it)) }
        return listOfNotNull(combinedCondition(includes)) + excludes
    }

    /** ReadStatus → Komga API value (UNREAD/IN_PROGRESS/READ). */
    private fun readStatusApiName(status: com.kmworks.kmreader.data.ReadStatus): String =
        when (status) {
            com.kmworks.kmreader.data.ReadStatus.Unread -> "UNREAD"
            com.kmworks.kmreader.data.ReadStatus.InProgress -> "IN_PROGRESS"
            com.kmworks.kmreader.data.ReadStatus.Read -> "READ"
        }

    /** Tag condition: ∧ = allOf(tag is), ∨ = anyOf (mirrors the original tag branch). */
    private fun tagCondition(options: BrowseOptions): JsonObject? {
        if (options.tags.isEmpty()) return null
        val leaves = options.tags.map { leafCondition("tag", "is", it) }
        return if (options.tagLogicAnd) allOfCondition(leaves) else anyOfCondition(leaves)
    }

    /**
     * Book sort parameters (books/list), mirroring BookSortField of the original app. The 卷号 key
     * also decides the book order inside a series, so it sends a second sort parameter; older saved
     * tokens (number/title/…) still resolve to their current equivalent.
     */
    private fun bookSort(options: BrowseOptions): List<String> {
        val direction = if (options.sortAscending) "asc" else "desc"
        val field = when (options.sortField) {
            SortReadListOrder -> "readList.number"
            "series", "number" -> "series"
            "metadata.title", "title" -> "metadata.title"
            "createdDate", "created", "added_date" -> "createdDate"
            "lastModifiedDate", "lastModified", "updated_date" -> "lastModifiedDate"
            "metadata.releaseDate", "releaseDate", "release_date" -> "metadata.releaseDate"
            "readProgress.readDate" -> "readProgress.readDate"
            "fileSize", "file_size" -> "fileSize"
            "name" -> "name"
            "media.pagesCount", "pageCount", "page_count" -> "media.pagesCount"
            else -> "metadata.numberSort"
        }
        return if (field == "series") {
            listOf("series,$direction", "metadata.numberSort,$direction")
        } else {
            listOf("$field,$direction")
        }
    }

    /**
     * Series sort parameters (series/list), using the keys Komga's own web UI sends (sortSeries in
     * next-ui/src/types/sort.ts): an unknown token falls back to 标题 (the titleSort key), and the
     * tokens older builds persisted still resolve to their official key. The removed series plain
     * title field is normalized to titleSort upstream. 随机 carries no direction.
     */
    private fun seriesSort(options: BrowseOptions): List<String> {
        val direction = if (options.sortAscending) "asc" else "desc"
        val field = when (options.sortField) {
            SortCollectionOrder -> "collection.number"
            "metadata.titleSort", "titleSort", "title", "number" -> "metadata.titleSort"
            "name" -> "name"
            "createdDate", "created", "added_date" -> "createdDate"
            "lastModifiedDate", "lastModified", "updated_date" -> "lastModifiedDate"
            "readDate", "fileLastModified", "readProgress.readDate" -> "readDate"
            "booksMetadata.releaseDate", "metadata.releaseDate", "releaseDate", "release_date" ->
                "booksMetadata.releaseDate"
            "booksCount", "fileSize", "file_size", "media.pagesCount", "pageCount", "page_count" -> "booksCount"
            "random" -> "random"
            else -> "metadata.titleSort"
        }
        return if (field == "random") listOf("random") else listOf("$field,$direction")
    }

    /** Another page exists when the server says so: mirror iOS (`moreAvailable = !last`) instead of
     *  inferring from a full page, so a short page (filtered hits, index/page-size caps) never ends a list. */
    private fun moreAfter(last: Boolean?, itemCount: Int): Boolean = last != true && itemCount > 0

    private fun PageSeriesDto.toDtoSeriesPage(): Paged<SeriesDto> {
        val items = content.orEmpty()
        return Paged(items, hasMore = moreAfter(last, items.size), totalElements = totalElements)
    }

    private fun PageBookDto.toDtoBookPage(): Paged<BookDto> {
        val items = content.orEmpty()
        return Paged(items, hasMore = moreAfter(last, items.size), totalElements = totalElements)
    }

    private fun PageSeriesDto.toSeriesPage(): Paged<Series> {
        val items = content.orEmpty()
        return Paged(
            items.map { it.toUiSeries() },
            hasMore = moreAfter(last, items.size),
            totalElements = totalElements,
        )
    }

    private fun PageBookDto.toBookPage(): Paged<Book> {
        val items = content.orEmpty()
        return Paged(
            items.map { it.toUiBook() },
            hasMore = moreAfter(last, items.size),
            totalElements = totalElements,
        )
    }
}
