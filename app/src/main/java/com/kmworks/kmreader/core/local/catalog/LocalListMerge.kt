package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.local.db.LocalCollectionEntity
import com.kmworks.kmreader.core.local.db.LocalCollectionSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalListOrigin
import com.kmworks.kmreader.core.local.db.LocalListSourceKind
import com.kmworks.kmreader.core.local.db.LocalReadListBookEntity
import com.kmworks.kmreader.core.local.db.LocalReadListEntity

/**
 * Folds what the files declare into what the user did, so a list can be both derived and editable.
 *
 * [LocalLists.derive] stays a pure projection of the book rows; this is the second half of the
 * rebuild: the stored rows say which parts of a list the user owns. Four cases, in precedence order:
 *
 * 1. A **user** member is a member, whatever the files say — and keeps its place.
 * 2. A **removed** row is a tombstone: the user took a declared member out, and the next scan must not
 *    put it back.
 * 3. A **derived** member is what the current derivation says.
 * 4. Everything else is gone.
 *
 * A list the user renamed or created is `user`-owned: the derivation may keep filling its members,
 * but its name, order flag and summary are the user's. A list the user deleted is a tombstone row —
 * hidden from every read, and skipped here so a file cannot resurrect it.
 *
 * Nothing here touches the database: the reconciler writes the [Result], which is why the whole
 * policy is testable as a pure function.
 */
object LocalListMerge {

    data class Stored(
        val collections: List<LocalCollectionEntity> = emptyList(),
        val collectionSeries: List<LocalCollectionSeriesEntity> = emptyList(),
        val readLists: List<LocalReadListEntity> = emptyList(),
        val readListBooks: List<LocalReadListBookEntity> = emptyList(),
    )

    /**
     * The rows the catalog should hold. [unchanged] means the stored rows already are this plan,
     * so a foreground rescan that changed nothing does not rewrite every timestamp.
     */
    data class Result(
        val collections: List<LocalCollectionEntity>,
        val collectionSeries: List<LocalCollectionSeriesEntity>,
        val readLists: List<LocalReadListEntity>,
        val readListBooks: List<LocalReadListBookEntity>,
        val unchanged: Boolean,
    )

    fun merge(derived: LocalLists.Derived, stored: Stored, now: Long): Result {
        val collections = mergeCollections(derived.collections, stored, now)
        val readLists = mergeReadLists(derived.readLists, stored, now)
        val unchanged = collections.entries.toSet() == stored.collections.toSet() &&
            collections.members.toSet() == stored.collectionSeries.toSet() &&
            readLists.entries.toSet() == stored.readLists.toSet() &&
            readLists.members.toSet() == stored.readListBooks.toSet()
        return Result(
            collections = collections.entries,
            collectionSeries = collections.members,
            readLists = readLists.entries,
            readListBooks = readLists.members,
            unchanged = unchanged,
        )
    }

    private fun mergeCollections(
        derived: List<LocalLists.DerivedCollection>,
        stored: Stored,
        now: Long,
    ): Merged<LocalCollectionEntity, LocalCollectionSeriesEntity> {
        val headers = stored.collections.associateBy { it.collectionId }
        val rows = stored.collectionSeries.groupBy { it.collectionId }
        val entries = mutableListOf<LocalCollectionEntity>()
        val members = mutableListOf<LocalCollectionSeriesEntity>()
        val derivedIds = derived.map { it.collectionId }.toSet()

        derived.forEach { list ->
            val header = headers[list.collectionId]
            if (header != null && header.deleted) {
                // The user deleted a list the file still declares: keep the tombstone, and drop the
                // members so a stale row cannot reappear through a projection that reads them directly.
                entries += header
                return@forEach
            }
            val storedRows = rows[list.collectionId].orEmpty()
            val merged = linkedMapOf<String, LocalCollectionSeriesEntity>()
            val nextSort = (storedRows.maxOfOrNull { it.sortNumber } ?: 0f) + 1f
            list.seriesIds.forEach { seriesId ->
                merged[seriesId] = LocalCollectionSeriesEntity(
                    collectionId = list.collectionId,
                    seriesId = seriesId,
                    // A position the user gave this series is kept; a series the file newly declares
                    // lands after the members already placed, not on top of them.
                    sortNumber = storedRows.firstOrNull { it.seriesId == seriesId }?.sortNumber ?: nextSort,
                )
            }
            storedRows.filter { it.origin == LocalListOrigin.USER && !it.removed }
                .forEach { merged[it.seriesId] = it }
            storedRows.filter { it.removed }.forEach { merged.remove(it.seriesId) }
            // Nothing declares the list any more and the user put nothing in it: it is over.
            if (merged.isEmpty()) return@forEach
            // A removal is intent too: keep its tombstone, or the next pass cannot tell it happened.
            val tombstones = storedRows.filter { it.removed && it.seriesId !in merged }
            val owned = header?.takeIf { it.origin == LocalListOrigin.USER }
            val name = owned?.name ?: list.name
            // Drag ordering marks the list ordered without renaming it, so that flag is kept for a
            // derived header too — otherwise a rescan would silently undo the manual order.
            val ordered = owned?.ordered ?: header?.ordered ?: false
            val mergedHeader = LocalCollectionEntity(
                collectionId = list.collectionId,
                name = name,
                ordered = ordered,
                sourceKind = header?.sourceKind ?: LocalListSourceKind.SERIES_GROUP,
                createdAtMs = header?.createdAtMs ?: now,
                lastModifiedAtMs = header?.lastModifiedAtMs ?: now,
                origin = header?.origin ?: LocalListOrigin.DERIVED,
            )
            val changed = header == null ||
                header.name != name ||
                header.ordered != ordered ||
                header.deleted ||
                storedRows.toSet() != merged.values.toSet() + tombstones
            entries += if (changed) mergedHeader.copy(lastModifiedAtMs = now) else mergedHeader
            members += merged.values
            members += tombstones
        }

        stored.collections.forEach { header ->
            if (header.collectionId in derivedIds) return@forEach
            val storedRows = rows[header.collectionId].orEmpty()
            val userRows = storedRows.filter { !it.removed && it.origin == LocalListOrigin.USER }
            when {
                // A tombstone stays a tombstone while the list is not declared any more.
                header.deleted -> entries += header
                // A list the user created or renamed is theirs; a derivation that stopped naming it
                // must not take it away.
                header.origin == LocalListOrigin.USER -> {
                    entries += header
                    members += storedRows
                }
                // The declaration disappeared, but the user had put things in it: keep the list, and
                // hand it to them, so nothing they added is lost with the file that introduced it.
                userRows.isNotEmpty() -> {
                    entries += header.copy(origin = LocalListOrigin.USER, lastModifiedAtMs = now)
                    members += storedRows
                }
                // Declared by nothing, owned by nobody.
                else -> Unit
            }
        }
        return Merged(entries, members)
    }

    private fun mergeReadLists(
        derived: List<LocalLists.DerivedReadList>,
        stored: Stored,
        now: Long,
    ): Merged<LocalReadListEntity, LocalReadListBookEntity> {
        val headers = stored.readLists.associateBy { it.readListId }
        val rows = stored.readListBooks.groupBy { it.readListId }
        val entries = mutableListOf<LocalReadListEntity>()
        val members = mutableListOf<LocalReadListBookEntity>()
        val derivedIds = derived.map { it.readListId }.toSet()

        derived.forEach { list ->
            val header = headers[list.readListId]
            if (header != null && header.deleted) {
                entries += header
                return@forEach
            }
            val storedRows = rows[list.readListId].orEmpty()
            val merged = linkedMapOf<String, LocalReadListBookEntity>()
            list.entries.forEach { entry ->
                merged[entry.bookId] = LocalReadListBookEntity(list.readListId, entry.bookId, entry.sortNumber)
            }
            storedRows.filter { it.origin == LocalListOrigin.USER && !it.removed }
                .forEach { merged[it.bookId] = it }
            storedRows.filter { it.removed }.forEach { merged.remove(it.bookId) }
            if (merged.isEmpty()) return@forEach
            val tombstones = storedRows.filter { it.removed && it.bookId !in merged }
            val owned = header?.takeIf { it.origin == LocalListOrigin.USER }
            val name = owned?.name ?: list.name
            val mergedHeader = LocalReadListEntity(
                readListId = list.readListId,
                name = name,
                summary = header?.summary.orEmpty(),
                ordered = owned?.ordered ?: true,
                sourceKind = header?.sourceKind ?: list.sourceKind,
                createdAtMs = header?.createdAtMs ?: now,
                lastModifiedAtMs = header?.lastModifiedAtMs ?: now,
                origin = header?.origin ?: LocalListOrigin.DERIVED,
            )
            val changed = header == null ||
                header.name != name ||
                header.ordered != mergedHeader.ordered ||
                header.deleted ||
                storedRows.toSet() != merged.values.toSet() + tombstones
            entries += if (changed) mergedHeader.copy(lastModifiedAtMs = now) else mergedHeader
            members += merged.values
            members += tombstones
        }

        stored.readLists.forEach { header ->
            if (header.readListId in derivedIds) return@forEach
            val storedRows = rows[header.readListId].orEmpty()
            val userRows = storedRows.filter { !it.removed && it.origin == LocalListOrigin.USER }
            when {
                header.deleted -> entries += header
                header.origin == LocalListOrigin.USER -> {
                    entries += header
                    members += storedRows
                }
                userRows.isNotEmpty() -> {
                    entries += header.copy(origin = LocalListOrigin.USER, lastModifiedAtMs = now)
                    members += storedRows
                }
                else -> Unit
            }
        }
        return Merged(entries, members)
    }

    /** A plan is a header list plus its member rows: they are written and compared together. */
    private data class Merged<H, M>(val entries: List<H>, val members: List<M>)
}
