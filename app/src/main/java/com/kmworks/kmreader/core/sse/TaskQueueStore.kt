package com.kmworks.kmreader.core.sse

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The server's task queue as the SSE stream last announced it (iOS `TaskQueueSSEDto` kept in `AppConfig`).
 *
 * The stream opens with this snapshot and the server re-sends it every 10 s while work is queued, so the count is
 * the one live "something is happening on the server" signal the app gets for free — no polling, no extra request.
 * Scroll-scanning a library is the usual reason a grid looks stale, and until this store existed the app had no way
 * to say so: the count only ever appeared after opening Server → Tasks and letting that page fetch `/stats/server` once.
 *
 * Komga sends the frame to administrators only, so a non-admin session simply never sees a non-zero
 * [Snapshot.count] — absent, not wrong, the same way iOS gates its task surfaces behind `current.isAdmin`.
 *
 * [Snapshot.countByType] keys are the server's task class names (`ScanLibraryTask`, …), the strings the server
 * screens humanize; they are carried as-is so no screen has to keep its own task-type table.
 */
@Singleton
class TaskQueueStore @Inject constructor() {

    /**
     * [updatedAt] is null until the stream announces a queue: it separates "the server says zero tasks" from
     * "nothing has been announced yet", which is what lets a screen fall back to a fetched value instead of
     * painting a zero it has no evidence for.
     */
    data class Snapshot(
        val count: Int = 0,
        val countByType: Map<String, Int> = emptyMap(),
        val updatedAt: Long? = null,
    )

    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot = _snapshot.asStateFlow()

    /**
     * Replace the state with a newly announced queue. The frame carries the whole queue, not a delta, so a stale
     * entry must never survive: a task that finished is simply absent from the next frame.
     */
    fun update(count: Int, countByType: Map<String, Int>, atMillis: Long = System.currentTimeMillis()) {
        _snapshot.value = Snapshot(
            count = count.coerceAtLeast(0),
            countByType = countByType.filterValues { it > 0 },
            updatedAt = atMillis,
        )
    }

    /**
     * Forget the last announcement. The queue belongs to a stream: once the socket is stopped, or replaced by
     * another server instance, the old count speaks for a server the app is no longer talking to (iOS clears
     * `AppConfig.taskQueueStatus` in `disconnect` for the same reason). The next connection re-announces its
     * snapshot as its very first frame, so nothing stays empty for long.
     */
    fun clear() {
        _snapshot.value = Snapshot()
    }
}
