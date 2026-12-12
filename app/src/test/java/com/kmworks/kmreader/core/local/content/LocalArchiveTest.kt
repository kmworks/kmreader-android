package com.kmworks.kmreader.core.local.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The ZIP half of [LocalArchive] must keep behaving exactly as before CBR was added. */
class LocalArchiveTest {

    @Test
    fun `zip pages are sorted and system entries are not pages`() {
        val directory = Files.createTempDirectory("local-archive-test").toFile()
        try {
            val archiveFile = File(directory, "book.cbz")
            ZipOutputStream(archiveFile.outputStream()).use { zip ->
                fun add(name: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                add("page10.jpg", "ten".toByteArray())
                add("page2.jpg", "two".toByteArray())
                add("__MACOSX/._page2.jpg", "junk".toByteArray())
                add("ComicInfo.xml", "<ComicInfo/>".toByteArray())
            }

            val archive = LocalArchive.open(archiveFile, LocalBookFormat.MEDIA_TYPE_CBZ)
                ?: throw AssertionError("CBZ could not be opened")
            archive.use {
                assertEquals(listOf("page2.jpg", "page10.jpg"), it.entries)
                assertEquals("<ComicInfo/>", it.comicInfoBytes(1024)?.decodeToString())
                val page = File(directory, "derived/page1.img")
                assertTrue(it.extract(1, page))
                assertEquals("two", page.readText())
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
