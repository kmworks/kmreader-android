package com.kmworks.kmreader.core.local.reconcile

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One serial lane for every local-library mutation: import commit, scan adoption, rename/move,
 * delete and derived-content cleanup all enter here.
 *
 * A [Mutex] is enough because the reconciler owns the lane and callers never bypass it; unlike a
 * queue of jobs, it also makes a caller's cancellation propagate to the block it started instead
 * of leaving an orphaned enqueue behind. Long scans still get their own WorkManager job later;
 * this gate only guarantees that two writes cannot interleave.
 */
class LocalWriteGate {

    private val mutex = Mutex()

    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Visible for diagnostics/tests; not a decision input. */
    val isLocked: Boolean get() = mutex.isLocked
}
