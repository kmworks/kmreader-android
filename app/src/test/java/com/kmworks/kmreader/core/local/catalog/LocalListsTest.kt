package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalListSourceKind
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The derivation rules Komga's `ComicInfoProvider` applies to imported lists. */
class LocalListsTest {

    @Test
    fun `a series group makes the series a collection member once`() {
        val derived = LocalLists.derive(
            listOf(
                book("b1", "series-a", LocalBookMetadata(seriesGroups = listOf("Batman"))),
                book("b2", "series-a", LocalBookMetadata(seriesGroups = listOf("Batman"))),
                book("b3", "series-b", LocalBookMetadata(seriesGroups = listOf("Batman"))),
            ),
        )

        assertEquals(1, derived.collections.size)
        val collection = derived.collections.single()
        assertEquals("Batman", collection.name)
        assertEquals(LocalIds.collectionIdFor("Batman"), collection.collectionId)
        assertEquals(listOf("series-a", "series-b"), collection.seriesIds)
    }

    @Test
    fun `a series group on two volumes of the same name is one collection`() {
        val derived = LocalLists.derive(
            listOf(
                book("b1", "series-a", LocalBookMetadata(seriesGroups = listOf("Batman", "Noir"))),
            ),
        )

        assertEquals(listOf("Batman", "Noir"), derived.collections.map { it.name })
    }

    @Test
    fun `alternate series becomes an ordered read list`() {
        val derived = LocalLists.derive(
            listOf(
                book("b2", "series-a", LocalBookMetadata(alternateSeries = "Knightfall", alternateNumber = "2")),
                book("b1", "series-a", LocalBookMetadata(alternateSeries = "Knightfall", alternateNumber = "1")),
            ),
        )

        val readList = derived.readLists.single()
        assertEquals("Knightfall", readList.name)
        assertEquals(LocalListSourceKind.ALTERNATE_SERIES, readList.sourceKind)
        assertEquals(listOf("b1", "b2"), readList.entries.map { it.bookId })
        assertEquals(LocalIds.readListIdFor("Knightfall"), readList.readListId)
    }

    @Test
    fun `story arcs pair their numbers by index`() {
        val derived = LocalLists.derive(
            listOf(
                book(
                    "b1",
                    "series-a",
                    LocalBookMetadata(
                        storyArcs = listOf("Court of Owls", "Night of Owls"),
                        storyArcNumbers = listOf("1", "2"),
                    ),
                ),
            ),
        )

        assertEquals(listOf("Court of Owls", "Night of Owls"), derived.readLists.map { it.name })
        assertEquals(1f, derived.readLists.first { it.name == "Court of Owls" }.entries.single().sortNumber)
        assertEquals(2f, derived.readLists.first { it.name == "Night of Owls" }.entries.single().sortNumber)
        assertTrue(derived.readLists.all { it.sourceKind == LocalListSourceKind.STORY_ARC })
    }

    @Test
    fun `a single story arc number applies to every arc`() {
        val derived = LocalLists.derive(
            listOf(
                book(
                    "b1",
                    "series-a",
                    LocalBookMetadata(
                        storyArcs = listOf("Court of Owls", "Night of Owls"),
                        storyArcNumbers = listOf("4"),
                    ),
                ),
            ),
        )

        assertEquals(listOf(4f, 4f), derived.readLists.map { it.entries.single().sortNumber })
    }

    @Test
    fun `story arcs without numbers keep declaration order`() {
        val derived = LocalLists.derive(
            listOf(
                book("b1", "series-a", LocalBookMetadata(storyArcs = listOf("Court of Owls"))),
                book("b2", "series-a", LocalBookMetadata(storyArcs = listOf("Court of Owls"))),
            ),
        )

        val entries = derived.readLists.single().entries
        assertEquals(listOf("b1", "b2"), entries.map { it.bookId })
        assertEquals(listOf(0f, 0f), entries.map { it.sortNumber })
    }

    @Test
    fun `a duplicate book keeps its lowest number`() {
        val derived = LocalLists.derive(
            listOf(
                book("b1", "series-a", LocalBookMetadata(storyArcs = listOf("Arc"), storyArcNumbers = listOf("5"))),
                book("b1", "series-a", LocalBookMetadata(storyArcs = listOf("Arc"), storyArcNumbers = listOf("2"))),
            ),
        )

        assertEquals(2f, derived.readLists.single().entries.single().sortNumber)
    }

    @Test
    fun `books that declare nothing derive no lists`() {
        val derived = LocalLists.derive(listOf(book("b1", "series-a", LocalBookMetadata())))

        assertTrue(derived.collections.isEmpty())
        assertTrue(derived.readLists.isEmpty())
    }

    @Test
    fun `a book without a series contributes no collection`() {
        val derived = LocalLists.derive(
            listOf(
                book(
                    "b1",
                    seriesId = null,
                    metadata = LocalBookMetadata(seriesGroups = listOf("Orphans")),
                ),
            ),
        )

        assertTrue(derived.collections.isEmpty())
    }

    private fun book(
        bookId: String,
        seriesId: String?,
        metadata: LocalBookMetadata,
    ): LocalBookEntity = LocalBookEntity(
        bookId = bookId,
        libraryId = "local-default",
        seriesId = seriesId,
        title = bookId,
        number = "1",
        mediaType = "application/zip",
        pageCount = 1,
        numberSort = 1f,
        oneshot = false,
        createdAtMs = 1,
        lastModifiedAtMs = 1,
        metadataJson = LocalMetadataCodec.encode(metadata),
        metadataParserVersion = 3,
    )
}
