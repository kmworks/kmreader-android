package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.BookPagesApi
import com.kmworks.kmreader.core.api.ReadlistBooksApi
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.epub.EpubManifestDto
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.network.SessionManager
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Path
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DIVINA manifest endpoint for page TOC parsing (iOS `BookService.getBookManifest`, which sends
 * `Accept: application/divina+json` — not `application/webpub+json`). Uses [EpubManifestDto] because
 * both profiles share `readingOrder`/`toc` and our link DTO keeps the `children` field that the
 * pinned OpenAPI `WPLinkDto` omits.
 */
interface ReaderTocManifestApi {
    @Headers("Accept: application/divina+json")
    @GET("api/v1/books/{bookId}/manifest")
    fun manifest(@Path("bookId") bookId: String): Call<EpubManifestDto>
}

/**
 * DIVINA reader page pipeline: page list + direct page/thumbnail URLs.
 *
 * ApiClients does not expose BookPagesApi (core/network is read-only); the service is built via
 * LocalApiFactory with the same session's authenticated OkHttpClient; URL composition follows ThumbnailUrls.
 *
 * Local books answer the same calls from the local catalog. Their pages have no URL at all — the
 * reader extracts each page from the managed file on demand — so [pageUrl] returns null for them and
 * the reader's own local branch takes over.
 */
@Singleton
class ReaderRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val localCatalog: LocalCatalogRepository,
) {

    private val clients get() = sessionManager.clients.value

    private fun api(): BookPagesApi? =
        clients?.let { LocalApiFactory.create(it, BookPagesApi::class.java) }

    /** Resolve the Komga book id from the UI stable id; null for sample books. */
    fun bookDtoId(stableId: Int): String? = DetailIdRegistry.bookDtoId(stableId)

    /** Page list (number/fileName/mediaType/width/height); empty on error or no session. */
    suspend fun pages(dtoId: String): List<PageDto> =
        if (LocalIds.isBook(dtoId)) {
            localCatalog.pages(dtoId)
        } else {
            api()?.getBookPages(dtoId)?.awaitBody().orEmpty()
        }

    /**
     * Server DIVINA manifest for book TOC parsing; null for local books, without a server client or
     * on failure. Callers must only pass a [dtoId] owned by the active server session.
     */
    suspend fun divinaManifest(dtoId: String): EpubManifestDto? {
        if (LocalIds.isBook(dtoId)) return null
        val currentClients = clients ?: return null
        val api = LocalApiFactory.create(currentClients, ReaderTocManifestApi::class.java)
        return runCatching { api.manifest(dtoId).awaitBody() }.getOrNull()
    }

    /** Full page image URL (1-based page number). Local pages are extracted, so they have none. */
    fun pageUrl(dtoId: String, pageNumber: Int): String? {
        if (LocalIds.isBook(dtoId)) return null
        return clients?.let { "${it.baseUrl}/api/v1/books/$dtoId/pages/$pageNumber" }
    }

    /** Page thumbnail URL (300px, for the thumbnail strip). */
    fun pageThumbnailUrl(dtoId: String, pageNumber: Int): String? {
        if (LocalIds.isBook(dtoId)) return null
        return clients?.let { "${it.baseUrl}/api/v1/books/$dtoId/pages/$pageNumber/thumbnail" }
    }

    /**
     * Previous/next sibling of a book (GET /books/{bookId}/previous|next, the same endpoints the
     * original resolves through BookService.getPreviousBook/getNextBook). The server answers without a
     * body when the series has no neighbour, so a missing side is null; a failed lookup (offline)
     * throws instead, which is what keeps the end page from claiming the series is finished.
     *
     * With a read-list id the read-list-scoped siblings are used instead
     * (GET /readlists/{id}/books/{bookId}/previous|next), so a book opened from a read list continues in
     * that list's order rather than in series order — the same switch the original makes when
     * ReaderContentService has a ReaderReadListContext.
     *
     * Null when there is no session yet.
     */
    suspend fun adjacentBooks(dtoId: String, readListId: String? = null): Pair<BookDto?, BookDto?>? {
        if (LocalIds.isBook(dtoId)) return localCatalog.adjacent(dtoId)
        val clients = clients ?: return null
        if (readListId != null) {
            val api = LocalApiFactory.create(clients, ReadlistBooksApi::class.java)
            val next = api.getBookSiblingNextInReadList(readListId, dtoId).awaitBodyResult().getOrThrow()
            val previous =
                api.getBookSiblingPreviousInReadList(readListId, dtoId).awaitBodyResult().getOrThrow()
            return previous to next
        }
        val books = clients.books
        val next = books.getBookSiblingNext(dtoId).awaitBodyResult().getOrThrow()
        val previous = books.getBookSiblingPrevious(dtoId).awaitBodyResult().getOrThrow()
        return previous to next
    }
}
