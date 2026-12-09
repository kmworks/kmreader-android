package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.epub.EpubBookmarkDto
import com.kmworks.kmreader.core.epub.EpubChapter
import com.kmworks.kmreader.core.sse.SseEvent
import com.kmworks.kmreader.core.sse.SseEventKind
import java.time.Instant
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubBookmarkSyncTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun legacyLocalBookmarkJsonGainsHrefAndModifiedAtDefaults() {
        val bookmark = json.decodeFromString<EpubBookmark>(
            """{"id":"one","chapterIndex":2,"chapterFraction":0.5,"totalProgression":0.2,"chapterTitle":"Chapter 3","createdAtMs":1000}""",
        )

        assertEquals("", bookmark.chapterHref)
        assertEquals(0L, bookmark.modifiedAtMs)
        assertEquals(1000L, bookmark.createdAtMs)
    }

    @Test
    fun bookmarkDocumentRoundTripsUpsertAndDeleteQueue() {
        val bookmark = bookmark(id = "one", href = "Text/ch1.xhtml")
        val document = EpubBookmarkDocument(
            books = mapOf(
                "book" to EpubBookmarkBookState(
                    bookmarks = listOf(bookmark),
                    pending = mapOf(
                        bookmark.id to EpubBookmarkPending(bookmark = bookmark, queuedAtMs = 111L),
                        "deleted" to EpubBookmarkPending(deletedAtMs = 123L, queuedAtMs = 123L),
                    ),
                    migrated = true,
                ),
            ),
        )

        val decoded = json.decodeFromString<EpubBookmarkDocument>(
            json.encodeToString(document),
        )

        assertEquals(document, decoded)
        assertTrue(decoded.books.getValue("book").migrated)
        assertEquals(111L, decoded.books.getValue("book").pending.getValue("one").queuedAtMs)
    }

    @Test
    fun remoteDtoMapsPortableHrefTitleAndFractions() {
        val dto = EpubBookmarkDto(
            id = "one",
            bookId = "book",
            chapterIndex = 1,
            chapterHref = "/api/v1/books/book/resource/Text/ch%201.xhtml#top",
            chapterFraction = 1.4,
            totalProgression = -0.2,
            chapterTitle = null,
            createdAt = "2026-11-26T10:00:00Z",
            modifiedAt = "2026-12-01T04:21:00Z",
        )

        val bookmark = EpubBookmarkMapping.fromDto(dto, nowMs = 999L)

        assertEquals("Text/ch 1.xhtml", bookmark.chapterHref)
        assertEquals("", bookmark.chapterTitle)
        assertEquals(1f, bookmark.chapterFraction)
        assertEquals(0f, bookmark.totalProgression)
        assertEquals(Instant.parse("2026-11-26T10:00:00Z").toEpochMilli(), bookmark.createdAtMs)
        assertEquals(Instant.parse("2026-12-01T04:21:00Z").toEpochMilli(), bookmark.modifiedAtMs)
    }

    @Test
    fun putBodyRejectsBlankHrefAndStampsLegacyCreation() {
        val now = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
        assertNull(EpubBookmarkMapping.toLocation(bookmark(href = ""), now))

        val location = EpubBookmarkMapping.toLocation(
            bookmark(href = "Text/ch1.xhtml").copy(
                chapterTitle = "",
                createdAtMs = 0L,
                chapterFraction = 1.5f,
            ),
            now,
        )

        requireNotNull(location)
        assertEquals("Text/ch1.xhtml", location.chapterHref)
        assertEquals(1.0, location.chapterFraction, 0.0)
        assertNull(location.chapterTitle)
        assertEquals(Instant.ofEpochMilli(now), Instant.parse(location.createdAt))
    }

    @Test
    fun firstMergeBackfillsHrefAndKeepsRowsTheServerLacksById() {
        val chapters = listOf(
            EpubChapter(0, "Text/ch1.xhtml", "One"),
            EpubChapter(1, "Text/ch2.xhtml", "Two"),
        )
        val legacy = bookmark(id = "legacy", href = "", index = 0, fraction = 0.5f)
        val missing = bookmark(id = "missing", href = "", index = 1, fraction = 0.25f)
        val unresolved = bookmark(id = "bad-index", href = "", index = 9, fraction = 0.5f)
        // Same page as "legacy" but a different id: position alone must not drop it, because a
        // silently skipped local bookmark is worse than a duplicate the user can delete.
        val otherDevice = bookmark(id = "other-device", href = "Text/ch1.xhtml", index = 0, fraction = 0.505f)

        val uploads = EpubBookmarkMapping.localMissingFromRemote(
            local = listOf(legacy, missing, unresolved),
            remote = listOf(otherDevice),
            chapters = chapters,
        )

        assertEquals(listOf("legacy", "missing"), uploads.map { it.id })
        assertEquals("Text/ch1.xhtml", uploads[0].chapterHref)
        assertEquals("Text/ch2.xhtml", uploads[1].chapterHref)
    }

    @Test
    fun firstMergeSkipsIdsTheServerAlreadyHas() {
        val local = bookmark(id = "one", href = "Text/ch1.xhtml")

        val uploads = EpubBookmarkMapping.localMissingFromRemote(
            local = listOf(local),
            remote = listOf(local.copy(chapterTitle = "Server copy")),
            chapters = emptyList(),
        )

        assertTrue(uploads.isEmpty())
    }

    @Test
    fun putBodyRejectsOversizeHrefAndTruncatesTitlesOnCodePoints() {
        assertNull(EpubBookmarkMapping.toLocation(bookmark(href = "a".repeat(8193))))
        requireNotNull(EpubBookmarkMapping.toLocation(bookmark(href = "a".repeat(8192))))

        // Three bytes per character: 4096 is not a multiple of three, so the cap must round down
        // and never split a code point.
        val location = requireNotNull(
            EpubBookmarkMapping.toLocation(
                bookmark(href = "Text/ch1.xhtml").copy(chapterTitle = "书".repeat(2000)),
            ),
        )
        val capped = requireNotNull(location.chapterTitle)

        assertTrue(capped.toByteArray(Charsets.UTF_8).size <= 4096)
        assertTrue(capped.all { it == '书' })
        assertEquals(1365, capped.length)
    }

    @Test
    fun bookmarkSseIsAnInvalidationAndClassifiesItsEvents() {
        val event = SseEvent(
            name = "EpubBookmarkChanged",
            data = """{"bookId":"book","bookmarkId":"one","userId":"u","modifiedAt":"2026-12-01T04:21:00Z"}""",
            atMillis = 5L,
        )

        val parsed = requireNotNull(EpubBookmarkSse.parse(event))

        assertEquals("book", parsed.bookId)
        assertEquals("one", parsed.bookmarkId)
        assertEquals(Instant.parse("2026-12-01T04:21:00Z").toEpochMilli(), parsed.modifiedAtMs)
        assertEquals(EpubBookmarkEventKind.CHANGED, parsed.kind)
        assertEquals(SseEventKind.Bookmark, event.kind)
        assertEquals(
            EpubBookmarkEventKind.ADDED,
            requireNotNull(EpubBookmarkSse.parse(event.copy(name = "EpubBookmarkAdded"))).kind,
        )
        assertEquals(
            EpubBookmarkEventKind.DELETED,
            requireNotNull(EpubBookmarkSse.parse(event.copy(name = "EpubBookmarkDeleted"))).kind,
        )
        assertNull(
            EpubBookmarkSse.parse(event.copy(name = "BookChanged")),
        )
        assertNull(
            EpubBookmarkSse.parse(event.copy(name = "EpubBookmarkRestored")),
        )
        assertNull(
            EpubBookmarkSse.parse(event.copy(data = "{")),
        )
    }

    @Test
    fun bookmarkEventsAlreadyReflectedInTheCacheNeedNoFetch() {
        val cached = bookmark(id = "one").copy(modifiedAtMs = 2000L)

        fun event(kind: EpubBookmarkEventKind, id: String = "one", at: Long = 2000L) =
            EpubBookmarkSseEvent(bookId = "book", bookmarkId = id, modifiedAtMs = at, kind = kind)

        // Our own write echoing back is the common case.
        assertTrue(EpubBookmarkSse.alreadyApplied(event(EpubBookmarkEventKind.CHANGED), listOf(cached)))
        assertTrue(EpubBookmarkSse.alreadyApplied(event(EpubBookmarkEventKind.ADDED, at = 1999L), listOf(cached)))
        // A newer server write must still fetch, and so must an unknown or absent row.
        assertFalse(EpubBookmarkSse.alreadyApplied(event(EpubBookmarkEventKind.CHANGED, at = 2001L), listOf(cached)))
        assertFalse(
            EpubBookmarkSse.alreadyApplied(event(EpubBookmarkEventKind.CHANGED, id = "other"), listOf(cached)),
        )
        assertTrue(
            EpubBookmarkSse.alreadyApplied(event(EpubBookmarkEventKind.DELETED, id = "other"), listOf(cached)),
        )
        assertFalse(EpubBookmarkSse.alreadyApplied(event(EpubBookmarkEventKind.DELETED), listOf(cached)))
    }

    @Test
    fun onlySeededBooksWithQueuedWritesAreReplayableInTheBackground() {
        val bookmark = bookmark(id = "one")
        val document = EpubBookmarkDocument(
            books = mapOf(
                "queued" to EpubBookmarkBookState(
                    bookmarks = listOf(bookmark),
                    pending = mapOf("one" to EpubBookmarkPending(bookmark = bookmark, queuedAtMs = 1L)),
                    migrated = true,
                ),
                "seeded-empty" to EpubBookmarkBookState(migrated = true),
                "unseeded-queued" to EpubBookmarkBookState(
                    pending = mapOf(
                        "two" to EpubBookmarkPending(bookmark = bookmark.copy(id = "two"), queuedAtMs = 2L),
                    ),
                ),
            ),
        )

        assertEquals(listOf("queued"), document.replayableBookIds())
    }

    private fun bookmark(
        id: String = "one",
        href: String = "Text/ch1.xhtml",
        index: Int = 0,
        fraction: Float = 0.5f,
    ) = EpubBookmark(
        id = id,
        chapterIndex = index,
        chapterFraction = fraction,
        totalProgression = 0.2f,
        chapterTitle = "Chapter",
        createdAtMs = 1000L,
        chapterHref = href,
        modifiedAtMs = 2000L,
    )
}
