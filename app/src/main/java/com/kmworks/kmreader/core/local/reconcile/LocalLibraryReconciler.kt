package com.kmworks.kmreader.core.local.reconcile

import androidx.room.withTransaction
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.catalog.LocalListMerge
import com.kmworks.kmreader.core.local.catalog.LocalLists
import com.kmworks.kmreader.core.local.content.LocalComicPages
import com.kmworks.kmreader.core.local.content.LocalEpub
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalCollectionEntity
import com.kmworks.kmreader.core.local.db.LocalCollectionSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalLibraryDatabase
import com.kmworks.kmreader.core.local.db.LocalListOrigin
import com.kmworks.kmreader.core.local.db.LocalListSourceKind
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import com.kmworks.kmreader.core.local.importer.LocalSeriesMetadata
import com.kmworks.kmreader.core.local.importer.mostFrequentReadingDirection
import com.kmworks.kmreader.core.local.db.LocalReadListBookEntity
import com.kmworks.kmreader.core.local.db.LocalReadListEntity
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalSourceEntity
import com.kmworks.kmreader.core.local.storage.LocalStorageLayout
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Catalog operations the reconciler needs, kept behind an interface so ownership logic is testable. */
interface LocalCatalogStore {
    suspend fun <T> transaction(block: suspend () -> T): T

    suspend fun source(libraryId: String): LocalSourceEntity?
    suspend fun book(bookId: String): LocalBookEntity?
    suspend fun series(seriesId: String): LocalSeriesEntity?
    suspend fun fileForBook(bookId: String): LocalBookFileEntity?
    suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity?
    suspend fun filesForLibrary(libraryId: String): List<LocalBookFileEntity>
    suspend fun booksForLibrary(libraryId: String): List<LocalBookEntity>
    suspend fun seriesForLibrary(libraryId: String): List<LocalSeriesEntity>
    suspend fun allProgress(): List<LocalReadingProgressEntity>
    suspend fun allBooks(): List<LocalBookEntity>
    suspend fun collections(): List<LocalCollectionEntity>
    suspend fun collection(collectionId: String): LocalCollectionEntity?
    suspend fun readLists(): List<LocalReadListEntity>
    suspend fun readList(readListId: String): LocalReadListEntity?
    suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity>
    suspend fun collectionSeriesFor(collectionId: String): List<LocalCollectionSeriesEntity>
    suspend fun allReadListBooks(): List<LocalReadListBookEntity>
    suspend fun readListBooksFor(readListId: String): List<LocalReadListBookEntity>
    suspend fun maxCollectionSeriesSort(collectionId: String): Float?
    suspend fun maxReadListBookSort(readListId: String): Float?

    suspend fun upsertBook(book: LocalBookEntity)
    suspend fun upsertFile(file: LocalBookFileEntity)
    suspend fun upsertSeries(series: LocalSeriesEntity)
    suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>)
    suspend fun deleteBookMetadata(bookId: String)
    suspend fun deleteBookCascade(bookId: String)
    suspend fun deleteSeriesRow(seriesId: String)
    suspend fun deleteSeriesForLibrary(libraryId: String)
    suspend fun deleteSeriesSourcesForLibrary(libraryId: String)
    suspend fun deleteSourceRow(libraryId: String)
    suspend fun upsertCollection(collection: LocalCollectionEntity)
    suspend fun upsertCollectionSeries(entries: List<LocalCollectionSeriesEntity>)
    suspend fun deleteCollectionSeries(collectionId: String)
    suspend fun deleteCollectionSeriesRow(collectionId: String, seriesId: String)
    suspend fun deleteCollectionRow(collectionId: String)
    suspend fun upsertReadList(readList: LocalReadListEntity)
    suspend fun upsertReadListBooks(entries: List<LocalReadListBookEntity>)
    suspend fun deleteReadListBooks(readListId: String)
    suspend fun deleteReadListBookRow(readListId: String, bookId: String)
    suspend fun deleteReadListRow(readListId: String)
    suspend fun deleteAllCollections()
    suspend fun deleteAllCollectionSeries()
    suspend fun deleteAllReadLists()
    suspend fun deleteAllReadListBooks()
}

class RoomLocalCatalogStore @Inject constructor(
    private val database: LocalLibraryDatabase,
    private val dao: LocalCatalogDao,
) : LocalCatalogStore {

    override suspend fun <T> transaction(block: suspend () -> T): T =
        database.withTransaction { block() }

    override suspend fun source(libraryId: String): LocalSourceEntity? = dao.source(libraryId)
    override suspend fun book(bookId: String): LocalBookEntity? = dao.book(bookId)
    override suspend fun series(seriesId: String): LocalSeriesEntity? = dao.series(seriesId)
    override suspend fun fileForBook(bookId: String): LocalBookFileEntity? = dao.fileForBook(bookId)
    override suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity? =
        dao.fileByFullHash(libraryId, fullHash)

    override suspend fun filesForLibrary(libraryId: String): List<LocalBookFileEntity> =
        dao.filesForLibrary(libraryId)

    override suspend fun booksForLibrary(libraryId: String): List<LocalBookEntity> =
        dao.booksForLibrary(libraryId)

    override suspend fun seriesForLibrary(libraryId: String): List<LocalSeriesEntity> =
        dao.seriesForLibrary(libraryId)

    override suspend fun allProgress(): List<LocalReadingProgressEntity> = dao.allProgress()

    override suspend fun allBooks(): List<LocalBookEntity> = dao.allBooks()

    override suspend fun collections(): List<LocalCollectionEntity> = dao.collections()

    override suspend fun collection(collectionId: String): LocalCollectionEntity? = dao.collection(collectionId)

    override suspend fun readLists(): List<LocalReadListEntity> = dao.readLists()

    override suspend fun readList(readListId: String): LocalReadListEntity? = dao.readList(readListId)

    override suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity> = dao.allCollectionSeries()

    override suspend fun collectionSeriesFor(collectionId: String): List<LocalCollectionSeriesEntity> =
        dao.collectionSeriesFor(collectionId)

    override suspend fun allReadListBooks(): List<LocalReadListBookEntity> = dao.allReadListBooks()

    override suspend fun readListBooksFor(readListId: String): List<LocalReadListBookEntity> =
        dao.readListBooksFor(readListId)

    override suspend fun maxCollectionSeriesSort(collectionId: String): Float? =
        dao.maxCollectionSeriesSort(collectionId)

    override suspend fun maxReadListBookSort(readListId: String): Float? = dao.maxReadListBookSort(readListId)

    override suspend fun upsertBook(book: LocalBookEntity) = dao.upsertBook(book)
    override suspend fun upsertFile(file: LocalBookFileEntity) = dao.upsertFile(file)
    override suspend fun upsertSeries(series: LocalSeriesEntity) = dao.upsertSeries(series)
    override suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>) = dao.upsertMetadata(entries)
    override suspend fun deleteBookMetadata(bookId: String) = dao.deleteBookMetadata(bookId)
    override suspend fun deleteBookCascade(bookId: String) = dao.deleteBookCascade(bookId)
    override suspend fun deleteSeriesRow(seriesId: String) = dao.deleteSeriesRow(seriesId)
    override suspend fun deleteSeriesForLibrary(libraryId: String) = dao.deleteSeriesForLibrary(libraryId)
    override suspend fun deleteSeriesSourcesForLibrary(libraryId: String) =
        dao.deleteSeriesSourcesForLibrary(libraryId)

    override suspend fun deleteSourceRow(libraryId: String) = dao.deleteSourceRow(libraryId)

    override suspend fun upsertCollection(collection: LocalCollectionEntity) =
        dao.upsertCollection(collection)

    override suspend fun upsertCollectionSeries(entries: List<LocalCollectionSeriesEntity>) =
        dao.upsertCollectionSeries(entries)

    override suspend fun deleteCollectionSeries(collectionId: String) =
        dao.deleteCollectionSeries(collectionId)

    override suspend fun deleteCollectionSeriesRow(collectionId: String, seriesId: String) =
        dao.deleteCollectionSeriesRow(collectionId, seriesId)

    override suspend fun deleteCollectionRow(collectionId: String) = dao.deleteCollectionRow(collectionId)

    override suspend fun upsertReadList(readList: LocalReadListEntity) = dao.upsertReadList(readList)

    override suspend fun upsertReadListBooks(entries: List<LocalReadListBookEntity>) =
        dao.upsertReadListBooks(entries)

    override suspend fun deleteReadListBooks(readListId: String) = dao.deleteReadListBooks(readListId)

    override suspend fun deleteReadListBookRow(readListId: String, bookId: String) =
        dao.deleteReadListBookRow(readListId, bookId)

    override suspend fun deleteReadListRow(readListId: String) = dao.deleteReadListRow(readListId)

    override suspend fun deleteAllCollections() = dao.deleteAllCollections()
    override suspend fun deleteAllCollectionSeries() = dao.deleteAllCollectionSeries()
    override suspend fun deleteAllReadLists() = dao.deleteAllReadLists()
    override suspend fun deleteAllReadListBooks() = dao.deleteAllReadListBooks()
}

/** File operations kept separate from the catalog so a database transaction never wraps I/O. */
interface LocalOriginalStore {
    fun resolve(file: LocalBookFileEntity): File?
    suspend fun delete(file: File): Boolean
}

class StorageLocalOriginalStore @Inject constructor(
    private val layout: LocalStorageLayout,
) : LocalOriginalStore {

    override fun resolve(file: LocalBookFileEntity): File? =
        file.displayPath?.let(layout::originalFileFromRelativePath)

    override suspend fun delete(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!layout.isManagedOriginal(file)) return@withContext false
        if (!file.exists()) return@withContext true
        file.delete()
    }
}

/**
 * The only writer of Local Mode data. Every mutation that touches both the catalog and the
 * filesystem enters through here, so "file moved but row was not committed" is an explicit state
 * the next scan can recover, never a race between two screens.
 */
@Singleton
class LocalLibraryReconciler @Inject constructor(
    private val catalog: LocalCatalogStore,
    private val originals: LocalOriginalStore,
) {
    private val gate = LocalWriteGate()

    suspend fun <T> exclusive(block: suspend () -> T): T = gate.exclusive(block)

    /**
     * Commit a managed book whose original already sits at the path described by [file].
     *
     * The caller performs the streaming copy and validation first. Requiring the file to exist
     * here means a database row can never be committed ahead of its bytes; if the move succeeded
     * and the process dies before this call, the next scan adopts the file by hash.
     */
    suspend fun commitManagedBook(
        book: LocalBookEntity,
        file: LocalBookFileEntity,
        metadata: List<LocalMetadataIndexEntity> = emptyList(),
    ) = exclusive {
        val policy = requireNotNull(LocalSourcePolicy.forKind(file.sourceKind)) {
            "Unknown local source kind: ${file.sourceKind}"
        }
        require(policy.copiesIntoSandbox) { "Only managed sources are committed by the importer" }
        require(book.bookId == file.bookId) { "Book and file disagree on bookId" }
        require(book.libraryId == file.libraryId) { "Book and file disagree on libraryId" }
        val original = requireNotNull(originals.resolve(file)) {
            "Managed file has no resolvable original path"
        }
        require(original.isFile) { "Managed original is missing: ${original.path}" }

        catalog.transaction {
            catalog.upsertBook(book)
            catalog.upsertFile(file)
            if (metadata.isNotEmpty()) catalog.upsertMetadata(metadata)
        }
    }

    /**
     * Commit a linked book: the original stays where the user keeps it, so nothing is required to
     * exist under the managed tree. The row is still only written through this gate, which is what
     * keeps "the file is gone" (a scan's business) separate from "the catalog changed".
     */
    suspend fun commitLinkedBook(
        book: LocalBookEntity,
        file: LocalBookFileEntity,
        metadata: List<LocalMetadataIndexEntity> = emptyList(),
    ) = exclusive {
        val policy = requireNotNull(LocalSourcePolicy.forKind(file.sourceKind)) {
            "Unknown local source kind: ${file.sourceKind}"
        }
        require(!policy.copiesIntoSandbox) { "A linked book is never copied into the sandbox" }
        require(book.bookId == file.bookId) { "Book and file disagree on bookId" }
        require(book.libraryId == file.libraryId) { "Book and file disagree on libraryId" }
        catalog.transaction {
            catalog.upsertBook(book)
            catalog.upsertFile(file)
            if (metadata.isNotEmpty()) catalog.upsertMetadata(metadata)
        }
    }

    /**
     * Explicit "delete from device" for a managed book. The original is removed first; if that
     * fails the catalog row stays, because a row pointing at a file the user can still see is
     * recoverable, while a deleted file with no row is not. Linked books never take this path.
     */
    suspend fun deleteManagedBook(bookId: String): Boolean = exclusive {
        val file = catalog.fileForBook(bookId) ?: return@exclusive false
        val policy = LocalSourcePolicy.forKind(file.sourceKind) ?: return@exclusive false
        if (!policy.canDeleteOriginalOnUserRequest) return@exclusive false

        val original = originals.resolve(file) ?: return@exclusive false
        if (!originals.delete(original)) return@exclusive false

        catalog.transaction { catalog.deleteBookCascade(bookId) }
        // A deleted book must not stay a member of a read list, and a series that lost its last
        // volume must not keep its collection.
        rebuildListsLocked()
        true
    }

    /**
     * Drop the rows of books a completed scan did not find. Called only after a scan that walked the
     * whole tree successfully: a revoked grant or an unreadable sub-directory must never be read as
     * "the user deleted these books".
     *
     * The file is not touched — a linked book's original is never ours to delete.
     */
    suspend fun pruneMissing(libraryId: String, seenBookIds: Set<String>): List<String> = exclusive {
        val gone = catalog.filesForLibrary(libraryId)
            .filter { it.bookId !in seenBookIds }
            .map { it.bookId }
            .distinct()
        if (gone.isNotEmpty()) {
            catalog.transaction { gone.forEach { bookId -> catalog.deleteBookCascade(bookId) } }
        }
        gone
    }

    /**
     * Rebuild one library's series rows from its books: counts and read state are aggregates, so the
     * scan never has to patch them per file, and a removed volume cannot leave a stale count behind.
     */
    suspend fun rebuildSeries(libraryId: String) = exclusive {
        val books = catalog.booksForLibrary(libraryId)
        val progress = catalog.allProgress().associateBy { it.bookId }
        val existing = catalog.seriesForLibrary(libraryId).associateBy { it.seriesId }
        val now = System.currentTimeMillis()
        val grouped = books.filter { it.seriesId != null }.groupBy { it.seriesId!! }
        catalog.transaction {
            grouped.forEach { (seriesId, volumes) ->
                val previous = existing[seriesId]
                val read = volumes.count { progress[it.bookId]?.completed == true }
                val first = volumes.first()
                val title = previous?.title
                    ?: LocalMetadataCodec.decode(first.metadataJson).seriesTitle.ifBlank { first.title }
                // Komga derives a series' direction from its books (`most_frequent` of the patches);
                // a direction the user set on the series itself outranks that, exactly like the title.
                val derivedDirection = mostFrequentReadingDirection(
                    volumes.map { LocalMetadataCodec.decode(it.metadataJson).readingDirection },
                )
                val overrideDirection = previous
                    ?.takeIf { it.metadataEdited }
                    ?.let { LocalMetadataCodec.decodeSeries(it.metadataJson).readingDirection }
                catalog.upsertSeries(
                    LocalSeriesEntity(
                        seriesId = seriesId,
                        libraryId = libraryId,
                        title = title,
                        readDirection = overrideDirection ?: derivedDirection ?: previous?.readDirection,
                        bookCount = volumes.size,
                        unreadCount = (volumes.size - read).coerceAtLeast(0),
                        createdAtMs = previous?.createdAtMs ?: volumes.minOf { it.createdAtMs },
                        lastModifiedAtMs = now,
                        metadataJson = previous?.metadataJson ?: "{}",
                        metadataParserVersion = previous?.metadataParserVersion ?: 0,
                        // The series' own metadata edit survives every reconciliation, like the title.
                        metadataEdited = previous?.metadataEdited ?: false,
                    ),
                )
            }
            // A series whose last volume was pruned must not stay on the shelf as an empty card.
            existing.keys.filter { it !in grouped.keys }.forEach { seriesId ->
                catalog.deleteSeriesRow(seriesId)
            }
        }
    }

    /**
     * Re-derive the lists the catalog declares, folded with what the user did to them.
     *
     * [LocalLists] is still a pure projection of the book rows; [LocalListMerge] keeps the parts the
     * user owns — added members, removed members, renamed and deleted lists — on top of it. The
     * tables are rewritten wholesale, so a deleted volume can never linger in a list, while an edit
     * survives the rescan that produced it. Ids are derived from the list's name, so a rebuild keeps
     * every id: the screens' mapped stable ids and the pinned sets survive it.
     */
    suspend fun rebuildLists() = exclusive { rebuildListsLocked() }

    private suspend fun rebuildListsLocked() {
        val books = catalog.allBooks()
        val stored = LocalListMerge.Stored(
            collections = catalog.collections(),
            collectionSeries = catalog.allCollectionSeries(),
            readLists = catalog.readLists(),
            readListBooks = catalog.allReadListBooks(),
        )
        // Empty catalog and empty tables: nothing to derive and nothing to clear.
        if (books.isEmpty() && stored.collections.isEmpty() && stored.collectionSeries.isEmpty() &&
            stored.readLists.isEmpty() && stored.readListBooks.isEmpty()
        ) {
            return
        }
        // A member the user added is still a projection of a real row: once its series or book is
        // deleted, the membership goes with it — a user-made list must not keep a phantom member any
        // more than a derived one may. Tombstones die with the row they guarded.
        val seriesIds = books.mapNotNull { it.seriesId }.toSet()
        val bookIds = books.map { it.bookId }.toSet()
        val live = stored.copy(
            collectionSeries = stored.collectionSeries.filter { it.seriesId in seriesIds },
            readListBooks = stored.readListBooks.filter { it.bookId in bookIds },
        )
        val merged = LocalListMerge.merge(LocalLists.derive(books), live, System.currentTimeMillis())
        // A foreground rescan usually changes nothing. Rewriting the tables anyway would rewrite
        // every row's timestamp on each pass, which the "last modified" label would show as "today"
        // forever; an unchanged derivation therefore leaves the rows (and their dates) alone.
        if (merged.unchanged && live == stored) return
        catalog.transaction {
            catalog.deleteAllCollectionSeries()
            catalog.deleteAllReadListBooks()
            catalog.deleteAllCollections()
            catalog.deleteAllReadLists()
            merged.collections.forEach { catalog.upsertCollection(it) }
            catalog.upsertCollectionSeries(merged.collectionSeries)
            merged.readLists.forEach { catalog.upsertReadList(it) }
            catalog.upsertReadListBooks(merged.readListBooks)
        }
    }

    // ---- List edits ----
    //
    // The same rules the derivation follows, applied to a user's write: collections hold series, read
    // lists hold books, and a list that a file declares is still editable — the file keeps supplying
    // members, and the user's own additions and removals are stored beside them.

    /**
     * A collection holding [seriesIds], created unless a list already carries that name.
     *
     * Komga keys a list on its name, so "create" of an existing name *is* that list: the picker's
     * create flow keeps working when the user typed the name of a collection the files declare, and
     * a ComicInfo collection simply gains the series. Returns the id, or null for an empty request.
     */
    suspend fun createCollection(name: String, ordered: Boolean, seriesIds: Collection<String>): String? =
        exclusive {
            val trimmed = name.trim()
            if (trimmed.isEmpty() || seriesIds.isEmpty()) return@exclusive null
            // Only real members: ids that came from another instance's screen cannot make a list.
            val validIds = seriesIds.distinct().filter { catalog.series(it) != null }
            if (validIds.isEmpty()) return@exclusive null
            val existing = catalog.collections().firstOrNull {
                !it.deleted && it.name.equals(trimmed, ignoreCase = true)
            }
            val collectionId = existing?.collectionId ?: LocalIds.collectionIdFor(trimmed)
            val now = System.currentTimeMillis()
            catalog.transaction {
                val header = existing?.let {
                    // Re-creating a name the user deleted revives it; the name and order stay theirs.
                    it.copy(deleted = false, origin = LocalListOrigin.USER, lastModifiedAtMs = now)
                } ?: LocalCollectionEntity(
                    collectionId = collectionId,
                    name = trimmed,
                    ordered = ordered,
                    sourceKind = LocalListSourceKind.MANUAL,
                    createdAtMs = now,
                    lastModifiedAtMs = now,
                    origin = LocalListOrigin.USER,
                )
                catalog.upsertCollection(header)
                if (addCollectionSeriesLocked(collectionId, validIds) > 0) {
                    catalog.upsertCollection(header.copy(lastModifiedAtMs = now))
                }
            }
            collectionId
        }

    /** Rename/reorder a collection. The name is the identity of a declared list, so it must stay unique. */
    suspend fun renameCollection(collectionId: String, name: String, ordered: Boolean): Boolean = exclusive {
        val header = catalog.collection(collectionId) ?: return@exclusive false
        if (header.deleted) return@exclusive false
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@exclusive false
        val clash = catalog.collections().any {
            it.collectionId != collectionId && !it.deleted && it.name.equals(trimmed, ignoreCase = true)
        }
        if (clash) return@exclusive false
        catalog.upsertCollection(
            header.copy(
                name = trimmed,
                ordered = ordered,
                // The user now owns the name: a later scan may keep filling members, but it must not
                // reset the title back to the ComicInfo field.
                origin = LocalListOrigin.USER,
                lastModifiedAtMs = System.currentTimeMillis(),
            ),
        )
        true
    }

    /**
     * Delete a collection. A list a file declares leaves a tombstone, because otherwise the next scan
     * would re-create it from the same metadata; a list the user created simply disappears.
     */
    suspend fun deleteCollection(collectionId: String): Boolean = exclusive {
        val header = catalog.collection(collectionId) ?: return@exclusive false
        if (header.deleted) return@exclusive true
        catalog.transaction {
            catalog.deleteCollectionSeries(collectionId)
            if (header.origin == LocalListOrigin.USER) {
                catalog.deleteCollectionRow(collectionId)
            } else {
                catalog.upsertCollection(
                    header.copy(deleted = true, lastModifiedAtMs = System.currentTimeMillis()),
                )
            }
        }
        true
    }

    suspend fun addSeriesToCollection(collectionId: String, seriesIds: Collection<String>): Boolean =
        exclusive {
            val header = catalog.collection(collectionId) ?: return@exclusive false
            if (header.deleted) return@exclusive false
            val now = System.currentTimeMillis()
            catalog.transaction {
                if (addCollectionSeriesLocked(collectionId, seriesIds) > 0) {
                    catalog.upsertCollection(header.copy(lastModifiedAtMs = now))
                }
            }
            true
        }

    /**
     * Remove series from a collection. A member the files declared becomes a tombstone (the next
     * derivation must not put it back); a member the user added is simply deleted. An empty
     * collection is refused, as Komga refuses to strip a list of everything it holds.
     */
    suspend fun removeSeriesFromCollection(collectionId: String, seriesIds: Collection<String>): Boolean =
        exclusive {
            val header = catalog.collection(collectionId) ?: return@exclusive false
            if (header.deleted) return@exclusive false
            val rows = catalog.collectionSeriesFor(collectionId).filter { !it.removed }
            val targets = rows.filter { it.seriesId in seriesIds }
            if (targets.isEmpty()) return@exclusive true
            if (targets.size == rows.size) return@exclusive false
            val now = System.currentTimeMillis()
            catalog.transaction {
                targets.forEach { row ->
                    if (row.origin == LocalListOrigin.USER) {
                        catalog.deleteCollectionSeriesRow(collectionId, row.seriesId)
                    } else {
                        catalog.upsertCollectionSeries(listOf(row.copy(removed = true)))
                    }
                }
                catalog.upsertCollection(header.copy(lastModifiedAtMs = now))
            }
            true
        }

    /** A read list holding [bookIds], created unless one already carries that name. See [createCollection]. */
    suspend fun createReadList(
        name: String,
        summary: String,
        ordered: Boolean,
        bookIds: Collection<String>,
    ): String? = exclusive {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || bookIds.isEmpty()) return@exclusive null
        val validIds = bookIds.distinct().filter { catalog.book(it) != null }
        if (validIds.isEmpty()) return@exclusive null
        val existing = catalog.readLists().firstOrNull {
            !it.deleted && it.name.equals(trimmed, ignoreCase = true)
        }
        val readListId = existing?.readListId ?: LocalIds.readListIdFor(trimmed)
        val now = System.currentTimeMillis()
        catalog.transaction {
            val header = existing?.let {
                it.copy(deleted = false, origin = LocalListOrigin.USER, lastModifiedAtMs = now)
            } ?: LocalReadListEntity(
                readListId = readListId,
                name = trimmed,
                summary = summary,
                ordered = ordered,
                sourceKind = LocalListSourceKind.MANUAL,
                createdAtMs = now,
                lastModifiedAtMs = now,
                origin = LocalListOrigin.USER,
            )
            catalog.upsertReadList(header)
            if (addReadListBooksLocked(readListId, validIds) > 0) {
                catalog.upsertReadList(header.copy(lastModifiedAtMs = now))
            }
        }
        readListId
    }

    suspend fun renameReadList(readListId: String, name: String, summary: String, ordered: Boolean): Boolean =
        exclusive {
            val header = catalog.readList(readListId) ?: return@exclusive false
            if (header.deleted) return@exclusive false
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return@exclusive false
            val clash = catalog.readLists().any {
                it.readListId != readListId && !it.deleted && it.name.equals(trimmed, ignoreCase = true)
            }
            if (clash) return@exclusive false
            catalog.upsertReadList(
                header.copy(
                    name = trimmed,
                    summary = summary,
                    ordered = ordered,
                    origin = LocalListOrigin.USER,
                    lastModifiedAtMs = System.currentTimeMillis(),
                ),
            )
            true
        }

    suspend fun deleteReadList(readListId: String): Boolean = exclusive {
        val header = catalog.readList(readListId) ?: return@exclusive false
        if (header.deleted) return@exclusive true
        catalog.transaction {
            catalog.deleteReadListBooks(readListId)
            if (header.origin == LocalListOrigin.USER) {
                catalog.deleteReadListRow(readListId)
            } else {
                catalog.upsertReadList(
                    header.copy(deleted = true, lastModifiedAtMs = System.currentTimeMillis()),
                )
            }
        }
        true
    }

    suspend fun addBooksToReadList(readListId: String, bookIds: Collection<String>): Boolean = exclusive {
        val header = catalog.readList(readListId) ?: return@exclusive false
        if (header.deleted) return@exclusive false
        val now = System.currentTimeMillis()
        catalog.transaction {
            if (addReadListBooksLocked(readListId, bookIds) > 0) {
                catalog.upsertReadList(header.copy(lastModifiedAtMs = now))
            }
        }
        true
    }

    suspend fun removeBooksFromReadList(readListId: String, bookIds: Collection<String>): Boolean = exclusive {
        val header = catalog.readList(readListId) ?: return@exclusive false
        if (header.deleted) return@exclusive false
        val rows = catalog.readListBooksFor(readListId).filter { !it.removed }
        val targets = rows.filter { it.bookId in bookIds }
        if (targets.isEmpty()) return@exclusive true
        if (targets.size == rows.size) return@exclusive false
        val now = System.currentTimeMillis()
        catalog.transaction {
            targets.forEach { row ->
                if (row.origin == LocalListOrigin.USER) {
                    catalog.deleteReadListBookRow(readListId, row.bookId)
                } else {
                    catalog.upsertReadListBooks(listOf(row.copy(removed = true)))
                }
            }
            catalog.upsertReadList(header.copy(lastModifiedAtMs = now))
        }
        true
    }

    /**
     * Re-number a collection after a drag. The members the user placed become theirs ([LocalListOrigin.USER]),
     * so the next derivation keeps the manual order instead of re-sorting the file's membership.
     */
    suspend fun reorderCollection(collectionId: String, orderedSeriesIds: List<String>): Boolean = exclusive {
        val header = catalog.collection(collectionId) ?: return@exclusive false
        if (header.deleted) return@exclusive false
        val rows = catalog.collectionSeriesFor(collectionId).filter { !it.removed }.associateBy { it.seriesId }
        if (rows.isEmpty() || orderedSeriesIds.size != rows.size) return@exclusive false
        if (orderedSeriesIds.any { it !in rows }) return@exclusive false
        val now = System.currentTimeMillis()
        catalog.transaction {
            catalog.upsertCollectionSeries(
                orderedSeriesIds.mapIndexed { index, seriesId ->
                    rows.getValue(seriesId).copy(sortNumber = index.toFloat(), origin = LocalListOrigin.USER)
                },
            )
            catalog.upsertCollection(
                header.copy(ordered = true, lastModifiedAtMs = now),
            )
        }
        true
    }

    /** Re-number a read list after a drag; same ownership rule as [reorderCollection]. */
    suspend fun reorderReadList(readListId: String, orderedBookIds: List<String>): Boolean = exclusive {
        val header = catalog.readList(readListId) ?: return@exclusive false
        if (header.deleted) return@exclusive false
        val rows = catalog.readListBooksFor(readListId).filter { !it.removed }.associateBy { it.bookId }
        if (rows.isEmpty() || orderedBookIds.size != rows.size) return@exclusive false
        if (orderedBookIds.any { it !in rows }) return@exclusive false
        val now = System.currentTimeMillis()
        catalog.transaction {
            catalog.upsertReadListBooks(
                orderedBookIds.mapIndexed { index, bookId ->
                    rows.getValue(bookId).copy(sortNumber = index.toFloat(), origin = LocalListOrigin.USER)
                },
            )
            catalog.upsertReadList(header.copy(ordered = true, lastModifiedAtMs = now))
        }
        true
    }

    /**
     * Apply a user's metadata edit to a book. The row is marked [LocalBookEntity.metadataEdited], which
     * is what stops the next scan from putting the file's values back. Only the catalog is written:
     * a local book's file is never modified (same rule as a linked original).
     */
    suspend fun updateBookMetadata(bookId: String, metadata: LocalBookMetadata): Boolean = exclusive {
        val book = catalog.book(bookId) ?: return@exclusive false
        val now = System.currentTimeMillis()
        catalog.transaction {
            catalog.upsertBook(
                book.copy(
                    title = metadata.title.ifBlank { metadata.seriesTitle }.ifBlank { book.title },
                    number = metadata.number.ifBlank { book.number },
                    numberSort = metadata.number.toFloatOrNull() ?: book.numberSort,
                    metadataJson = LocalMetadataCodec.encode(metadata),
                    metadataEdited = true,
                    lastModifiedAtMs = now,
                ),
            )
            // Replace the searchable projection too, so filters see the edited values, not the file's.
            catalog.deleteBookMetadata(bookId)
            catalog.upsertMetadata(metadataIndexFor(bookId, metadata))
        }
        true
    }

    /**
     * Re-read a book's file and refresh its catalog metadata and page count. A user's edit still
     * wins: an edited row keeps its metadata, only the file-derived facts are refreshed.
     *
     * [comicPages] is the file's comic-EPUB page list, or null for a format the heuristic does not
     * apply to; passing an empty list is the explicit "analysed, not a comic" answer.
     */
    suspend fun refreshBookMetadata(
        bookId: String,
        metadata: LocalBookMetadata,
        pageCount: Int,
        comicPages: List<LocalEpub.ComicPage>? = null,
    ): Boolean = exclusive {
        val book = catalog.book(bookId) ?: return@exclusive false
        val effective = if (book.metadataEdited) LocalMetadataCodec.decode(book.metadataJson) else metadata
        catalog.transaction {
            catalog.upsertBook(
                book.copy(
                    pageCount = if (pageCount > 0) pageCount else book.pageCount,
                    title = effective.title.ifBlank { effective.seriesTitle }.ifBlank { book.title },
                    metadataJson = LocalMetadataCodec.encode(effective),
                    epubDivinaCompatible = comicPages?.isNotEmpty() ?: book.epubDivinaCompatible,
                    comicPagesJson = comicPages?.let { LocalComicPages.encode(it) } ?: book.comicPagesJson,
                    lastModifiedAtMs = System.currentTimeMillis(),
                ),
            )
            catalog.deleteBookMetadata(bookId)
            catalog.upsertMetadata(metadataIndexFor(bookId, effective))
        }
        true
    }

    /**
     * Persist one book's one-time re-read. The file's comic page list (empty = analysed, not a
     * comic) and its reading direction are facts about the publication; a user's metadata edit
     * still wins, except that the direction is merged in because it is not editable per book.
     */
    suspend fun applyBackfill(
        bookId: String,
        metadata: LocalBookMetadata?,
        pageCount: Int?,
        comicPages: List<LocalEpub.ComicPage>?,
        parserVersion: Int,
    ): Boolean = exclusive {
        val book = catalog.book(bookId) ?: return@exclusive false
        val effective = when {
            metadata == null -> LocalMetadataCodec.decode(book.metadataJson)
            book.metadataEdited -> LocalMetadataCodec.decode(book.metadataJson).let { edited ->
                edited.copy(readingDirection = metadata.readingDirection ?: edited.readingDirection)
            }
            else -> metadata
        }
        val file = catalog.fileForBook(bookId)
        catalog.transaction {
            catalog.upsertBook(
                book.copy(
                    pageCount = pageCount?.takeIf { it > 0 } ?: book.pageCount,
                    title = effective.title.ifBlank { effective.seriesTitle }.ifBlank { book.title },
                    number = effective.number,
                    numberSort = effective.number.toFloatOrNull() ?: 0f,
                    metadataJson = LocalMetadataCodec.encode(effective),
                    epubDivinaCompatible = comicPages?.isNotEmpty() ?: book.epubDivinaCompatible,
                    comicPagesJson = comicPages?.let { LocalComicPages.encode(it) } ?: book.comicPagesJson,
                    metadataParserVersion = parserVersion,
                ),
            )
            // The file row is what a linked-folder scan compares against; leaving it at the old
            // version would make every scan re-read the same book forever.
            if (file != null) catalog.upsertFile(file.copy(metadataParserVersion = parserVersion))
        }
        true
    }

    /** Apply a user's series-level metadata edit; null fields in [metadata] keep the derived value. */
    suspend fun updateSeriesMetadata(seriesId: String, metadata: LocalSeriesMetadata): Boolean = exclusive {
        val series = catalog.series(seriesId) ?: return@exclusive false
        // Merge here, so every caller gets the same patch semantics: a field the edit did not touch
        // keeps the previous override instead of being silently cleared.
        val base = if (series.metadataEdited) {
            LocalMetadataCodec.decodeSeries(series.metadataJson)
        } else {
            LocalSeriesMetadata()
        }
        val merged = base + metadata
        catalog.upsertSeries(
            series.copy(
                title = merged.title?.takeIf { it.isNotBlank() } ?: series.title,
                // The direction lives on the row as well as in the JSON: every reader resolves it
                // from `series.readDirection`, not from the metadata blob.
                readDirection = merged.readingDirection ?: series.readDirection,
                metadataJson = LocalMetadataCodec.encodeSeries(merged),
                metadataEdited = true,
                lastModifiedAtMs = System.currentTimeMillis(),
            ),
        )
        true
    }

    private fun metadataIndexFor(bookId: String, metadata: LocalBookMetadata): List<LocalMetadataIndexEntity> {
        fun entry(kind: String, value: String): LocalMetadataIndexEntity? =
            value.trim().takeIf { it.isNotEmpty() }?.let {
                LocalMetadataIndexEntity(bookId = bookId, kind = kind, value = it, normalizedValue = it.lowercase())
            }
        return buildList {
            entry("title", metadata.title)?.let(::add)
            entry("series", metadata.seriesTitle)?.let(::add)
            metadata.writers.forEach { writer -> entry("author", writer)?.let(::add) }
            metadata.genres.forEach { genre -> entry("tag", genre)?.let(::add) }
        }
    }

    /** Append members in the order given, after everything already in the list. Returns how many were added. */
    private suspend fun addCollectionSeriesLocked(
        collectionId: String,
        seriesIds: Collection<String>,
    ): Int {
        val current = catalog.collectionSeriesFor(collectionId).associateBy { it.seriesId }
        var sort = catalog.maxCollectionSeriesSort(collectionId) ?: 0f
        val appended = mutableListOf<LocalCollectionSeriesEntity>()
        seriesIds.distinct().forEach { seriesId ->
            // Only real members: an id from another instance's screen must not become a dangling row.
            if (catalog.series(seriesId) == null) return@forEach
            val existing = current[seriesId]
            if (existing != null && !existing.removed) return@forEach
            sort += 1f
            appended += LocalCollectionSeriesEntity(
                collectionId = collectionId,
                seriesId = seriesId,
                sortNumber = existing?.sortNumber ?: sort,
                origin = LocalListOrigin.USER,
            )
        }
        if (appended.isNotEmpty()) catalog.upsertCollectionSeries(appended)
        return appended.size
    }

    private suspend fun addReadListBooksLocked(readListId: String, bookIds: Collection<String>): Int {
        val current = catalog.readListBooksFor(readListId).associateBy { it.bookId }
        var sort = catalog.maxReadListBookSort(readListId) ?: 0f
        val appended = mutableListOf<LocalReadListBookEntity>()
        bookIds.distinct().forEach { bookId ->
            if (catalog.book(bookId) == null) return@forEach
            val existing = current[bookId]
            if (existing != null && !existing.removed) return@forEach
            sort += 1f
            appended += LocalReadListBookEntity(
                readListId = readListId,
                bookId = bookId,
                sortNumber = existing?.sortNumber ?: sort,
                origin = LocalListOrigin.USER,
            )
        }
        if (appended.isNotEmpty()) catalog.upsertReadListBooks(appended)
        return appended.size
    }

    /** Remove a linked library: its rows only. The folder and every file in it stay untouched. */
    suspend fun deleteLinkedLibrary(libraryId: String) = exclusive {
        catalog.filesForLibrary(libraryId).map { it.bookId }.distinct().forEach { bookId ->
            catalog.deleteBookCascade(bookId)
        }
        catalog.deleteSeriesForLibrary(libraryId)
        catalog.deleteSeriesSourcesForLibrary(libraryId)
        catalog.deleteSourceRow(libraryId)
        rebuildListsLocked()
    }
}
