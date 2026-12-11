package com.kmworks.kmreader.core.local.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows written by an older build must keep decoding: the JSON contract is durable catalog data. */
class LocalMetadataCodecTest {

    @Test
    fun `metadata round-trips`() {
        val metadata = LocalBookMetadata(
            title = "The Black Sword",
            seriesTitle = "Saga",
            number = "3",
            summary = "A summary",
            writers = listOf("Brian K. Vaughan"),
            genres = listOf("Fantasy"),
            publisher = "Image",
            year = 2014,
            seriesGroups = listOf("Batman", "Noir"),
            alternateSeries = "Knightfall",
            alternateNumber = "2",
            storyArcs = listOf("Court of Owls"),
            storyArcNumbers = listOf("1"),
        )

        assertEquals(metadata, LocalMetadataCodec.decode(LocalMetadataCodec.encode(metadata)))
    }

    @Test
    fun `unknown and missing keys decode to defaults`() {
        val decoded = LocalMetadataCodec.decode("""{"title":"Only a title","futureField":42}""")

        assertEquals("Only a title", decoded.title)
        assertEquals("", decoded.seriesTitle)
        assertTrue(decoded.writers.isEmpty())
        assertEquals(null, decoded.year)
        // Rows written before the list fields existed must not turn into "this book belongs nowhere".
        assertTrue(decoded.seriesGroups.isEmpty())
        assertEquals("", decoded.alternateSeries)
        assertTrue(decoded.storyArcs.isEmpty())
    }

    @Test
    fun `a broken or empty row is not an error`() {
        assertEquals(LocalBookMetadata(), LocalMetadataCodec.decode(null))
        assertEquals(LocalBookMetadata(), LocalMetadataCodec.decode(""))
        assertEquals(LocalBookMetadata(), LocalMetadataCodec.decode("not json"))
        assertEquals(LocalBookMetadata(), LocalMetadataCodec.decode("{}"))
    }
}
