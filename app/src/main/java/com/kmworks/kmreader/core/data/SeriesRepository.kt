package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.api.model.SeriesSearch
import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import javax.inject.Inject
import javax.inject.Singleton

/** Series feeds (latest / new / updated / paged list); empty without a session. */
@Singleton
class SeriesRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val localCatalog: LocalCatalogRepository,
) {

    private val api get() = sessionManager.clients.value?.series

    private fun isLocal() = sessionManager.activeSession.value is ActiveSession.Local

    /** Thumbnail URL for a series id; null without a session (local covers come from the registry). */
    fun thumbnailUrl(seriesId: String): String? =
        sessionManager.clients.value?.seriesThumbnailUrl(seriesId)

    /** Newly added series (GET api/v1/series/new). */
    suspend fun newlyAdded(size: Int = 12, libraryIds: List<String>? = null): List<SeriesDto> {
        if (isLocal()) return localCatalog.newlyAddedSeries(size = size, libraryIds = libraryIds).items
        val api = api ?: return emptyList()
        return api.getSeriesNew(
            libraryId = libraryIds?.takeIf { it.isNotEmpty() },
            size = size,
            // Mirrors iOS SeriesService.getNewSeries: exclude oneshot one-shots
            oneshot = false,
        ).awaitBody()?.content.orEmpty()
    }

    /** Recently updated (not newly added) series (GET api/v1/series/updated). */
    suspend fun recentlyUpdated(size: Int = 12, libraryIds: List<String>? = null): List<SeriesDto> {
        if (isLocal()) return localCatalog.recentlyUpdatedSeries(size = size, libraryIds = libraryIds).items
        val api = api ?: return emptyList()
        return api.getSeriesUpdated(
            libraryId = libraryIds?.takeIf { it.isNotEmpty() },
            size = size,
            // Mirrors iOS SeriesService.getUpdatedSeries: exclude oneshot one-shots
            oneshot = false,
        ).awaitBody()?.content.orEmpty()
    }

    /** Paged series list for the library grid (POST api/v1/series/list). */
    suspend fun list(
        page: Int = 0,
        size: Int = 60,
        sort: List<String> = listOf("metadata.titleSort,asc"),
    ): List<SeriesDto> {
        if (isLocal()) return localCatalog.seriesPage(page = page, size = size).items
        val api = api ?: return emptyList()
        return api.getSeries(SeriesSearch(), page = page, size = size, sort = sort)
            .awaitBody()?.content.orEmpty()
    }
}
