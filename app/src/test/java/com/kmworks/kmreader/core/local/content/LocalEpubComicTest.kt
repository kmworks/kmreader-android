package com.kmworks.kmreader.core.local.content

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the comic-EPUB heuristic.
 *
 * The parent-relative case is the one that used to fail: a comic stores pages under `text/` and
 * images under `images/`, so every `<img src>` is `../images/…`. Resolving the href on its own
 * before joining it to the page directory dropped the `../`, the manifest lookup missed, and the
 * whole book was routed to the EPUB reader. iOS (`LocalEpubXMLSupport.resolveHref`) and Komga
 * (`Path.resolve`) join first and normalize once, which is what these tests pin down.
 */
class LocalEpubComicTest {

    private val files = mutableListOf<File>()

    @After
    fun cleanUp() {
        files.forEach { it.delete() }
    }

    @Test
    fun `parent relative image paths resolve against the page directory`() {
        val epub = epub {
            page("p1", "text/p001.xhtml", """<img src="../images/p001.jpg"/>""")
            page("p2", "text/p002.xhtml", """<img src="../images/p002.jpg"/>""")
            image("i1", "images/p001.jpg")
            image("i2", "images/p002.jpg")
        }

        val pages = LocalEpub.comicPages(epub)

        assertEquals(listOf("OEBPS/images/p001.jpg", "OEBPS/images/p002.jpg"), pages.map { it.href })
        assertTrue(pages.all { it.mediaType == "image/jpeg" })
    }

    @Test
    fun `root relative image paths are not prefixed with the opf directory`() {
        val epub = epub {
            // `/OEBPS/images/…` is resolved against the archive root, so the page directory
            // (`OEBPS/text`) must not be prepended a second time.
            page("p1", "text/p001.xhtml", """<img src="/OEBPS/images/p001.jpg"/>""")
            image("i1", "images/p001.jpg")
        }

        assertEquals(listOf("OEBPS/images/p001.jpg"), LocalEpub.comicPages(epub).map { it.href })
    }

    @Test
    fun `an svg image xlink href is a page image`() {
        val epub = epub {
            page(
                "p1",
                "text/p001.xhtml",
                """<svg xmlns="http://www.w3.org/2000/svg"><image xlink:href="../images/p001.png"/></svg>""",
            )
            image("i1", "images/p001.png", "image/png")
        }

        val pages = LocalEpub.comicPages(epub)

        assertEquals("OEBPS/images/p001.png", pages.single().href)
        assertEquals("image/png", pages.single().mediaType)
    }

    @Test
    fun `an image repeated on one page counts once`() {
        val epub = epub {
            page(
                "p1",
                "text/p001.xhtml",
                """<img src="../images/p001.jpg"/><img src="../images/p001.jpg"/>""",
            )
            image("i1", "images/p001.jpg")
        }

        assertEquals(listOf("OEBPS/images/p001.jpg"), LocalEpub.comicPages(epub).map { it.href })
    }

    @Test
    fun `a percent encoded href resolves to the decoded archive entry`() {
        val epub = epub {
            page("p1", "text/p001.xhtml", """<img src="../images/p%20001.jpg"/>""")
            image("i1", "images/p%20001.jpg")
        }

        assertEquals(listOf("OEBPS/images/p 001.jpg"), LocalEpub.comicPages(epub).map { it.href })
    }

    @Test
    fun `a prose page disqualifies the whole book`() {
        val epub = epub {
            page(
                "p1",
                "text/p001.xhtml",
                """<p>This page carries a caption long enough to be prose.</p><img src="../images/p001.jpg"/>""",
            )
            image("i1", "images/p001.jpg")
        }

        assertTrue(LocalEpub.comicPages(epub).isEmpty())
    }

    @Test
    fun `the image count must match the spine length`() {
        val epub = epub {
            page("p1", "text/p001.xhtml", """<img src="../images/p001.jpg"/>""")
            page("p2", "text/p002.xhtml", """<p></p>""")
            image("i1", "images/p001.jpg")
        }

        assertTrue(LocalEpub.comicPages(epub).isEmpty())
    }

    @Test
    fun `an svg page image keeps the book on the epub reader`() {
        val epub = epub {
            page("p1", "text/p001.xhtml", """<img src="../images/p001.svg"/>""")
            image("i1", "images/p001.svg", "image/svg+xml")
        }

        assertTrue(LocalEpub.comicPages(epub).isEmpty())
    }

    @Test
    fun `a missing archive image disqualifies the book`() {
        val epub = epub {
            page("p1", "text/p001.xhtml", """<img src="../images/missing.jpg"/>""")
        }

        assertTrue(LocalEpub.comicPages(epub).isEmpty())
    }

    // ---- fixtures ----

    private fun epub(block: Builder.() -> Unit): File {
        val file = Builder().apply(block).build()
        files += file
        return file
    }

    private class Builder {
        private val items = mutableListOf<Item>()
        private val spine = mutableListOf<String>()

        fun page(id: String, href: String, body: String) = apply {
            spine += id
            items += Item(id, href, "application/xhtml+xml", xhtml(body).toByteArray())
        }

        fun image(id: String, href: String, mediaType: String = "image/jpeg") = apply {
            items += Item(id, href, mediaType, if (mediaType == "image/png") PNG else JPEG)
        }

        fun build(): File {
            val manifest = items.joinToString("") {
                """<item id="${it.id}" href="${it.href}" media-type="${it.mediaType}"/>"""
            }
            val opf = """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                  <metadata><dc:title xmlns:dc="http://purl.org/dc/elements/1.1/">Comic</dc:title></metadata>
                  <manifest>$manifest</manifest>
                  <spine>${spine.joinToString("") { """<itemref idref="$it"/>""" }}</spine>
                </package>
            """.trimIndent()
            val container = """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
            """.trimIndent()

            val file = File.createTempFile("kmreader-comic-", ".epub")
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putStored("mimetype", "application/epub+zip".toByteArray())
                zip.putEntry("META-INF/container.xml", container.toByteArray())
                zip.putEntry("OEBPS/content.opf", opf.toByteArray())
                items.forEach { item ->
                    zip.putEntry("OEBPS/${item.href}", item.bytes)
                }
            }
            return file
        }

        private fun xhtml(body: String): String = """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
              <head><title>page</title></head>
              <body>$body</body>
            </html>
        """.trimIndent()

        private fun ZipOutputStream.putEntry(name: String, bytes: ByteArray) {
            putNextEntry(ZipEntry(name))
            write(bytes)
            closeEntry()
        }

        private fun ZipOutputStream.putStored(name: String, bytes: ByteArray) {
            val crc = CRC32().apply { update(bytes) }
            putNextEntry(
                ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    this.crc = crc.value
                },
            )
            write(bytes)
            closeEntry()
        }
    }

    private data class Item(val id: String, val href: String, val mediaType: String, val bytes: ByteArray)

    private companion object {
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(32)
        val PNG = byteArrayOf(
            0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
            0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
        ) + ByteArray(32)
    }
}
