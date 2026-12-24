package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.data.Book
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The download kind decides what the worker fetches and what "downloaded" means afterwards, so the
 * media-type mapping and the meta round-trip (including legacy directories) are pinned down here.
 */
class DownloadKindTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `pdf media downloads the whole pdf file`() {
        val spec = DownloadSpec.forMedia("application/pdf", epubDivinaCompatible = false)

        assertEquals(DownloadKind.Pdf, spec.kind)
        assertEquals("pdf", spec.format)
    }

    @Test
    fun `divina epub downloads whole epub like ios while text epub stays webpub`() {
        val divina = DownloadSpec.forMedia("application/epub+zip", epubDivinaCompatible = true)
        val webPub = DownloadSpec.forMedia("application/epub+zip", epubDivinaCompatible = false)

        assertEquals(DownloadKind.EpubDivina, divina.kind)
        assertEquals("epub", divina.format)
        assertTrue(divina.kind.isSingleFile)
        assertEquals(DownloadKind.Epub, webPub.kind)
        assertEquals("epub", webPub.format)
    }

    @Test
    fun `zip comic archives download as one archive file`() {
        val spec = DownloadSpec.forMedia("application/vnd.comicbook+zip", epubDivinaCompatible = false)

        assertEquals(DownloadKind.Archive, spec.kind)
        assertEquals("cbz", spec.format)
    }

    @Test
    fun `rar archives keep page downloads because java zip cannot read them`() {
        val spec = DownloadSpec.forMedia("application/vnd.comicbook-rar", epubDivinaCompatible = false)

        assertEquals(DownloadKind.Pages, spec.kind)
        assertEquals(DownloadSpec.FORMAT_IMAGES, spec.format)
    }

    @Test
    fun `unknown media falls back to page downloads`() {
        assertEquals(DownloadKind.Pages, DownloadSpec.forMedia("", false).kind)
        assertEquals(DownloadKind.Pages, DownloadSpec.forMedia("application/octet-stream", false).kind)
    }

    @Test
    fun `legacy download kinds infer safe offline media types`() {
        assertEquals("application/epub+zip", DownloadSpec.inferredMediaType(DownloadKind.Epub, "epub"))
        assertEquals("application/epub+zip", DownloadSpec.inferredMediaType(DownloadKind.EpubDivina, "epub"))
        assertEquals("application/pdf", DownloadSpec.inferredMediaType(DownloadKind.Pdf, "pdf"))
        assertEquals(
            "application/vnd.comicbook+zip",
            DownloadSpec.inferredMediaType(DownloadKind.Archive, "cbz"),
        )
        assertEquals("application/zip", DownloadSpec.inferredMediaType(DownloadKind.Archive, "zip"))
        assertEquals("", DownloadSpec.inferredMediaType(DownloadKind.Pages, DownloadSpec.FORMAT_IMAGES))
    }

    @Test
    fun `downloaded media metadata preserves offline reader routes`() {
        assertOfflineReaderRoute(DownloadKind.Epub, "epub", "application/epub+zip", false, "EPUB")
        assertOfflineReaderRoute(
            DownloadKind.EpubDivina,
            "epub",
            "application/epub+zip",
            true,
            "CBZ",
        )
        assertOfflineReaderRoute(
            DownloadKind.Pages,
            DownloadSpec.FORMAT_IMAGES,
            "application/epub+zip",
            true,
            "CBZ",
        )
        assertOfflineReaderRoute(DownloadKind.Pdf, "pdf", "application/pdf", false, "PDF")
        assertOfflineReaderRoute(
            DownloadKind.Archive,
            "cbz",
            "application/vnd.comicbook+zip",
            false,
            "CBZ",
        )
        assertOfflineReaderRoute(DownloadKind.Archive, "zip", "application/zip", false, "CBZ")
        assertOfflineReaderRoute(DownloadKind.Pages, DownloadSpec.FORMAT_IMAGES, "", false, "CBZ")
    }

    @Test
    fun `kind meta values round trip and unknown values are legacy pages`() {
        DownloadKind.entries.forEach { kind ->
            assertEquals(kind, DownloadKind.fromMeta(kind.metaValue))
        }
        assertEquals(DownloadKind.EpubDivina, DownloadKind.fromMeta("epubDivina"))
        assertEquals(DownloadKind.EpubDivina, DownloadKind.fromMeta("EPUBDIVINA"))
        assertEquals(DownloadKind.Pages, DownloadKind.fromMeta(null))
        assertEquals(DownloadKind.Pages, DownloadKind.fromMeta("something-new"))
    }

    @Test
    fun `legacy directory without kind reads as completed page download`() {
        val dir = temp.newFolder("book-legacy")
        File(dir, DownloadWorker.META_FILE).writeText("title=Legacy\npageCount=2\n")
        File(dir, "001.jpg").writeText("a")
        File(dir, "002.jpg").writeText("b")

        val meta = DownloadMeta.read(dir)!!

        assertEquals(DownloadKind.Pages, meta.kind)
        assertEquals(DownloadSpec.FORMAT_IMAGES, meta.fileFormat)
        assertTrue(meta.isComplete(dir))
    }

    @Test
    fun `legacy directory with missing pages is incomplete`() {
        val dir = temp.newFolder("book-partial")
        File(dir, DownloadWorker.META_FILE).writeText("title=Partial\npageCount=3\n")
        File(dir, "001.jpg").writeText("a")

        assertFalse(DownloadMeta.read(dir)!!.isComplete(dir))
    }

    @Test
    fun `single file download is complete only when the container exists`() {
        val dir = temp.newFolder("book-archive")
        DownloadMeta.write(dir, "Archive Book", 4, DownloadKind.Archive, "cbz")

        val meta = DownloadMeta.read(dir)!!

        assertEquals(DownloadKind.Archive, meta.kind)
        assertEquals("cbz", meta.fileFormat)
        assertFalse(meta.isComplete(dir))

        File(dir, DownloadMeta.fileName("cbz")).writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(meta.isComplete(dir))
    }

    @Test
    fun `partial single file download is not a completed book`() {
        val dir = temp.newFolder("book-pdf")
        DownloadMeta.write(dir, "PDF Book", 10, DownloadKind.Pdf, "pdf")
        File(dir, "book.pdf.${DownloadMeta.PART_SUFFIX}").writeBytes(byteArrayOf(1))

        assertFalse(DownloadMeta.read(dir)!!.isComplete(dir))
    }

    private fun assertOfflineReaderRoute(
        kind: DownloadKind,
        format: String,
        mediaType: String,
        epubDivinaCompatible: Boolean,
        expectedRoute: String,
    ) {
        val downloaded = DownloadedBookUi(
            bookDtoId = "book-id",
            title = "Book",
            pageCount = 1,
            sizeBytes = 1,
            kind = kind,
            format = format,
            mediaType = mediaType,
            epubDivinaCompatible = epubDivinaCompatible,
        )
        val offlineBook = Book(
            id = 1,
            number = "",
            title = downloaded.title,
            seriesTitle = "",
            hue = 0f,
            pageCount = downloaded.pageCount,
            progress = null,
            mediaType = downloaded.mediaType,
            epubDivinaCompatible = downloaded.epubDivinaCompatible,
        )
        assertEquals(expectedRoute, offlineBook.readerFormat)
    }
}
