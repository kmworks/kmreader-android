package com.kmworks.kmreader.core.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagedFeedTest {
    @Test
    fun `reset and append read consecutive pages`() = runTest {
        val calls = mutableListOf<Pair<Int, Int>>()
        val feed = PagedFeed<Int>(
            pageSize = 2,
            identity = { it },
            fetch = { page, size ->
                calls += page to size
                val values = (0 until 5).toList()
                val from = (page * size).coerceAtMost(values.size)
                val to = (from + size).coerceAtMost(values.size)
                Paged(values.subList(from, to), hasMore = to < values.size, totalElements = 5)
            },
        )

        assertEquals(listOf(0, 1), feed.reset())
        assertTrue(feed.hasMore)
        assertEquals(listOf(0, 1, 2, 3), feed.append(listOf(0, 1)))
        assertTrue(feed.hasMore)
        assertEquals(listOf(0, 1, 2, 3, 4), feed.append(listOf(0, 1, 2, 3)))
        assertFalse(feed.hasMore)
        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), calls)
        assertEquals(5L, feed.total)
    }

    @Test
    fun `same-query reload preserves the loaded window in one request`() = runTest {
        val values = (0 until 8).toList()
        val calls = mutableListOf<Pair<Int, Int>>()
        val feed = PagedFeed<Int>(
            pageSize = 2,
            identity = { it },
            fetch = { page, size ->
                calls += page to size
                val from = (page * size).coerceAtMost(values.size)
                val to = (from + size).coerceAtMost(values.size)
                Paged(values.subList(from, to), hasMore = to < values.size, totalElements = values.size.toLong())
            },
        )
        feed.reset()
        feed.append(listOf(0, 1))
        calls.clear()

        val reloaded = feed.reload(listOf(0, 1, 2, 3), keepPages = 1)

        assertEquals(listOf(0, 1, 2, 3), reloaded)
        assertEquals(listOf(0 to 4), calls)
        assertTrue(feed.hasMore)
    }

    @Test
    fun `new query drops later pages and starts from page zero`() = runTest {
        val values = (0 until 4).toList()
        val feed = PagedFeed<Int>(
            pageSize = 2,
            identity = { it },
            fetch = { page, size ->
                val from = page * size
                val to = (from + size).coerceAtMost(values.size)
                Paged(values.subList(from, to), hasMore = to < values.size, totalElements = 4)
            },
        )
        feed.reset()
        feed.append(listOf(0, 1))

        val reloaded = feed.reload(listOf(0, 1, 2, 3), keepPages = 1, newQuery = true)

        assertEquals(listOf(0, 1), reloaded)
        assertEquals(0, feed.page)
        assertTrue(feed.hasMore)
    }
}
