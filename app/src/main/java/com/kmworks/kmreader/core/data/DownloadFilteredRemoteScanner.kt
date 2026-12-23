package com.kmworks.kmreader.core.data

/** How far one download-filtered query has scanned the server. */
data class DownloadFilteredScanCursor<T>(
    val nextPage: Int = 0,
    val reachedEnd: Boolean = false,
    /** Matches from fetched pages that did not fit into the last returned window. */
    val remaining: List<T> = emptyList(),
) {
    val hasMore: Boolean get() = remaining.isNotEmpty() || !reachedEnd
}

/**
 * Walks remote pages at a fixed server page size while a local download filter cuts the visible
 * window. Matches left over from a page stay in the cursor, so the next load never skips them.
 * The scanner is the Android counterpart of iOS `DownloadFilteredRemoteScanner`.
 */
internal object DownloadFilteredRemoteScanner {
    const val SERVER_PAGE_SIZE = 200
    private const val MAX_SCANS_AFTER_FIRST_MATCH = 5

    suspend fun <T> scan(
        cursor: DownloadFilteredScanCursor<T> = DownloadFilteredScanCursor(),
        coveredPages: Int = 0,
        targetCount: Int,
        fetchPage: suspend (page: Int, size: Int) -> Paged<T>,
        matching: suspend (List<T>) -> List<T>,
    ): Pair<List<T>, DownloadFilteredScanCursor<T>> {
        val limit = targetCount.coerceAtLeast(1)
        var next = cursor
        // A queued/completed download may have changed since these matches were set aside.
        val matches = matching(next.remaining).toMutableList()
        val seen = matches.toMutableSet()
        var scansAfterMatch = 0

        while (matches.size < limit && !next.reachedEnd &&
            (next.nextPage < coveredPages || scansAfterMatch < MAX_SCANS_AFTER_FIRST_MATCH)
        ) {
            val page = fetchPage(next.nextPage, SERVER_PAGE_SIZE)
            val pageMatches = matching(page.items)
            pageMatches.forEach { item -> if (seen.add(item)) matches += item }
            next = next.copy(
                nextPage = next.nextPage + 1,
                reachedEnd = !page.hasMore || page.items.isEmpty(),
            )
            if (matches.isNotEmpty()) scansAfterMatch++
        }

        next = next.copy(remaining = matches.drop(limit))
        return matches.take(limit) to next
    }
}
