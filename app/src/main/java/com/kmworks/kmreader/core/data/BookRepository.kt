package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.BookSearch
import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import javax.inject.Inject
import javax.inject.Singleton

/** Book feeds (keep reading / on deck / latest / paged list); empty without a session. */
@Singleton
class BookRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val localCatalog: LocalCatalogRepository,
) {

    private val api get() = sessionManager.clients.value?.books

    private fun isLocal() = sessionManager.activeSession.value is ActiveSession.Local

    private fun listSearchApi(): ListSearchApi? =
        sessionManager.clients.value?.let { LocalApiFactory.create(it, ListSearchApi::class.java) }

    /** Thumbnail URL for a book id; null without a session. */
    fun thumbnailUrl(bookId: String): String? =
        sessionManager.clients.value?.bookThumbnailUrl(bookId)

    /** Books currently in progress, most recently read first
     *  (POST api/v1/books/list, condition readStatus is IN_PROGRESS, aligned with iOS
     *  DashboardSection.keepReading: sort readProgress.readDate,desc; kmrs servers may add
     *  a readDateAfter cutoff). */
    suspend fun keepReading(
        size: Int = 12,
        libraryIds: List<String>? = null,
        readDateAfter: java.time.Instant? = null,
    ): List<BookDto> {
        if (isLocal()) return localCatalog.keepReadingPage(size = size, libraryIds = libraryIds).items
        val api = listSearchApi() ?: return emptyList()
        val condition = combinedCondition(
            listOfNotNull(
                leafCondition("readStatus", "is", "IN_PROGRESS"),
                readDateAfter?.let { dateLeafCondition("readDate", "after", it.toString()) },
                libraryIds?.takeIf { it.isNotEmpty() }?.let(::libraryCondition),
            ),
        )
        return api.books(
            search = searchBody(condition = condition),
            size = size,
            sort = listOf("readProgress.readDate,desc"),
        ).awaitBody()?.content.orEmpty()
    }

    /** Books marked as read, most recently read first
     *  (POST api/v1/books/list, condition readStatus is READ; aligned with iOS
     *  DashboardSection.recentlyReadBooks). */
    suspend fun recentlyRead(size: Int = 12, libraryIds: List<String>? = null): List<BookDto> {
        if (isLocal()) return localCatalog.recentlyReadPage(size = size, libraryIds = libraryIds).items
        val api = listSearchApi() ?: return emptyList()
        val condition = combinedCondition(
            listOfNotNull(
                leafCondition("readStatus", "is", "READ"),
                libraryIds?.takeIf { it.isNotEmpty() }?.let(::libraryCondition),
            ),
        )
        return api.books(
            search = searchBody(condition = condition),
            size = size,
            sort = listOf("readProgress.readDate,desc"),
        ).awaitBody()?.content.orEmpty()
    }

    /** Books released within the last month
     *  (POST api/v1/books/list, condition releaseDate after(now-1 month);
     *  aligned with iOS DashboardSection.recentlyReleasedBooks). */
    suspend fun recentlyReleased(size: Int = 12, libraryIds: List<String>? = null): List<BookDto> {
        // A local import keeps no release date (ComicInfo carries a year at best), so this section is
        // genuinely empty on device instead of sneaking in something the metadata never said.
        if (isLocal()) return emptyList()
        val api = listSearchApi() ?: return emptyList()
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
        return api.books(
            search = searchBody(condition = condition),
            size = size,
            sort = listOf("metadata.releaseDate,desc"),
        ).awaitBody()?.content.orEmpty()
    }

    /** First unread book of series with at least one book read (GET api/v1/books/ondeck). */
    suspend fun onDeck(size: Int = 12, libraryIds: List<String>? = null): List<BookDto> {
        if (isLocal()) return localCatalog.onDeckPage(size = size, libraryIds = libraryIds).items
        val api = api ?: return emptyList()
        return api.getBooksOnDeck(
            libraryId = libraryIds?.takeIf { it.isNotEmpty() },
            size = size,
        ).awaitBody()?.content.orEmpty()
    }

    /** Newly added books. Scoped mode follows iOS DashboardSection: POST books/list sorted by createdDate. */
    suspend fun latest(size: Int = 12, libraryIds: List<String>? = null): List<BookDto> {
        if (isLocal()) return localCatalog.recentlyAddedPage(size = size, libraryIds = libraryIds).items
        if (libraryIds.isNullOrEmpty()) {
            val api = api ?: return emptyList()
            return api.getBooksLatest(size = size).awaitBody()?.content.orEmpty()
        }
        val api = listSearchApi() ?: return emptyList()
        return api.books(
            search = searchBody(condition = libraryCondition(libraryIds)),
            size = size,
            sort = listOf("createdDate,desc"),
        ).awaitBody()?.content.orEmpty()
    }

    /** Paged book list for the library grid (POST api/v1/books/list). */
    suspend fun list(
        page: Int = 0,
        size: Int = 60,
        sort: List<String> = listOf("metadata.numberSort,asc"),
    ): List<BookDto> {
        if (isLocal()) return localCatalog.booksPage(page = page, size = size).items
        val api = api ?: return emptyList()
        return api.getBooks(BookSearch(), page = page, size = size, sort = sort)
            .awaitBody()?.content.orEmpty()
    }
}
