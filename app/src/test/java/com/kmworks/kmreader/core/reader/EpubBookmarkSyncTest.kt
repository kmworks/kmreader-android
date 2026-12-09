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
                        bookmark.id to EpubBookmarkPending(bookmark = bookmark),
                        "deleted" to EpubBookmarkPending(deletedAtMs = 123L),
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
    fun firstMergeBackfillsHrefAndSkipsRowsTheServerAlreadyHas() {
        val chapters = listOf(
            EpubChapter(0, "Text/ch1.xhtml", "One"),
            EpubChapter(1, "Text/ch2.xhtml", "Two"),
        )
        val legacy = bookmark(id = "legacy", href = "", index = 0, fraction = 0.5f)
        val remoteCopy = bookmark(id = "remote", href = "Text/ch1.xhtml", index = 0, fraction = 0.505f)
        val missing = bookmark(id = "missing", href = "", index = 1, fraction = 0.25f)
        val unresolved = bookmark(id = "bad-index", href = "", index = 9, fraction = 0.5f)

        val uploads = EpubBookmarkMapping.localMissingFromRemote(
            local = listOf(legacy, missing, unresolved),
            remote = listOf(remoteCopy),
            chapters = chapters,
        )

        assertEquals(listOf("missing"), uploads.map { it.id })
        assertEquals("Text/ch2.xhtml", uploads.single().chapterHref)
    }

    @Test
    fun sameLocationRequiresSameHrefAndOnePercentTolerance() {
        val first = bookmark(id = "one", href = "Text/ch1.xhtml", fraction = 0.50f)
        assertTrue(EpubBookmarkMapping.sameLocation(first, first.copy(id = "two")))
        assertTrue(
            EpubBookmarkMapping.sameLocation(
                first,
                first.copy(id = "two", chapterFraction = 0.51f),
            ),
        )
        assertFalse(
            EpubBookmarkMapping.sameLocation(
                first,
                first.copy(id = "two", chapterFraction = 0.52f),
            ),
        )
        assertFalse(
            EpubBookmarkMapping.sameLocation(
                first,
                first.copy(id = "two", chapterHref = "Text/ch2.xhtml"),
            ),
        )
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
        assertEquals(SseEventKind.Bookmark, event.kind)
        assertNull(
            EpubBookmarkSse.parse(event.copy(name = "BookChanged")),
        )
        assertNull(
            EpubBookmarkSse.parse(event.copy(data = "{")),
        )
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
