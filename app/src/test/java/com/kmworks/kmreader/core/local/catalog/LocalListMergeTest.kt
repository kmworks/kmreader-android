package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.local.db.LocalCollectionEntity
import com.kmworks.kmreader.core.local.db.LocalCollectionSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalListOrigin
import com.kmworks.kmreader.core.local.db.LocalReadListBookEntity
import com.kmworks.kmreader.core.local.db.LocalReadListEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The editable half of a derived list: what the user added, removed, renamed and deleted has to
 * outlive the rescan that re-derives everything else.
 */
class LocalListMergeTest {

    @Test
    fun `a declared list becomes rows on the first pass`() {
        val derived = derived(collection("Favorites", "s1", "s2"))

        val result = merge(derived)

        assertFalse(result.unchanged)
        assertEquals(listOf("Favorites"), result.collections.map { it.name })
        assertEquals(LocalListOrigin.DERIVED, result.collections.single().origin)
        assertEquals(listOf("s1", "s2"), result.collectionSeries.map { it.seriesId })
    }

    @Test
    fun `a second identical pass writes nothing`() {
        val derived = derived(collection("Favorites", "s1"))
        val first = merge(derived)
        val second = LocalListMerge.merge(
            derived,
            storedOf(first),
            now + 1_000,
        )

        assertTrue(second.unchanged)
        assertEquals(first.collections, second.collections)
    }

    @Test
    fun `a member the user removed stays out while the file still declares it`() {
        val derived = derived(collection("Favorites", "s1", "s2"))
        val first = merge(derived)
        val edited = storedOf(first).let { stored ->
            stored.copy(
                collectionSeries = stored.collectionSeries.map {
                    if (it.seriesId == "s2") it.copy(removed = true) else it
                },
            )
        }

        val result = LocalListMerge.merge(derived, edited, now + 1_000)

        assertEquals(listOf("s1"), result.collectionSeries.filterNot { it.removed }.map { it.seriesId })
        // The tombstone itself survives, which is what stops the next derivation from re-adding s2.
        assertTrue(result.collectionSeries.any { it.seriesId == "s2" && it.removed })
        // And a pass over the merged rows is a no-op: the removal is stable, not re-fought each scan.
        val second = LocalListMerge.merge(derived, storedOf(result), now + 2_000)
        assertTrue(second.unchanged)
    }

    @Test
    fun `a member the user added survives a pass and keeps its position`() {
        val derived = derived(collection("Favorites", "s1"))
        val stored = LocalListMerge.Stored(
            collections = listOf(header("Favorites")),
            collectionSeries = listOf(
                member("Favorites", "s1"),
                member("Favorites", "s9", origin = LocalListOrigin.USER, sortNumber = 4f),
            ),
        )

        val result = LocalListMerge.merge(derived, stored, now)

        assertEquals(listOf("s1", "s9"), result.collectionSeries.sortedBy { it.sortNumber }.map { it.seriesId })
        assertEquals(
            LocalListOrigin.USER,
            result.collectionSeries.single { it.seriesId == "s9" }.origin,
        )
        assertTrue(result.unchanged)
    }

    @Test
    fun `a renamed list keeps the user's name across passes`() {
        val derived = derived(collection("SeriesGroup Name", "s1"))
        val stored = LocalListMerge.Stored(
            collections = listOf(
                header("SeriesGroup Name", name = "Favourites", origin = LocalListOrigin.USER),
            ),
            collectionSeries = listOf(member("SeriesGroup Name", "s1")),
        )

        val result = LocalListMerge.merge(derived, stored, now + 1_000)

        assertEquals("Favourites", result.collections.single().name)
        assertEquals(listOf("s1"), result.collectionSeries.filterNot { it.removed }.map { it.seriesId })
    }

    @Test
    fun `a list the user deleted is not resurrected by the next scan`() {
        val derived = derived(collection("Favorites", "s1"))

        val result = LocalListMerge.merge(
            derived,
            LocalListMerge.Stored(collections = listOf(header("Favorites", deleted = true))),
            now + 1_000,
        )

        assertTrue(result.collections.single().deleted)
        assertTrue(result.collectionSeries.isEmpty())
        assertTrue(result.unchanged)
    }

    @Test
    fun `a list whose declaration disappeared but holds user members becomes the user's`() {
        val stored = LocalListMerge.Stored(
            collections = listOf(header("Favorites")),
            collectionSeries = listOf(member("Favorites", "s9", origin = LocalListOrigin.USER)),
        )

        val result = LocalListMerge.merge(derived(), stored, now + 1_000)

        assertEquals(LocalListOrigin.USER, result.collections.single().origin)
        assertEquals(listOf("s9"), result.collectionSeries.map { it.seriesId })
    }

    @Test
    fun `a declared list with nothing left in it is dropped`() {
        val stored = LocalListMerge.Stored(
            collections = listOf(header("Orphan")),
            collectionSeries = listOf(member("Orphan", "s1")),
        )

        val result = LocalListMerge.merge(derived(), stored, now + 1_000)

        assertTrue(result.collections.isEmpty())
        assertTrue(result.collectionSeries.isEmpty())
        assertFalse(result.unchanged)
    }

    @Test
    fun `read list order comes from the file, then from the user's appends`() {
        val derived = derived(
            readList = listOf(
                LocalLists.DerivedReadList(
                    readListId = "rl",
                    name = "Arc",
                    sourceKind = "story-arc",
                    entries = listOf(LocalLists.Entry("b2", 2f), LocalLists.Entry("b1", 1f)),
                ),
            ),
        )
        val stored = LocalListMerge.Stored(
            readLists = listOf(
                LocalReadListEntity("rl", "Arc", createdAtMs = 1, lastModifiedAtMs = 2),
            ),
            readListBooks = listOf(
                LocalReadListBookEntity("rl", "b9", 9f, LocalListOrigin.USER),
            ),
        )

        val result = LocalListMerge.merge(derived, stored, now)

        assertEquals(listOf("b1", "b2", "b9"), result.readListBooks.sortedBy { it.sortNumber }.map { it.bookId })
    }

    private fun derived(
        vararg collections: LocalLists.DerivedCollection,
        readList: List<LocalLists.DerivedReadList> = emptyList(),
    ) = LocalLists.Derived(collections.toList(), readList)

    private fun collection(name: String, vararg seriesIds: String) =
        LocalLists.DerivedCollection(
            collectionId = "c-$name",
            name = name,
            seriesIds = seriesIds.toList(),
        )

    private fun header(
        id: String,
        name: String = id,
        origin: String = LocalListOrigin.DERIVED,
        deleted: Boolean = false,
    ) = LocalCollectionEntity(
        collectionId = "c-$id",
        name = name,
        createdAtMs = 1,
        lastModifiedAtMs = 2,
        origin = origin,
        deleted = deleted,
    )

    private fun member(
        id: String,
        seriesId: String,
        origin: String = LocalListOrigin.DERIVED,
        sortNumber: Float = 0f,
    ) = LocalCollectionSeriesEntity("c-$id", seriesId, sortNumber, origin)

    private fun storedOf(result: LocalListMerge.Result) = LocalListMerge.Stored(
        collections = result.collections,
        collectionSeries = result.collectionSeries,
        readLists = result.readLists,
        readListBooks = result.readListBooks,
    )

    private fun merge(derived: LocalLists.Derived) = LocalListMerge.merge(derived, LocalListMerge.Stored(), now)

    private companion object {
        const val now = 1_000L
    }
}
