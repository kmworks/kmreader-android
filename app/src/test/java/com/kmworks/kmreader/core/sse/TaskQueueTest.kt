package com.kmworks.kmreader.core.sse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The `TaskQueueStatus` frame is the only piece of SSE state that is not a content change: it is the whole queue,
 * re-sent every 10 s. These pin the two things a screen relies on — the payload maps onto the store, and the store
 * distinguishes "the server says zero" from "nothing has been announced yet" (its `updatedAt`).
 */
class TaskQueueTest {

    private val parser = SseChangeParser()

    @Test
    fun `payload maps count and per-type counts`() {
        val snapshot = parser.parseTaskQueue(
            """{"count":3,"countByType":{"ScanLibraryTask":2,"RefreshSeriesMetadataTask":1}}""",
        )

        assertNotNull(snapshot)
        assertEquals(3, snapshot!!.count)
        assertEquals(mapOf("ScanLibraryTask" to 2, "RefreshSeriesMetadataTask" to 1), snapshot.countByType)
    }

    @Test
    fun `empty queue decodes to zero`() {
        val snapshot = parser.parseTaskQueue("""{"count":0,"countByType":{}}""")

        assertNotNull(snapshot)
        assertEquals(0, snapshot!!.count)
        assertTrue(snapshot.countByType.isEmpty())
    }

    @Test
    fun `unknown keys and missing fields are tolerated`() {
        // A newer server that adds fields must not blind the badge; Komga's own payload is the minimum shape.
        val snapshot = parser.parseTaskQueue("""{"count":1,"countByType":{"ScanLibraryTask":1},"futureKey":"x"}""")
        assertEquals(1, snapshot?.count)

        val bare = parser.parseTaskQueue("{}")
        assertEquals(0, bare?.count)
        assertTrue(bare!!.countByType.isEmpty())
    }

    @Test
    fun `unreadable payload is discarded instead of guessed`() {
        // Leaving the previous snapshot in place is the only honest answer: a zero would claim the server is idle.
        assertNull(parser.parseTaskQueue("not json"))
        assertNull(parser.parseTaskQueue("""{"count":"three"}"""))
    }

    @Test
    fun `store publishes the announcement and forgets it on disconnect`() {
        val store = TaskQueueStore()
        assertNull(store.snapshot.value.updatedAt)

        store.update(2, mapOf("ScanLibraryTask" to 2, "IdleTask" to 0), atMillis = 42L)
        // Zero-count types are dropped: they are the absence of work, not a line to render.
        assertEquals(TaskQueueStore.Snapshot(2, mapOf("ScanLibraryTask" to 2), 42L), store.snapshot.value)

        store.clear()
        assertEquals(TaskQueueStore.Snapshot(), store.snapshot.value)
        assertNull(store.snapshot.value.updatedAt)
    }
}
