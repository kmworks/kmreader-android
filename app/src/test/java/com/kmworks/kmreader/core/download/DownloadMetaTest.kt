package com.kmworks.kmreader.core.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A saved cover lives in the download directory but is neither a page nor the content file, so it
 * must not make a page download look complete or break a single-file download's integrity check.
 */
class DownloadMetaTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `owner namespace round trips and legacy metadata stays unowned`() {
        val ownedDir = temporaryFolder.newFolder()
        DownloadMeta.write(
            ownedDir,
            title = "Owned",
            pageCount = 1,
            kind = DownloadKind.Pages,
            format = DownloadSpec.FORMAT_IMAGES,
            cacheNamespace = "https://komga.example.com#alice",
        )
        val legacyDir = temporaryFolder.newFolder()
        DownloadMeta.write(
            legacyDir,
            title = "Legacy",
            pageCount = 1,
            kind = DownloadKind.Pages,
            format = DownloadSpec.FORMAT_IMAGES,
        )

        assertEquals("https://komga.example.com#alice", DownloadMeta.read(ownedDir)?.cacheNamespace)
        assertEquals("", DownloadMeta.read(legacyDir)?.cacheNamespace)
    }

    @Test
    fun `owned metadata is only usable by its instance and legacy metadata is unrestricted`() {
        val owned = DownloadMeta("Book", 1, DownloadKind.Pages, "images", "server-a#alice")
        val legacy = DownloadMeta("Book", 1, DownloadKind.Pages, "images")

        assertTrue(owned.isUsableWith("server-a#alice"))
        assertFalse(owned.isUsableWith("server-b#alice"))
        assertTrue(legacy.isUsableWith("server-b#alice"))
    }

    @Test
    fun `saved cover is not counted as a page`() {
        val dir = temporaryFolder.newFolder()
        File(dir, "001.jpg").writeText("page")
        File(dir, DownloadMeta.COVER_FILE).writeText("cover")
        val meta = DownloadMeta(
            title = "Book",
            pageCount = 1,
            kind = DownloadKind.Pages,
            format = DownloadSpec.FORMAT_IMAGES,
        )

        assertEquals(1, meta.pageFiles(dir).size)
        assertEquals(1, DownloadMeta.pageFileCount(dir))
        assertTrue(meta.isComplete(dir))
        assertNotNull(meta.coverFile(dir))
    }

    @Test
    fun `missing cover does not affect page completeness`() {
        val dir = temporaryFolder.newFolder()
        File(dir, "001.jpg").writeText("page")
        val meta = DownloadMeta(
            title = "Book",
            pageCount = 1,
            kind = DownloadKind.Pages,
            format = DownloadSpec.FORMAT_IMAGES,
        )

        assertTrue(meta.isComplete(dir))
        assertNull(meta.coverFile(dir))
    }

    @Test
    fun `a partial page directory is not a complete book`() {
        val dir = temporaryFolder.newFolder()
        File(dir, "001.jpg").writeText("page 1")
        File(dir, "002.jpg").writeText("page 2")
        val meta = DownloadMeta("Book", 4, DownloadKind.Pages, "images")

        assertFalse(meta.isComplete(dir))
        File(dir, "003.jpg").writeText("page 3")
        File(dir, "004.jpg").writeText("page 4")
        assertTrue(meta.isComplete(dir))
    }

    @Test
    fun `cover does not stand in for a single-file download`() {
        val dir = temporaryFolder.newFolder()
        File(dir, DownloadMeta.COVER_FILE).writeText("cover")
        val meta = DownloadMeta(
            title = "Book",
            pageCount = 1,
            kind = DownloadKind.Pdf,
            format = "pdf",
        )

        assertFalse(meta.isComplete(dir))
        assertNotNull(meta.coverFile(dir))
    }

    @Test
    fun `leftover container files from a previous download kind do not count as pages`() {
        val dir = temporaryFolder.newFolder()
        File(dir, "001.jpg").writeText("page")
        File(dir, "book.epub").writeText("old container")
        File(dir, "book.pdf").writeText("old pdf")
        val meta = DownloadMeta("Book", 2, DownloadKind.Pages, "images")

        assertEquals(1, meta.pageFiles(dir).size)
        assertEquals(1, DownloadMeta.pageFileCount(dir))
        assertFalse(meta.isComplete(dir))
    }
}
