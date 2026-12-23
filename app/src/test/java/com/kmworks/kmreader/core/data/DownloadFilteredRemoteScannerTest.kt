package com.kmworks.kmreader.core.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFilteredRemoteScannerTest {

    @Test
    fun `leftover matches are returned before another server page is read`() = runTest {
        val firstPage = Paged(listOf(1, 2, 3), hasMore = false)
        var reads = 0

        val (first, cursor) = DownloadFilteredRemoteScanner.scan(
            targetCount = 1,
            fetchPage = { _, _ -> reads++; firstPage },
            matching = { it },
        )
        val (second, end) = DownloadFilteredRemoteScanner.scan(
            cursor = cursor,
            targetCount = 1,
            fetchPage = { _, _ -> reads++; firstPage },
            matching = { it },
        )

        assertEquals(listOf(1), first)
        assertEquals(listOf(2), second)
        assertEquals(listOf(3), end.remaining)
        assertEquals(1, reads)
    }

    @Test
    fun `rare matches do not disappear between server pages`() = runTest {
        val pages = (0..4).associateWith { page ->
            Paged((page * 200 until (page + 1) * 200).toList(), hasMore = page < 4)
        }

        val (matches, cursor) = DownloadFilteredRemoteScanner.scan(
            targetCount = 50,
            fetchPage = { page, _ -> pages.getValue(page) },
            matching = { items -> items.filter { it % 400 == 0 } },
        )

        assertEquals(listOf(0, 400, 800), matches)
        assertEquals(5, cursor.nextPage)
        assertTrue(cursor.reachedEnd)
    }

    @Test
    fun `refresh rereads the server pages the current window was built from`() = runTest {
        val pages = (0..2).associateWith { page ->
            Paged((page * 200 until (page + 1) * 200).toList(), hasMore = page < 2)
        }
        val (_, initial) = DownloadFilteredRemoteScanner.scan(
            targetCount = 1,
            fetchPage = { page, _ -> pages.getValue(page) },
            matching = { items -> items.filter { it == 0 } },
        )
        val reads = mutableListOf<Int>()

        DownloadFilteredRemoteScanner.scan(
            cursor = initial.copy(nextPage = 0, reachedEnd = false),
            coveredPages = initial.nextPage,
            targetCount = 50,
            fetchPage = { page, _ -> reads += page; pages.getValue(page) },
            matching = { items -> items.filter { it % 200 == 0 } },
        )

        assertEquals(0, reads.first())
    }

    @Test
    fun `remaining matches are rechecked when download state changes`() = runTest {
        val page = Paged(listOf(1, 2, 3), hasMore = false)
        val (_, cursor) = DownloadFilteredRemoteScanner.scan(
            targetCount = 1,
            fetchPage = { _, _ -> page },
            matching = { it },
        )

        val (matches, _) = DownloadFilteredRemoteScanner.scan(
            cursor = cursor,
            targetCount = 1,
            fetchPage = { _, _ -> page },
            matching = { items -> items.filter { it != 2 } },
        )

        assertEquals(listOf(3), matches)
    }
}
