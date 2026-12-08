package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/**
 * Shared selection-mode book writes (the Android counterpart of iOS BookBatchActions).
 *
 * Screens own stable-id selection and presentation; this class owns the DTO-id request chain so a
 * partial failure has the same outcome and cache behavior on every surface.
 */
@Singleton
class BookBatchActions @Inject constructor(
    private val actionRepository: ActionRepository,
    private val imageCacheStore: ImageCacheStore,
    private val catalogCache: CatalogCache,
    private val sessionManager: SessionManager,
) {

    suspend fun mark(
        ids: List<String>,
        read: Boolean,
        controller: BatchOperationController,
    ): BatchOperationOutcome = runForCurrentSession(ids, controller) { bookDtoId ->
        if (read) {
            actionRepository.markBookReadOrThrow(bookDtoId)
        } else {
            actionRepository.markBookUnreadOrThrow(bookDtoId)
        }
    }

    suspend fun updateMetadata(
        ids: List<String>,
        bodies: Map<String, JsonObject>,
        controller: BatchOperationController,
    ): BatchOperationOutcome {
        // An unchanged book has an empty patch and needs no request, matching the iOS dirty-field filter.
        val changedIds = ids.filter { bodies[it]?.isEmpty() == false }
        return runForCurrentSession(changedIds, controller) { bookDtoId ->
            actionRepository.updateBookMetadataOrThrow(bookDtoId, bodies.getValue(bookDtoId))
        }
    }

    suspend fun deleteFiles(
        ids: List<String>,
        controller: BatchOperationController,
    ): BatchOperationOutcome {
        val session = sessionManager.clients.value
        return runForCurrentSession(ids, controller) { bookDtoId ->
            // Page URLs must be purged before the server removes the page list. Failure is best-effort:
            // leaving an evictable cache entry is safer than refusing to delete the server file.
            runCleanup("clear cached pages for $bookDtoId") {
                imageCacheStore.clearBookPages(bookDtoId)
            }
            // Cache cleanup fetched the page list and may have suspended through an account switch.
            // Recheck immediately before the destructive request; checking only at item start is not enough.
            if (sessionManager.clients.value !== session) {
                throw IllegalStateException("Active server changed before the book delete")
            }
            actionRepository.deleteBookOrThrow(bookDtoId)
            // The server delete has already succeeded. A Room failure must not put this id back into the
            // retry selection, where a second delete would be both incorrect and likely to fail.
            runCleanup("remove cached book $bookDtoId") {
                catalogCache.deleteBook(bookDtoId, session?.cacheNamespace)
            }
        }
    }

    private suspend fun runForCurrentSession(
        ids: List<String>,
        controller: BatchOperationController,
        operation: suspend (String) -> Unit,
    ): BatchOperationOutcome {
        val session = sessionManager.clients.value
        return controller.run(ids) { id ->
            // A server switch must not send the remaining old-server ids to the newly active account.
            if (sessionManager.clients.value !== session) {
                throw IllegalStateException("Active server changed during the book batch")
            }
            operation(id)
        }
    }

    private suspend fun runCleanup(description: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Batch", "Failed to $description", e)
        }
    }
}
