package com.kmworks.kmreader.core.reading

import com.kmworks.kmreader.core.api.model.ReadProgressDto
import java.time.Instant
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM checks for the offline progress rules; no Android Context or network involved. */
class OfflineProgressResolverTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun server(page: Int, completed: Boolean = false, modified: String = "") = ReadProgressDto(
        completed = completed,
        page = page,
        lastModified = modified,
    )

    @Test
    fun pendingWriteWinsOverServerAndMirror() {
        val resolved = OfflineProgressResolver.resolve(
            server = server(page = 10),
            mirror = ProgressMirror(page = 3),
            pending = PendingProgress(
                intent = ProgressIntent.PAGE,
                page = 7,
                createdAtMs = 1L,
            ),
        )

        assertEquals(7, resolved.page)
        assertEquals(ResolvedReadingProgress.Source.PENDING, resolved.source)
    }

    @Test
    fun serverWinsWhenNothingIsQueuedButMirrorKeepsEpubLocator() {
        val resolved = OfflineProgressResolver.resolve(
            server = server(page = 12),
            mirror = ProgressMirror(page = 3, progressionJson = """{"locator":{}}"""),
            pending = null,
        )

        assertEquals(12, resolved.page)
        assertEquals(ResolvedReadingProgress.Source.SERVER, resolved.source)
        assertEquals("""{"locator":{}}""", resolved.progressionJson)
    }

    @Test
    fun mirrorResumesWhenServerIsUnreachable() {
        val resolved = OfflineProgressResolver.resolve(
            server = null,
            mirror = ProgressMirror(page = 21, completed = false),
            pending = null,
        )

        assertEquals(21, resolved.page)
        assertEquals(ResolvedReadingProgress.Source.MIRROR, resolved.source)
    }

    @Test
    fun markUnreadStartsFromTheBeginningEvenWithAnOlderMirror() {
        val resolved = OfflineProgressResolver.resolve(
            server = server(page = 30),
            mirror = ProgressMirror(page = 30),
            pending = PendingProgress(intent = ProgressIntent.MARK_UNREAD),
        )

        assertNull(resolved.page)
        assertFalse(resolved.completed)
        assertEquals(ResolvedReadingProgress.Source.PENDING, resolved.source)
    }

    @Test
    fun completedProgressNeverResumes() {
        val resolved = OfflineProgressResolver.resolve(
            server = server(page = 99, completed = true),
            mirror = null,
            pending = null,
        )

        assertNull(resolved.page)
        assertTrue(resolved.completed)
    }

    @Test
    fun staleDetectionUsesClockSkewToleranceAndIgnoresBadTimestamps() {
        val queuedAt = Instant.parse("2026-12-12T10:00:00Z").toEpochMilli()
        val slightlyNewer = Instant.parse("2026-12-12T10:00:30Z").toString()
        val muchNewer = Instant.parse("2026-12-12T10:02:00Z").toString()

        assertFalse(OfflineProgressResolver.isStale(slightlyNewer, queuedAt))
        assertTrue(OfflineProgressResolver.isStale(muchNewer, queuedAt))
        assertFalse(OfflineProgressResolver.isStale("not-a-timestamp", queuedAt))
        assertFalse(OfflineProgressResolver.isStale("", queuedAt))
    }

    @Test
    fun permanentRejectionsAreDroppedWhileTransientOnesAreRetried() {
        assertTrue(OfflineProgressResolver.isPermanentRejection(409))
        assertTrue(OfflineProgressResolver.isPermanentRejection(422))
        assertFalse(OfflineProgressResolver.isPermanentRejection(408))
        assertFalse(OfflineProgressResolver.isPermanentRejection(429))
        assertFalse(OfflineProgressResolver.isPermanentRejection(500))
    }

    @Test
    fun progressDocumentRoundTripsPendingIntentsAndNamespaces() {
        val document = OfflineProgressDocument(
            books = mapOf(
                "server-book" to ProgressBookState(
                    mirror = ProgressMirror(page = 8, lastModifiedIso = "2026-12-12T10:00:00Z"),
                    pending = PendingProgress(
                        intent = ProgressIntent.EPUB,
                        createdAtMs = 42L,
                        progressionJson = """{"locator":{"href":"Text/ch1.xhtml"}}""",
                    ),
                ),
                "other-book" to ProgressBookState(
                    pending = PendingProgress(intent = ProgressIntent.MARK_UNREAD, createdAtMs = 7L),
                ),
            ),
        )

        val decoded = json.decodeFromString<OfflineProgressDocument>(json.encodeToString(document))

        assertEquals(document, decoded)
        assertEquals(2, decoded.pendingBookIds().size)
        assertEquals(1, decoded.mirrorBookIds().size)
        assertEquals(
            ProgressIntent.EPUB,
            decoded.books.getValue("server-book").pending?.intent,
        )
    }
}
