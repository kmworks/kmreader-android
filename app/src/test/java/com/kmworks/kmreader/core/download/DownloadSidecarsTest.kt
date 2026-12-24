package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.epub.EpubLinkDto
import com.kmworks.kmreader.core.epub.EpubManifestDto
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Offline `.epubDivina` sidecars and page-number → zip-entry mapping (mirrors iOS `page.fileName`). */
class DownloadSidecarsTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `pages sidecar round trips fileName and dimensions`() {
        val dir = temp.newFolder("pages")
        val pages = listOf(
            PageDto(fileName = "OEBPS/images/z.jpg", number = 1, width = 1200, height = 1800),
            PageDto(fileName = "OEBPS/images/a.jpg", number = 2, width = 800, height = 1280),
        )

        assertTrue(DownloadSidecars.writePages(dir, pages))
        assertEquals(pages, DownloadSidecars.readPages(dir))
    }

    @Test
    fun `divina manifest sidecar round trips nested toc and reading order`() {
        val dir = temp.newFolder("manifest")
        val manifest = EpubManifestDto(
            readingOrder = listOf(
                EpubLinkDto(href = "OEBPS/images/1.jpg", type = "image/jpeg"),
                EpubLinkDto(href = "OEBPS/images/2.jpg", type = "image/jpeg"),
            ),
            toc = listOf(
                EpubLinkDto(
                    href = "OEBPS/images/1.jpg",
                    title = "Chapter 1",
                    children = listOf(EpubLinkDto(href = "OEBPS/images/2.jpg", title = "Part A")),
                ),
            ),
        )

        assertTrue(DownloadSidecars.writeDivinaManifest(dir, manifest))
        assertEquals(manifest, DownloadSidecars.readDivinaManifest(dir))
    }

    @Test
    fun `corrupt sidecars read as empty list or null`() {
        val dir = temp.newFolder("corrupt")
        File(dir, DownloadMeta.PAGES_FILE).writeText("{not-json")
        File(dir, DownloadMeta.DIVINA_MANIFEST_FILE).writeText("{not-json")

        assertEquals(emptyList<PageDto>(), DownloadSidecars.readPages(dir))
        assertNull(DownloadSidecars.readDivinaManifest(dir))
    }

    @Test
    fun `sidecars never count as page images in legacy page downloads`() {
        val dir = temp.newFolder("pages-kind")
        DownloadMeta.write(dir, "Legacy", 1, DownloadKind.Pages, DownloadSpec.FORMAT_IMAGES)
        File(dir, "001.jpg").writeText("image")
        assertTrue(DownloadSidecars.writePages(dir, listOf(PageDto(fileName = "a.jpg", number = 1))))
        assertTrue(
            DownloadSidecars.writeDivinaManifest(
                dir,
                EpubManifestDto(readingOrder = listOf(EpubLinkDto(href = "a.jpg"))),
            ),
        )

        val meta = DownloadMeta.read(dir)!!
        assertEquals(1, meta.pageFiles(dir).size)
        assertEquals(1, DownloadMeta.pageFileCount(dir))
        assertTrue(meta.isComplete(dir))
    }

    @Test
    fun `page fileName mapping wins over natural filename sort`() {
        val pages = listOf(
            PageDto(fileName = "OEBPS/images/z.jpg", number = 1),
            PageDto(fileName = "OEBPS/images/a.jpg", number = 2),
        )
        // Natural order would swap a.jpg and z.jpg; Komga's page metadata order is authoritative.
        val zipNames = listOf("OEBPS/images/a.jpg", "OEBPS/images/z.jpg")

        assertEquals(
            mapOf(1 to "OEBPS/images/z.jpg", 2 to "OEBPS/images/a.jpg"),
            resolveArchivePageEntries(pages, zipNames),
        )
    }

    @Test
    fun `page fileName mapping tolerates fragments percent encoding and case differences`() {
        val pages = listOf(
            PageDto(fileName = "./OEBPS/images/My%20Page.jpg#p=1", number = 1),
            PageDto(fileName = "OEBPS/images/sub/../Page2.png", number = 2),
            PageDto(fileName = "images/a+b.jpg", number = 3),
        )
        val zipNames = listOf(
            "oebps/images/my page.jpg",
            "OEBPS/images/page2.png",
            "images/a+b.jpg",
        )

        assertEquals(
            mapOf(
                1 to "oebps/images/my page.jpg",
                2 to "OEBPS/images/page2.png",
                3 to "images/a+b.jpg",
            ),
            resolveArchivePageEntries(pages, zipNames),
        )
    }

    @Test
    fun `literal hash in archive paths never collapses distinct entries`() {
        val pages = listOf(
            PageDto(fileName = "OEBPS\\p#1.jpg", number = 1),
            PageDto(fileName = "OEBPS\\p#2.jpg", number = 2),
        )
        val zipNames = listOf("OEBPS/p#1.jpg", "OEBPS/p#2.jpg")

        assertEquals(
            mapOf(1 to "OEBPS/p#1.jpg", 2 to "OEBPS/p#2.jpg"),
            resolveArchivePageEntries(pages, zipNames),
        )
    }
}
