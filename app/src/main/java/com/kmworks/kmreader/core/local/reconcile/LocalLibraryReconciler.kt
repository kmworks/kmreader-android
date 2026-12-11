package com.kmworks.kmreader.core.local.reconcile

import androidx.room.withTransaction
import com.kmworks.kmreader.core.local.catalog.LocalLists
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalCollectionEntity
import com.kmworks.kmreader.core.local.db.LocalCollectionSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalLibraryDatabase
import com.kmworks.kmreader.core.local.db.LocalListSourceKind
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.db.LocalReadListBookEntity
import com.kmworks.kmreader.core.local.db.LocalReadListEntity
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalSourceEntity
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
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
    suspend fun fileForBook(bookId: String): LocalBookFileEntity?
    suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity?
    suspend fun filesForLibrary(libraryId: String): List<LocalBookFileEntity>
    suspend fun booksForLibrary(libraryId: String): List<LocalBookEntity>
    suspend fun seriesForLibrary(libraryId: String): List<LocalSeriesEntity>
    suspend fun allProgress(): List<LocalReadingProgressEntity>
    suspend fun allBooks(): List<LocalBookEntity>
    suspend fun collections(): List<LocalCollectionEntity>
    suspend fun readLists(): List<LocalReadListEntity>
    suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity>
    suspend fun allReadListBooks(): List<LocalReadListBookEntity>

    suspend fun upsertBook(book: LocalBookEntity)
    suspend fun upsertFile(file: LocalBookFileEntity)
    suspend fun upsertSeries(series: LocalSeriesEntity)
    suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>)
    suspend fun deleteBookCascade(bookId: String)
    suspend fun deleteSeriesRow(seriesId: String)
    suspend fun deleteSeriesForLibrary(libraryId: String)
    suspend fun deleteSeriesSourcesForLibrary(libraryId: String)
    suspend fun deleteSourceRow(libraryId: String)
    suspend fun upsertCollection(collection: LocalCollectionEntity)
    suspend fun upsertCollectionSeries(entries: List<LocalCollectionSeriesEntity>)
    suspend fun upsertReadList(readList: LocalReadListEntity)
    suspend fun upsertReadListBooks(entries: List<LocalReadListBookEntity>)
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

    override suspend fun readLists(): List<LocalReadListEntity> = dao.readLists()

    override suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity> = dao.allCollectionSeries()

    override suspend fun allReadListBooks(): List<LocalReadListBookEntity> = dao.allReadListBooks()

    override suspend fun upsertBook(book: LocalBookEntity) = dao.upsertBook(book)
    override suspend fun upsertFile(file: LocalBookFileEntity) = dao.upsertFile(file)
    override suspend fun upsertSeries(series: LocalSeriesEntity) = dao.upsertSeries(series)
    override suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>) = dao.upsertMetadata(entries)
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

    override suspend fun upsertReadList(readList: LocalReadListEntity) = dao.upsertReadList(readList)

    override suspend fun upsertReadListBooks(entries: List<LocalReadListBookEntity>) =
        dao.upsertReadListBooks(entries)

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
                catalog.upsertSeries(
                    LocalSeriesEntity(
                        seriesId = seriesId,
                        libraryId = libraryId,
                        title = title,
                        readDirection = previous?.readDirection,
                        bookCount = volumes.size,
                        unreadCount = (volumes.size - read).coerceAtLeast(0),
                        createdAtMs = previous?.createdAtMs ?: volumes.minOf { it.createdAtMs },
                        lastModifiedAtMs = now,
                        metadataJson = previous?.metadataJson ?: "{}",
                        metadataParserVersion = previous?.metadataParserVersion ?: 0,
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
     * Re-derive the collections and read lists the catalog's ComicInfo declares.
     *
     * Entirely rebuilt rather than patched: a list is a projection of the book rows, so a wipe-and-
     * insert can never leave a deleted volume in a read list or a stale collection behind. The id is
     * derived from the list's name, so a rebuild keeps every id — the screens' mapped stable ids and
     * the pinned sets survive it.
     */
    suspend fun rebuildLists() = exclusive { rebuildListsLocked() }

    private suspend fun rebuildListsLocked() {
        val books = catalog.allBooks()
        val previousCollections = catalog.collections().associateBy { it.collectionId }
        val previousReadLists = catalog.readLists().associateBy { it.readListId }
        // Empty catalog and empty tables: nothing to derive and nothing to clear.
        if (books.isEmpty() && previousCollections.isEmpty() && previousReadLists.isEmpty()) return
        val derived = LocalLists.derive(books)
        // A foreground rescan usually changes nothing. Rewriting the tables anyway would rewrite
        // every row's timestamp on each pass, which the "last modified" label would show as "today"
        // forever; an unchanged derivation therefore leaves the rows (and their dates) alone.
        if (derived.matches(catalog, previousCollections, previousReadLists)) return
        val now = System.currentTimeMillis()
        catalog.transaction {
            catalog.deleteAllCollectionSeries()
            catalog.deleteAllReadListBooks()
            catalog.deleteAllCollections()
            catalog.deleteAllReadLists()
            derived.collections.forEach { collection ->
                val previous = previousCollections[collection.collectionId]
                catalog.upsertCollection(
                    LocalCollectionEntity(
                        collectionId = collection.collectionId,
                        name = collection.name,
                        ordered = false,
                        sourceKind = LocalListSourceKind.SERIES_GROUP,
                        createdAtMs = previous?.createdAtMs ?: now,
                        lastModifiedAtMs = now,
                    ),
                )
                catalog.upsertCollectionSeries(
                    collection.seriesIds.map { LocalCollectionSeriesEntity(collection.collectionId, it) },
                )
            }
            derived.readLists.forEach { readList ->
                val previous = previousReadLists[readList.readListId]
                catalog.upsertReadList(
                    LocalReadListEntity(
                        readListId = readList.readListId,
                        name = readList.name,
                        ordered = true,
                        sourceKind = readList.sourceKind,
                        createdAtMs = previous?.createdAtMs ?: now,
                        lastModifiedAtMs = now,
                    ),
                )
                catalog.upsertReadListBooks(
                    readList.entries.map {
                        LocalReadListBookEntity(readList.readListId, it.bookId, it.sortNumber)
                    },
                )
            }
        }
    }

    /**
     * True when the rows already in the catalog are exactly what the derivation produced. Members
     * are compared as sets: the stored order carries no meaning a rebuild could violate.
     */
    private suspend fun LocalLists.Derived.matches(
        catalog: LocalCatalogStore,
        previousCollections: Map<String, LocalCollectionEntity>,
        previousReadLists: Map<String, LocalReadListEntity>,
    ): Boolean {
        if (previousCollections.keys != collections.map { it.collectionId }.toSet()) return false
        if (previousReadLists.keys != readLists.map { it.readListId }.toSet()) return false
        val storedMembers = catalog.allCollectionSeries().groupBy({ it.collectionId }) { it.seriesId }
        if (collections.any { collection ->
                storedMembers[collection.collectionId].orEmpty().toSet() != collection.seriesIds.toSet()
            }
        ) {
            return false
        }
        val storedEntries = catalog.allReadListBooks().groupBy({ it.readListId }) { it.bookId }
        return readLists.all { readList ->
            storedEntries[readList.readListId].orEmpty().toSet() == readList.entries.map { it.bookId }.toSet()
        }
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
