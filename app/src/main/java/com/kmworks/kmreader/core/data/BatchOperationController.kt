package com.kmworks.kmreader.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/** Progress of the active batch, or the final progress of the batch that most recently ran. */
data class BatchOperationState(
    val completedCount: Int = 0,
    val totalCount: Int = 0,
    val isRunning: Boolean = false,
)

/** Per-id results let callers retry only the writes that did not happen. */
data class BatchOperationOutcome(
    val succeeded: List<String> = emptyList(),
    val failed: List<String> = emptyList(),
    val firstError: Throwable? = null,
    val totalCount: Int = 0,
)

/**
 * Executes selected DTO ids one at a time, mirroring iOS `BatchOperationController`.
 *
 * Selection batches can be large, so launching one request per id would create an avoidable burst of client and
 * server work and make completion order nondeterministic. The per-id outcome is equally important: a failed item
 * does not undo earlier writes, and retaining [BatchOperationOutcome.failed] lets the caller retry those ids without
 * repeating mutations that already succeeded.
 */
class BatchOperationController {

    private val runMutex = Mutex()
    private val _state = MutableStateFlow(BatchOperationState())

    val state: StateFlow<BatchOperationState> = _state.asStateFlow()

    /**
     * Runs [operation] strictly sequentially for each id, continuing after ordinary item failures.
     *
     * An overlapping call is rejected without suspending: all of its ids are returned as failed, with no item error,
     * and it neither invokes its operation nor changes the active run's progress. Cancellation is control flow, not
     * an item failure; it stops the remaining ids, clears `isRunning`, and is rethrown to the caller.
     */
    suspend fun run(
        ids: List<String>,
        operation: suspend (String) -> Unit,
    ): BatchOperationOutcome {
        // Snapshot caller-owned collections before the first suspension so progress and results describe one batch.
        val batchIds = ids.toList()
        if (!runMutex.tryLock()) {
            return BatchOperationOutcome(
                failed = batchIds,
                totalCount = batchIds.size,
            )
        }

        try {
            _state.value = BatchOperationState(
                totalCount = batchIds.size,
                isRunning = true,
            )
            val succeeded = mutableListOf<String>()
            val failed = mutableListOf<String>()
            var firstError: Throwable? = null

            for ((index, id) in batchIds.withIndex()) {
                currentCoroutineContext().ensureActive()
                try {
                    operation(id)
                    succeeded += id
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failed += id
                    if (firstError == null) firstError = error
                }
                _state.value = _state.value.copy(completedCount = index + 1)
            }

            return BatchOperationOutcome(
                succeeded = succeeded,
                failed = failed,
                firstError = firstError,
                totalCount = batchIds.size,
            )
        } finally {
            _state.value = _state.value.copy(isRunning = false)
            runMutex.unlock()
        }
    }
}
