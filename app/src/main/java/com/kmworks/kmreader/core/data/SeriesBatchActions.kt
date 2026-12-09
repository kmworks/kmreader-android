package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.komf.KomfJobState
import com.kmworks.kmreader.core.komf.KomfRepository
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Shared selection-mode series writes; mirrors the request/outcome ownership of iOS SeriesBatchActions. */
@Singleton
class SeriesBatchActions @Inject constructor(
    private val actionRepository: ActionRepository,
    private val catalogCache: CatalogCache,
    private val sessionManager: SessionManager,
    private val komfRepository: KomfRepository,
    private val contentChangeBus: ContentChangeBus,
    private val appScope: CoroutineScope,
) {

    suspend fun mark(
        ids: List<String>,
        read: Boolean,
        controller: BatchOperationController,
    ): BatchOperationOutcome = runForCurrentSession(ids, controller) { seriesDtoId ->
        if (read) {
            actionRepository.markSeriesReadOrThrow(seriesDtoId)
        } else {
            actionRepository.markSeriesUnreadOrThrow(seriesDtoId)
        }
    }

    suspend fun updateMetadata(
        ids: List<String>,
        body: JsonObject,
        controller: BatchOperationController,
    ): BatchOperationOutcome = runForCurrentSession(ids, controller) { seriesDtoId ->
        actionRepository.updateSeriesMetadataOrThrow(seriesDtoId, body)
    }

    /**
     * Submit one komf job per selected series, then track jobs independently of the batch progress.
     * Waiting for every metadata job to finish would leave completed/total stuck on submitted work
     * for minutes; iOS likewise treats a successful submission as the per-item operation result.
     */
    suspend fun matchWithKomf(
        ids: List<String>,
        controller: BatchOperationController,
        onJobEvent: (String, KomfJobState) -> Unit = { _, _ -> },
    ): BatchOperationOutcome = runForCurrentSession(ids, controller) { seriesDtoId ->
        val clients = sessionManager.clients.value
            ?: throw IllegalStateException("No active server session")
        val series = clients.series.getSeriesById(seriesDtoId).awaitBodyOrThrow()
            ?: throw IllegalStateException("Series $seriesDtoId was not found")
        if (sessionManager.clients.value !== clients) {
            throw IllegalStateException("Active server changed before komf submission")
        }
        val jobId = komfRepository.matchOrThrow(series.libraryId, seriesDtoId, clients)
        trackKomfJob(jobId, seriesDtoId, clients, onJobEvent)
    }

    private suspend fun runForCurrentSession(
        ids: List<String>,
        controller: BatchOperationController,
        operation: suspend (String) -> Unit,
    ): BatchOperationOutcome {
        val session = sessionManager.clients.value
        return controller.run(ids) { id ->
            if (sessionManager.clients.value !== session) {
                throw IllegalStateException("Active server changed during the series batch")
            }
            operation(id)
        }
    }

    private fun trackKomfJob(
        jobId: String,
        seriesDtoId: String,
        clients: ApiClients,
        onJobEvent: (String, KomfJobState) -> Unit,
    ) {
        appScope.launch {
            komfRepository.trackJob(jobId, clients).collect { state ->
                when (state) {
                    KomfJobState.Completed, KomfJobState.TimedOut -> {
                        if (sessionManager.clients.value === clients) {
                            contentChangeBus.notify(
                                seriesChanged(listOf(seriesDtoId), ContentChangeKind.MetadataChanged),
                            )
                        }
                    }
                    KomfJobState.Running -> Unit
                    is KomfJobState.Failed -> {
                        AppLog.w("Batch", "komf job $jobId failed for series $seriesDtoId")
                    }
                }
                if (state != KomfJobState.Running) onJobEvent(seriesDtoId, state)
            }
        }
    }

    suspend fun deleteFiles(
        ids: List<String>,
        controller: BatchOperationController,
    ): BatchOperationOutcome {
        val session = sessionManager.clients.value
        return runForCurrentSession(ids, controller) { seriesDtoId ->
            actionRepository.deleteSeriesOrThrow(seriesDtoId)
            // Series page images have no book-id side index and are left to normal cache eviction; the
            // shaped catalog row belongs to the submitting session, even if the active account changes now.
            try {
                catalogCache.deleteSeries(seriesDtoId, session?.cacheNamespace)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Batch", "Failed to remove cached series $seriesDtoId", e)
            }
        }
    }
}
