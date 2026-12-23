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
    fun `cached snapshot sample only wins while it is not older than the acknowledged mirror`() {
        val older = "2026-12-12T09:00:00Z"
        val newer = "2026-12-12T11:00:00Z"
        val cachedSample = server(page = 40, modified = older)
        val newerMirror = ProgressMirror(page = 90, lastModifiedIso = newer)

        // The mirror was acked after the snapshot was saved: showing the snapshot would go backwards.
        assertNull(OfflineProgressResolver.newerServerSample(cachedSample, newerMirror))
        assertEquals(
            cachedSample,
            OfflineProgressResolver.newerServerSample(cachedSample, ProgressMirror(page = 5, lastModifiedIso = older)),
        )
        // No mirror, or an unusable timestamp, keeps the snapshot's sample rather than losing progress.
        assertEquals(cachedSample, OfflineProgressResolver.newerServerSample(cachedSample, null))
        assertEquals(
            cachedSample,
            OfflineProgressResolver.newerServerSample(cachedSample, ProgressMirror(page = 5, lastModifiedIso = "")),
        )
        assertNull(OfflineProgressResolver.newerServerSample(null, newerMirror))
    }

    @Test
    fun `acknowledged page intent gives its mirror an ordering timestamp`() {
        val queuedAt = Instant.parse("2026-12-12T11:00:00Z").toEpochMilli()

        val mirror = OfflineProgressResolver.mirrorFromAcknowledgement(
            PendingProgress(intent = ProgressIntent.PAGE, page = 80, createdAtMs = queuedAt),
        )

        assertEquals(80, mirror.page)
        assertEquals(Instant.ofEpochMilli(queuedAt).toString(), mirror.lastModifiedIso)
    }

    @Test
    fun `reader resumes the mirror instead of an older downloaded snapshot`() {
        val cached = server(page = 20, modified = "2026-12-12T09:00:00Z")
        val mirror = ProgressMirror(page = 80, lastModifiedIso = "2026-12-12T11:00:00Z")

        val resolved = OfflineProgressResolver.resolve(
            server = OfflineProgressResolver.newerServerSample(cached, mirror),
            mirror = mirror,
            pending = null,
        )

        assertEquals(80, resolved.page)
        assertEquals(ResolvedReadingProgress.Source.MIRROR, resolved.source)
    }

    @Test
    fun `read button fraction comes from the resume point of the resolved progress`() {
        val middle = OfflineProgressResolver.resolve(server(page = 71), mirror = null, pending = null)
        val finished = OfflineProgressResolver.resolve(server(page = 142, completed = true), null, null)
        val begun = OfflineProgressResolver.resolve(server = null, mirror = null, pending = null)

        assertEquals(0.5f, OfflineProgressResolver.displayFraction(middle, 142)!!, 0.001f)
        assertEquals(1f, OfflineProgressResolver.displayFraction(finished, 142))
        assertNull(OfflineProgressResolver.displayFraction(begun, 142))
        // A page count the server got wrong must not push the button past "finished".
        assertEquals(1f, OfflineProgressResolver.displayFraction(middle, 50))
        assertNull(OfflineProgressResolver.displayFraction(middle, 0))
    }

    @Test
    fun `an epub report shows its fraction even though it carries no page number`() {
        val locator = """{"locator":{"href":"Text/ch3.xhtml","locations":{"progression":0.4,"totalProgression":0.25}}}"""
        val queued = OfflineProgressResolver.resolve(
            server = null,
            mirror = null,
            pending = PendingProgress(
                intent = ProgressIntent.EPUB,
                createdAtMs = 1L,
                progressionJson = locator,
            ),
        )

        // An EPUB write stores no page, so the page route cannot answer; the Readium total does.
        assertNull(queued.page)
        assertEquals(0.25f, OfflineProgressResolver.displayFraction(queued, 142)!!, 0.001f)
        assertEquals(0.25f, OfflineProgressResolver.progressionFraction(locator)!!, 0.001f)
        // A book already open at position 0 is still "not started", and junk must not crash the page.
        assertNull(OfflineProgressResolver.displayFraction(queued.copy(progressionJson = null), 142))
        assertNull(OfflineProgressResolver.progressionFraction(""))
        assertNull(OfflineProgressResolver.progressionFraction("{\"locator\":{}}"))
        assertNull(OfflineProgressResolver.progressionFraction("not json"))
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
        assertFalse(OfflineProgressResolver.isPermanentRejection(401))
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
                        completed = true,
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
        assertTrue(decoded.books.getValue("server-book").pending?.completed == true)
    }
}
