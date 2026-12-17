package com.kmworks.kmreader.core.reading

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressDeliveryLocksTest {

    private val locks = ProgressDeliveryLocks()
    private val namespace = "server#test"
    private val bookId = "book-1"

    @Test
    fun `recordIntent captures the replaced intent atomically and bumps generation`() = runTest {
        val page = PendingProgress(intent = ProgressIntent.PAGE, page = 5, createdAtMs = 1)
        val read = PendingProgress(intent = ProgressIntent.MARK_READ, completed = true, createdAtMs = 2)
        var stored: PendingProgress? = page

        val first = locks.recordIntent(
            cacheNamespace = namespace,
            bookDtoId = bookId,
            enqueue = { stored = read },
            readPrevious = { stored },
        )
        assertEquals(page, first.previous)
        assertEquals(read, stored)

        val second = locks.recordIntent(
            cacheNamespace = namespace,
            bookDtoId = bookId,
            enqueue = { stored = page },
            readPrevious = { stored },
        )
        assertEquals(read, second.previous)
        assertTrue(second.generation > first.generation)
    }

    @Test
    fun `restoreIntent puts the replaced intent back only while the failed one is current`() = runTest {
        val page = PendingProgress(intent = ProgressIntent.PAGE, page = 5, createdAtMs = 1)
        val read = PendingProgress(intent = ProgressIntent.MARK_READ, completed = true, createdAtMs = 2)
        val newer = PendingProgress(intent = ProgressIntent.MARK_UNREAD, createdAtMs = 3)
        var stored: PendingProgress? = read

        assertTrue(
            locks.restoreIntent(
                cacheNamespace = namespace,
                bookDtoId = bookId,
                failed = read,
                current = { stored },
                restore = { stored = page },
            ),
        )
        assertEquals(page, stored)

        // A newer local write replaced the failed intent while it waited: leave it untouched.
        stored = newer
        assertFalse(
            locks.restoreIntent(
                cacheNamespace = namespace,
                bookDtoId = bookId,
                failed = read,
                current = { stored },
                restore = { stored = page },
            ),
        )
        assertEquals(newer, stored)

        // Restoring "no previous intent" clears the failed one.
        stored = read
        assertTrue(
            locks.restoreIntent(
                cacheNamespace = namespace,
                bookDtoId = bookId,
                failed = read,
                current = { stored },
                restore = { stored = null },
            ),
        )
        assertNull(stored)
    }
}
