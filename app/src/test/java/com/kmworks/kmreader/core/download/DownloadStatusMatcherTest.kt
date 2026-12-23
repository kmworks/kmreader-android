package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.data.BrowseDownloadFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStatusMatcherTest {

    @Test
    fun `book filter separates complete files from every other state`() {
        val index = DownloadedIndex(
            books = setOf(StableIds.book("full")),
            tasks = mapOf(StableIds.book("queued") to DownloadMark.Queued),
        )

        assertTrue(bookDownloadMatches("full", index, BrowseDownloadFilter.Downloaded))
        assertFalse(bookDownloadMatches("queued", index, BrowseDownloadFilter.Downloaded))
        assertTrue(bookDownloadMatches("queued", index, BrowseDownloadFilter.NotDownloaded))
        assertTrue(bookDownloadMatches("missing", index, BrowseDownloadFilter.NotDownloaded))
    }

    @Test
    fun `series filter distinguishes full partial pending and not downloaded`() {
        val index = DownloadedIndex(
            series = mapOf(
                "full" to SeriesDownloadAggregate(downloaded = 3, total = 3),
                "partial" to SeriesDownloadAggregate(downloaded = 1, total = 3),
                "queued" to SeriesDownloadAggregate(queued = 1),
                "failed" to SeriesDownloadAggregate(failed = 1),
            ),
        )

        assertTrue(seriesDownloadMatches("full", index, BrowseDownloadFilter.Downloaded))
        assertFalse(seriesDownloadMatches("partial", index, BrowseDownloadFilter.Downloaded))
        assertTrue(seriesDownloadMatches("partial", index, BrowseDownloadFilter.PartiallyDownloaded))
        assertFalse(seriesDownloadMatches("queued", index, BrowseDownloadFilter.NotDownloaded))
        assertTrue(seriesDownloadMatches("failed", index, BrowseDownloadFilter.NotDownloaded))
        assertTrue(seriesDownloadMatches("missing", index, BrowseDownloadFilter.NotDownloaded))
    }
}
