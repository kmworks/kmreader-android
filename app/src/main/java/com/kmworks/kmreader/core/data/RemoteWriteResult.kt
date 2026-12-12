package com.kmworks.kmreader.core.data

/**
 * Outcome of a bodyless write that has to be classified before a local queue decides what to do.
 *
 * [awaitSuccess] collapses a 4xx and a dead network into the same `false`, which is fine for a menu
 * action but not for a queued progress write: a permanent rejection must be dropped while an outage
 * must be retried on the next reconnect.
 */
sealed interface RemoteWriteResult {
    /** 2xx: the server accepted the write. */
    data object Accepted : RemoteWriteResult

    /** Non-2xx HTTP answer, with the status code so callers can classify conflicts. */
    data class Rejected(val code: Int) : RemoteWriteResult

    /** No HTTP answer at all (offline, timeout, DNS, TLS). Retryable. */
    data object Unavailable : RemoteWriteResult
}
