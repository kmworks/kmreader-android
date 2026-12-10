package com.kmworks.kmreader.core.local.reconcile

import androidx.room.withTransaction
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalLibraryDatabase
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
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
    suspend fun fileForBook(bookId: String): LocalBookFileEntity?
    suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity?

    suspend fun upsertBook(book: LocalBookEntity)
    suspend fun upsertFile(file: LocalBookFileEntity)
    suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>)
    suspend fun deleteBookCascade(bookId: String)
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

    override suspend fun upsertBook(book: LocalBookEntity) = dao.upsertBook(book)
    override suspend fun upsertFile(file: LocalBookFileEntity) = dao.upsertFile(file)
    override suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>) = dao.upsertMetadata(entries)
    override suspend fun deleteBookCascade(bookId: String) = dao.deleteBookCascade(bookId)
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
        true
    }
}
