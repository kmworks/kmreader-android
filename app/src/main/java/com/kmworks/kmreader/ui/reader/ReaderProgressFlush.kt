package com.kmworks.kmreader.ui.reader

/**
 * Resolves the page an exit flush is allowed to write.
 *
 * Progress reports use the last page of the settled display cell (`pages.maxOrNull()`; a dual pair
 * covers two pages), while the reader's `page` state is that cell's first page (`firstOrNull()`),
 * which the page-jump capsule and the slider show. On My Device has no SSE echo, so every write is
 * final: flushing from the UI value downgraded a reported dual cell from its second page to its
 * first, and the next open resumed one page off (or one page ahead when the layout changed).
 *
 * The ViewModel therefore remembers the last settled cell's last page, independent of the recording
 * gate (which may reject the report). The UI page is only a fallback before any cell has settled.
 */
object ReaderProgressFlush {
    data class Target(
        val page: Int,
        val completed: Boolean,
        val progress: Float,
        /** The last checkpoint already recorded this page; exit must not duplicate its write. */
        val alreadyReported: Boolean,
    )

    fun target(
        settledUnitLastPage: Int,
        uiPage: Int,
        lastReportedPage: Int,
        pageCount: Int,
    ): Target? {
        if (pageCount <= 0) return null
        val raw = if (settledUnitLastPage > 0) settledUnitLastPage else uiPage
        if (raw <= 0) return null
        val page = raw.coerceIn(1, pageCount)
        return Target(
            page = page,
            completed = page >= pageCount,
            progress = (page.toFloat() / pageCount).coerceIn(0f, 1f),
            alreadyReported = page == lastReportedPage,
        )
    }
}
