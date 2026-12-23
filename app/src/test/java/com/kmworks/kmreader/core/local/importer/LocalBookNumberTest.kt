package com.kmworks.kmreader.core.local.importer

import com.kmworks.kmreader.core.local.content.LocalEpub
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LocalBookNumberTest {

    private val files = mutableListOf<File>()

    @After
    fun cleanUp() {
        files.forEach { it.delete() }
    }

    @Test
    fun `common file name number styles are recognized`() {
        val cases = mapOf(
            "Series #3.cbz" to "3",
            "Series_03.cbz" to "03",
            "Series c003.cbz" to "003",
            "05. Title.cbz" to "05",
            "第07巻.cbz" to "07",
            "T08.cbz" to "08",
            "Title (9).cbz" to "9",
            "Title (Ch. 3).cbz" to "3",
        )

        cases.forEach { (name, expected) ->
            assertEquals(name, expected, LocalBookNumber.fromFileName(name, null))
        }
    }

    @Test
    fun `chapter outranks volume and leading numbering does not take a later title digit`() {
        assertEquals("3", LocalBookNumber.fromFileName("Title v2011 #3.cbz", "Title"))
        assertEquals("4", LocalBookNumber.fromFileName("Title Vol.1 Ch.4.cbz", "Title"))
        assertEquals("01", LocalBookNumber.fromFileName("01 - The 3 Kings.cbz", null))
    }

    @Test
    fun `series title is stripped before reading the number`() {
        assertEquals("03", LocalBookNumber.fromFileName("100 Lanterns 03.cbz", "100 Lanterns"))
        assertEquals("100", LocalBookNumber.fromFileName("100 Lanterns.cbz", "100 Lanterns"))
        assertEquals(
            "07",
            LocalBookNumber.fromFileName("[Group] 100 Lanterns_07.cbz", "[Group] 100 Lanterns"),
        )
    }

    @Test
    fun `metadata number wins over the file name`() {
        assertEquals("12", LocalBookNumber.resolve("12", "Title #3.cbz", "Title"))
        assertEquals("3", LocalBookNumber.resolve("not-a-number", "Title #3.cbz", "Title"))
    }

    @Test
    fun `calibre index is ignored without a series and retained with one`() {
        val withoutSeries = epubWithCalibreIndex(series = null)
        val withSeries = epubWithCalibreIndex(series = "A Series")

        val noSeriesPackage = LocalEpub.parse(withoutSeries)
        val seriesPackage = LocalEpub.parse(withSeries)
        assertNotNull(noSeriesPackage)
        assertNotNull(seriesPackage)
        assertEquals("", noSeriesPackage?.seriesNumber)
        assertEquals("1", seriesPackage?.seriesNumber)
    }

    private fun epubWithCalibreIndex(series: String?): File {
        val file = File.createTempFile("kmreader-number-", ".epub")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>
                """.trimIndent().toByteArray(),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
            val seriesMeta = series?.let { """<meta name="calibre:series" content="$it"/>""" }.orEmpty()
            zip.write(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                  <metadata>
                    <dc:title xmlns:dc="http://purl.org/dc/elements/1.1/">Book</dc:title>
                    $seriesMeta
                    <meta name="calibre:series_index" content="1"/>
                  </metadata>
                  <manifest><item id="p1" href="p1.xhtml" media-type="application/xhtml+xml"/></manifest>
                  <spine><itemref idref="p1"/></spine>
                </package>
                """.trimIndent().toByteArray(),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/p1.xhtml"))
            zip.write("<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><p>Text</p></body></html>".toByteArray())
            zip.closeEntry()
        }
        return file
    }
}
