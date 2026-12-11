package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalListSourceKind
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec

/**
 * Collections and read lists a local catalog declares through ComicInfo, derived the way Komga's
 * `ComicInfoProvider` derives imported lists.
 *
 * The rules, and why the shapes differ:
 * - `<SeriesGroup>` names **collections**, and a collection holds **series**. The field is read from
 *   one volume, but the membership it implies is the series that volume belongs to.
 * - `<AlternateSeries>` names a **read list** holding **books**, ordered by `<AlternateNumber>`.
 * - `<StoryArc>` names read lists too; `<StoryArcNumber>` orders them, paired with the arcs by index
 *   (one number applies to every arc, no numbers means declaration order).
 *
 * Everything here is a pure function of the catalog rows: the reconciler rebuilds the tables from
 * it after a scan or an import, so a deleted book can never linger inside a list and a parser change
 * re-derives instead of migrating.
 */
object LocalLists {

    data class DerivedCollection(
        val collectionId: String,
        val name: String,
        val seriesIds: List<String>,
    )

    data class DerivedReadList(
        val readListId: String,
        val name: String,
        val sourceKind: String,
        val entries: List<Entry>,
    )

    data class Entry(val bookId: String, val sortNumber: Float)

    data class Derived(
        val collections: List<DerivedCollection>,
        val readLists: List<DerivedReadList>,
    )

    fun derive(books: List<LocalBookEntity>): Derived {
        val collections = linkedMapOf<String, MutableSet<String>>()
        val readLists = linkedMapOf<String, MutableList<Entry>>()
        val readListKinds = linkedMapOf<String, String>()

        books.forEach { book ->
            val metadata = LocalMetadataCodec.decode(book.metadataJson)
            val seriesId = book.seriesId
            if (seriesId != null) {
                metadata.seriesGroups.forEach { group ->
                    collections.getOrPut(group) { linkedSetOf() } += seriesId
                }
            }
            // Alternate series: one list, the volume placed by its alternate number.
            if (metadata.alternateSeries.isNotBlank()) {
                val name = metadata.alternateSeries.trim()
                readListKinds.putIfAbsent(name, LocalListSourceKind.ALTERNATE_SERIES)
                readLists.getOrPut(name) { mutableListOf() } += Entry(
                    bookId = book.bookId,
                    sortNumber = metadata.alternateNumber.toFloatOrNull() ?: 0f,
                )
            }
            storyArcEntries(metadata).forEach { (name, sortNumber) ->
                readListKinds.putIfAbsent(name, LocalListSourceKind.STORY_ARC)
                readLists.getOrPut(name) { mutableListOf() } += Entry(book.bookId, sortNumber)
            }
        }

        return Derived(
            collections = collections.entries
                .sortedBy { it.key }
                .map { (name, seriesIds) ->
                    DerivedCollection(
                        collectionId = LocalIds.collectionIdFor(name),
                        name = name,
                        seriesIds = seriesIds.sorted(),
                    )
                },
            readLists = readLists.entries
                .sortedBy { it.key }
                .map { (name, entries) ->
                    DerivedReadList(
                        readListId = LocalIds.readListIdFor(name),
                        name = name,
                        sourceKind = readListKinds[name] ?: LocalListSourceKind.STORY_ARC,
                        // One book can be listed twice by a sloppy file; the table's primary key is
                        // (list, book), so keep the lowest number instead of failing the insert.
                        entries = entries
                            .groupBy { it.bookId }
                            .map { (bookId, duplicates) ->
                                Entry(bookId, duplicates.minOf { it.sortNumber })
                            }
                            .sortedWith(compareBy({ it.sortNumber }, { it.bookId })),
                    )
                },
        )
    }

    /**
     * `<StoryArc>` and `<StoryArcNumber>`, paired the way Komga pairs them: a missing number list
     * leaves every arc at 0, a single number applies to every arc, and otherwise the numbers follow
     * the arcs by index.
     */
    private fun storyArcEntries(metadata: LocalBookMetadata): List<Pair<String, Float>> {
        val arcs = metadata.storyArcs.map { it.trim() }.filter { it.isNotEmpty() }
        if (arcs.isEmpty()) return emptyList()
        val numbers = metadata.storyArcNumbers.mapNotNull { it.trim().toFloatOrNull() }
        return arcs.mapIndexed { index, arc ->
            arc to when {
                numbers.isEmpty() -> 0f
                numbers.size == 1 -> numbers[0]
                else -> numbers.getOrElse(index) { 0f }
            }
        }
    }
}
