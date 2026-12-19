package com.kmworks.kmreader.core.epub

import org.junit.Assert.assertEquals
import org.junit.Test

class EpubRemoteProgressTest {
    private val chapters = listOf(
        EpubChapter(index = 0, href = "Text/ch1.xhtml", title = "Chapter 1"),
        EpubChapter(index = 1, href = "Text/ch2.xhtml", title = "Chapter 2"),
    )

    private fun progression(
        href: String,
        modified: String,
        fraction: Float = 0.25f,
    ) = EpubProgressionDto(
        modified = modified,
        locator = EpubLocatorDto(
            href = href,
            locations = EpubLocatorLocationsDto(progression = fraction, totalProgression = 0.5f),
        ),
    )

    @Test
    fun `first restorable remote position restores automatically`() {
        val remote = progression("Text/ch2.xhtml", "2026-12-19T02:00:00Z")

        assertEquals(
            EpubRemoteProgressAction.RESTORE,
            resolveEpubRemoteProgressAction(null, remote, chapters),
        )
    }

    @Test
    fun `strictly newer different remote position is offered`() {
        val local = progression("Text/ch1.xhtml", "2026-12-19T01:00:00Z")
        val remote = progression("Text/ch2.xhtml", "2026-12-19T02:00:00Z")

        assertEquals(
            EpubRemoteProgressAction.OFFER,
            resolveEpubRemoteProgressAction(local, remote, chapters),
        )
    }

    @Test
    fun `older equal and same-position remote progress is ignored`() {
        val local = progression("Text/ch1.xhtml", "2026-12-19T02:00:00Z")
        val older = progression("Text/ch2.xhtml", "2026-12-19T01:00:00Z")
        val sameTimeDifferentPage = progression("Text/ch2.xhtml", "2026-12-19T02:00:00Z")
        val newerSamePage = progression("Text/ch1.xhtml", "2026-12-19T03:00:00Z")

        assertEquals(EpubRemoteProgressAction.IGNORE, resolveEpubRemoteProgressAction(local, older, chapters))
        assertEquals(
            EpubRemoteProgressAction.IGNORE,
            resolveEpubRemoteProgressAction(local, sameTimeDifferentPage, chapters),
        )
        assertEquals(
            EpubRemoteProgressAction.IGNORE,
            resolveEpubRemoteProgressAction(local, newerSamePage, chapters),
        )
    }

    @Test
    fun `unmappable remote href never restores as chapter zero`() {
        val remote = progression("Text/missing.xhtml", "2026-12-19T03:00:00Z")

        assertEquals(EpubRemoteProgressAction.IGNORE, resolveEpubRemoteProgressAction(null, remote, chapters))
        assertEquals(
            EpubRemoteProgressAction.IGNORE,
            resolveEpubRemoteProgressAction(
                progression("Text/ch1.xhtml", "2026-12-19T01:00:00Z"),
                remote,
                chapters,
            ),
        )
    }

    @Test
    fun `invalid timestamps cannot manufacture a newer offer`() {
        val local = progression("Text/ch1.xhtml", "not-a-date")
        val remote = progression("Text/ch2.xhtml", "2026-12-19T03:00:00Z")

        assertEquals(EpubRemoteProgressAction.IGNORE, resolveEpubRemoteProgressAction(local, remote, chapters))
        assertEquals(
            EpubRemoteProgressAction.IGNORE,
            resolveEpubRemoteProgressAction(local.copy(modified = "2026-12-19T01:00:00Z"), remote.copy(modified = ""), chapters),
        )
    }
}
