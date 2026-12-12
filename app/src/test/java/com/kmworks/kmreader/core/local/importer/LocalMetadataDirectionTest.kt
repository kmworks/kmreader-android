package com.kmworks.kmreader.core.local.importer

import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalEpub
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The reading direction a local file declares has to reach the series, the way iOS
 * (`LocalMetadataExtractor` / `LocalEpubParser` → `LocalCatalogWriter`) and Komga
 * (`ComicInfoProvider` / `EpubProvider` → series metadata) do it.
 */
class LocalMetadataDirectionTest {

    private val files = mutableListOf<File>()

    @After
    fun cleanUp() {
        files.forEach { it.delete() }
    }

    @Test
    fun `comicinfo manga yesandrighttoleft is rtl`() {
        assertEquals(
            READING_DIRECTION_RIGHT_TO_LEFT,
            ComicInfoParser.parse(comicInfo("<Manga>YesAndRightToLeft</Manga>"), LocalBookFormat.MEDIA_TYPE_ZIP)
                ?.readingDirection,
        )
    }

    @Test
    fun `comicinfo manga no is ltr`() {
        assertEquals(
            READING_DIRECTION_LEFT_TO_RIGHT,
            ComicInfoParser.parse(comicInfo("<Manga>No</Manga>"), LocalBookFormat.MEDIA_TYPE_ZIP)
                ?.readingDirection,
        )
    }

    @Test
    fun `comicinfo manga yes says nothing about direction`() {
        assertNull(
            ComicInfoParser.parse(comicInfo("<Manga>Yes</Manga>"), LocalBookFormat.MEDIA_TYPE_ZIP)
                ?.readingDirection,
        )
    }

    @Test
    fun `comicinfo without manga leaves the direction unset`() {
        assertNull(
            ComicInfoParser.parse(comicInfo(""), LocalBookFormat.MEDIA_TYPE_ZIP)?.readingDirection,
        )
    }

    @Test
    fun `epub page progression maps rtl and ltr only`() {
        assertEquals(
            READING_DIRECTION_RIGHT_TO_LEFT,
            LocalEpub.Package(readingProgression = "rtl").toLocalMetadata().readingDirection,
        )
        assertEquals(
            READING_DIRECTION_LEFT_TO_RIGHT,
            LocalEpub.Package(readingProgression = "ltr").toLocalMetadata().readingDirection,
        )
        assertNull(LocalEpub.Package(readingProgression = "ttb").toLocalMetadata().readingDirection)
        assertNull(LocalEpub.Package().toLocalMetadata().readingDirection)
    }

    @Test
    fun `a series takes the direction most of its volumes declare`() {
        assertEquals(
            READING_DIRECTION_RIGHT_TO_LEFT,
            mostFrequentReadingDirection(
                listOf(READING_DIRECTION_RIGHT_TO_LEFT, READING_DIRECTION_RIGHT_TO_LEFT, READING_DIRECTION_LEFT_TO_RIGHT),
            ),
        )
    }

    @Test
    fun `a series with no declared direction stays unset`() {
        assertNull(mostFrequentReadingDirection(listOf(null, null)))
        assertNull(mostFrequentReadingDirection(emptyList()))
    }

    @Test
    fun `a tie keeps the first direction seen`() {
        assertEquals(
            READING_DIRECTION_LEFT_TO_RIGHT,
            mostFrequentReadingDirection(
                listOf(READING_DIRECTION_LEFT_TO_RIGHT, READING_DIRECTION_RIGHT_TO_LEFT),
            ),
        )
    }

    // ---- fixtures ----

    private fun comicInfo(body: String): File {
        val file = File.createTempFile("kmreader-comicinfo-", ".cbz")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("ComicInfo.xml"))
            zip.write(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <ComicInfo><Title>Book</Title>$body</ComicInfo>
                """.trimIndent().toByteArray(),
            )
            zip.closeEntry()
        }
        return file
    }
}
