package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonObject

/**
 * Smart list repository (kmrs private endpoint).
 * Capability gating: stock Komga has no such endpoint and answers 404 — list queries always return empty on
 * failure (the caller hides the section instead of erroring); single-item/content queries return null/empty
 * and the UI falls back to fake data.
 */
@Singleton
class SmartListRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val searchRepository: SearchRepository,
    private val contentChangeBus: ContentChangeBus,
) {

    fun smartListDtoId(stableId: Int): String? = DetailIdRegistry.smartListDtoId(stableId)

    fun smartListThumbnailUrl(smartListId: String): String? =
        sessionManager.clients.value?.smartListThumbnailUrl(smartListId)

    fun bookThumbnailUrl(bookId: String): String? =
        sessionManager.clients.value?.bookThumbnailUrl(bookId)

    fun seriesThumbnailUrl(seriesId: String): String? =
        sessionManager.clients.value?.seriesThumbnailUrl(seriesId)

    /**
     * One page of smart lists; HTTP errors (404 etc. — capability missing on stock Komga) return an
     * empty page so the caller hides the section, while network/decode failures RETHROW so the
     * caller keeps its cached lists instead of overwriting them with a fake empty page.
     */
    suspend fun smartListsPage(page: Int, size: Int): Paged<SmartListDto> {
        val api = sessionManager.clients.value?.smartLists ?: return Paged(emptyList(), hasMore = false)
        val body = try {
            api.getSmartLists(page = page, size = size).awaitBodyOrThrow()
        } catch (e: retrofit2.HttpException) {
            return Paged(emptyList(), hasMore = false)
        }
        val items = body?.content.orEmpty()
        items.forEach { DetailIdRegistry.registerSmartList(StableIds.smartList(it.id), it.id) }
        return Paged(items, hasMore = items.size >= size && body?.last != true)
    }

    suspend fun smartListDetail(dtoId: String): SmartListDto? {
        val api = sessionManager.clients.value?.smartLists ?: return null
        return api.getSmartList(dtoId).awaitBody()
            ?.also { DetailIdRegistry.registerSmartList(StableIds.smartList(it.id), it.id) }
    }

    /** Matched books. The body is only a page-level overlay; the endpoint ANDs it with the stored filter. */
    suspend fun smartListBooks(
        dtoId: String,
        options: BrowseOptions,
        page: Int = 0,
        size: Int = 50,
    ): Paged<BookDto> {
        val api = sessionManager.clients.value?.smartLists ?: return Paged(emptyList(), hasMore = false)
        val overlay = SmartListFilterMapper.searchDocument(
            contentType = BrowseContentType.Books,
            options = options,
            libraryIds = emptyList(),
            fullTextSearch = "",
        )
        return searchRepository.downloadFilteredBooks(
            source = "${sessionManager.clients.value?.cacheNamespace.orEmpty()}:smart-books:$dtoId",
            options = options,
            page = page,
            size = size,
            fetchPage = { at, count ->
                val body = api.getSmartListBooks(
                    id = dtoId,
                    search = overlay,
                    page = at,
                    size = count,
                    sort = searchRepository.bookSortQuery(options),
                ).awaitBody()
                val items = body?.content.orEmpty()
                Paged(items, hasMore = items.size >= count && body?.last != true)
            },
        ) ?: Paged(emptyList(), hasMore = false)
    }

    /** Matched series; page-level conditions use the same builder as SmartListEditSheet. */
    suspend fun smartListSeries(
        dtoId: String,
        options: BrowseOptions,
        page: Int = 0,
        size: Int = 50,
    ): Paged<SeriesDto> {
        val api = sessionManager.clients.value?.smartLists ?: return Paged(emptyList(), hasMore = false)
        val overlay = SmartListFilterMapper.searchDocument(
            contentType = BrowseContentType.Series,
            options = options,
            libraryIds = emptyList(),
            fullTextSearch = "",
        )
        return searchRepository.downloadFilteredSeries(
            source = "${sessionManager.clients.value?.cacheNamespace.orEmpty()}:smart-series:$dtoId",
            options = options,
            page = page,
            size = size,
            fetchPage = { at, count ->
                val body = api.getSmartListSeries(
                    id = dtoId,
                    search = overlay,
                    page = at,
                    size = count,
                    sort = searchRepository.seriesSortQuery(options),
                ).awaitBody()
                val items = body?.content.orEmpty()
                Paged(items, hasMore = items.size >= count && body?.last != true)
            },
        ) ?: Paged(emptyList(), hasMore = false)
    }

    /** Create (target: BOOK | SERIES). Sharing fields are admin-only and left null for regular users. */
    suspend fun createSmartList(
        name: String,
        summary: String,
        target: String,
        search: JsonObject,
        visibility: String? = null,
        sharedWithUserIds: List<String>? = null,
    ): SmartListDto? {
        val api = sessionManager.clients.value?.smartLists ?: return null
        return api.createSmartList(
            SmartListCreateDto(
                name = name,
                summary = summary,
                target = target,
                search = search,
                visibility = visibility,
                sharedWithUserIds = sharedWithUserIds,
            ),
        ).awaitBody()?.also {
            DetailIdRegistry.registerSmartList(StableIds.smartList(it.id), it.id)
            contentChangeBus.notify(smartListsChanged(listOf(it.id), ContentChangeKind.Created))
        }
    }

    /** Update name/summary/criteria/sharing; null fields are omitted so existing server values survive. */
    suspend fun updateSmartList(
        dtoId: String,
        name: String,
        summary: String,
        search: JsonObject?,
        visibility: String? = null,
        sharedWithUserIds: List<String>? = null,
    ): Boolean {
        val api = sessionManager.clients.value?.smartLists ?: return false
        val ok = api.updateSmartList(
            id = dtoId,
            body = SmartListUpdateDto(
                name = name,
                summary = summary,
                search = search,
                visibility = visibility,
                sharedWithUserIds = sharedWithUserIds,
            ),
        ).awaitSuccess()
        if (ok) contentChangeBus.notify(smartListsChanged(listOf(dtoId), ContentChangeKind.MetadataChanged))
        return ok
    }

    suspend fun deleteSmartList(dtoId: String): Boolean {
        val api = sessionManager.clients.value?.smartLists ?: return false
        val ok = api.deleteSmartList(dtoId).awaitSuccess()
        if (ok) contentChangeBus.notify(smartListsChanged(listOf(dtoId), ContentChangeKind.Deleted))
        return ok
    }

    /** Pickable share targets; empty without a session or for non-admins (the endpoint is admin-only). */
    suspend fun shareTargets(): List<SmartListShareTargetDto> {
        val api = sessionManager.clients.value?.smartLists ?: return emptyList()
        return api.getSmartListShareTargets().awaitBody().orEmpty()
    }
}
