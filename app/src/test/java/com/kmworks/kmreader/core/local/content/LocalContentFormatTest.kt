package com.kmworks.kmreader.core.local.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Page ordering and format sniffing of the managed importer.
 *
 * `ComicInfoParser` is deliberately not covered here: it parses through Android's pull parser, which
 * the JVM test runtime does not implement, so a test would only assert the stub's behaviour.
 */
class LocalContentFormatTest {

    @Test
    fun `archive pages sort numerically not lexicographically`() {
        val names = listOf("page10.jpg", "page2.jpg", "page1.jpg", "page20.jpg", "page3.jpg")
        assertEquals(
            listOf("page1.jpg", "page2.jpg", "page3.jpg", "page10.jpg", "page20.jpg"),
            names.sortedWith(NaturalOrder),
        )
    }

    @Test
    fun `directories and chapters stay together in order`() {
        val names = listOf("ch2/10.jpg", "ch2/9.jpg", "ch10/1.jpg", "ch2/1.jpg")
        assertEquals(
            listOf("ch2/1.jpg", "ch2/9.jpg", "ch2/10.jpg", "ch10/1.jpg"),
            names.sortedWith(NaturalOrder),
        )
    }

    @Test
    fun `case does not reorder a run of pages`() {
        val names = listOf("B.jpg", "a.jpg", "C.jpg")
        assertEquals(listOf("a.jpg", "B.jpg", "C.jpg"), names.sortedWith(NaturalOrder))
    }

    @Test
    fun `media type comes from the extension and never from a lying mime`() {
        assertEquals(LocalBookFormat.MEDIA_TYPE_CBZ, LocalBookFormat.mediaTypeFor("Saga 01.cbz"))
        assertEquals(LocalBookFormat.MEDIA_TYPE_ZIP, LocalBookFormat.mediaTypeFor("Saga 01.ZIP"))
        assertEquals(LocalBookFormat.MEDIA_TYPE_PDF, LocalBookFormat.mediaTypeFor("Manual.pdf"))
        // A .cbz reported as octet-stream is still a CBZ; an unknown extension is not a book.
        assertEquals(
            LocalBookFormat.MEDIA_TYPE_CBZ,
            LocalBookFormat.mediaTypeFor("no-extension", "application/vnd.comicbook+zip"),
        )
        assertNull(LocalBookFormat.mediaTypeFor("notes.txt"))
        assertNull(LocalBookFormat.mediaTypeFor("book.cbr"))
        assertNull(LocalBookFormat.mediaTypeFor("book.rar"))
    }

    @Test
    fun `only image entries are pages`() {
        assertTrue(LocalBookFormat.isImageEntry("001.jpg"))
        assertTrue(LocalBookFormat.isImageEntry("folder/002.PNG"))
        assertTrue(LocalBookFormat.isImageEntry("003.webp"))
        assertEquals(false, LocalBookFormat.isImageEntry("ComicInfo.xml"))
        assertEquals(false, LocalBookFormat.isImageEntry("folder/"))
    }

    @Test
    fun `format families do not overlap`() {
        assertTrue(LocalBookFormat.isArchive(LocalBookFormat.MEDIA_TYPE_CBZ))
        assertTrue(LocalBookFormat.isArchive(LocalBookFormat.MEDIA_TYPE_ZIP))
        assertEquals(false, LocalBookFormat.isArchive(LocalBookFormat.MEDIA_TYPE_PDF))
        assertTrue(LocalBookFormat.isPdf(LocalBookFormat.MEDIA_TYPE_PDF))
    }
}
