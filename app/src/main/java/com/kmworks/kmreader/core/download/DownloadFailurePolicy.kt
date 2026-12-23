package com.kmworks.kmreader.core.download

/** HTTP failure with a machine-readable status, rather than a message the worker has to parse. */
internal class DownloadHttpException(val code: Int) : java.io.IOException("HTTP $code")

internal object DownloadFailurePolicy {

    /**
     * Only a book-specific client error is terminal, and only after an independent current-user
     * request proved that the server can answer. Any network error, 401/408/429, 5xx, or a failed
     * probe keeps the task pending for WorkManager's next retry (iOS #1442).
     */
    fun isPermanentBookFailure(code: Int?, serverAnswers: Boolean): Boolean =
        serverAnswers && code in 400..499 && code !in RETRYABLE_HTTP_CODES

    private val RETRYABLE_HTTP_CODES = setOf(401, 408, 429)
}
