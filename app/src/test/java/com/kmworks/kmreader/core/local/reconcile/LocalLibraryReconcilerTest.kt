package com.kmworks.kmreader.core.local.reconcile

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalCollectionEntity
import com.kmworks.kmreader.core.local.db.LocalCollectionSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.db.LocalReadListBookEntity
import com.kmworks.kmreader.core.local.db.LocalReadListEntity
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.db.LocalSourceEntity
import com.kmworks.kmreader.core.local.db.LocalSourceKind
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryReconcilerTest {

    @Test
    fun `commit writes book file then metadata inside one transaction`() = runTest {
        val catalog = FakeCatalog()
        val originals = FakeOriginals()
        val reconciler = LocalLibraryReconciler(catalog, originals)
        val book = managedBook()
        val file = managedFile()

        reconciler.commitManagedBook(book, file, listOf(metadata()))

        assertEquals(1, catalog.transactions)
        assertEquals(listOf("book", "file", "metadata"), catalog.writes)
        assertEquals("book", catalog.book?.bookId)
    }

    @Test
    fun `commit refuses a managed row whose bytes are missing`() = runTest {
        val catalog = FakeCatalog()
        val originals = FakeOriginals().apply { resolveTo = null }
        val reconciler = LocalLibraryReconciler(catalog, originals)

        var failed = false
        try {
            reconciler.commitManagedBook(managedBook(), managedFile())
        } catch (_: IllegalArgumentException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(0, catalog.writes.size)
    }

    @Test
    fun `deleting a managed book removes the original before the catalog`() = runTest {
        val catalog = FakeCatalog()
        val file = managedFile()
        catalog.file = file
        val originals = FakeOriginals()
        val reconciler = LocalLibraryReconciler(catalog, originals)

        assertTrue(reconciler.deleteManagedBook("book"))

        assertEquals(1, originals.deleted)
        assertEquals(1, catalog.transactions)
        assertEquals(listOf("cascade"), catalog.writes)
    }

    @Test
    fun `failed original deletion keeps the catalog row`() = runTest {
        val catalog = FakeCatalog()
        catalog.file = managedFile()
        val originals = FakeOriginals().apply { deleteResult = false }
        val reconciler = LocalLibraryReconciler(catalog, originals)

        assertFalse(reconciler.deleteManagedBook("book"))

        assertEquals(0, catalog.transactions)
        assertEquals(0, catalog.writes.size)
    }

    @Test
    fun `an unresolvable managed path keeps the catalog row`() = runTest {
        val catalog = FakeCatalog()
        catalog.file = managedFile()
        val originals = FakeOriginals().apply { resolveTo = null }
        val reconciler = LocalLibraryReconciler(catalog, originals)

        assertFalse(reconciler.deleteManagedBook("book"))

        assertEquals(0, originals.deleted)
        assertEquals(0, catalog.transactions)
    }

    @Test
    fun `linked sources are never deleted as managed originals`() = runTest {
        val catalog = FakeCatalog()
        catalog.file = managedFile().copy(sourceKind = LocalSourceKind.LINKED)
        val originals = FakeOriginals()
        val reconciler = LocalLibraryReconciler(catalog, originals)

        assertFalse(reconciler.deleteManagedBook("book"))

        assertEquals(0, originals.deleted)
        assertEquals(0, catalog.transactions)
    }

    @Test
    fun `a completed scan prunes only the books it did not see`() = runTest {
        val catalog = FakeCatalog()
        catalog.files += linkedFile("a")
        catalog.files += linkedFile("b")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        val removed = reconciler.pruneMissing("local-linked-x", setOf("a"))

        assertEquals(listOf("b"), removed)
        assertEquals(listOf("a"), catalog.files.map { it.bookId })
    }

    @Test
    fun `a scan that saw everything prunes nothing`() = runTest {
        val catalog = FakeCatalog()
        catalog.files += linkedFile("a")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        val removed = reconciler.pruneMissing("local-linked-x", setOf("a"))

        assertTrue(removed.isEmpty())
        assertEquals(0, catalog.transactions)
    }

    @Test
    fun `pruning never deletes a linked original`() = runTest {
        val catalog = FakeCatalog()
        catalog.files += linkedFile("a")
        val originals = FakeOriginals()
        val reconciler = LocalLibraryReconciler(catalog, originals)

        reconciler.pruneMissing("local-linked-x", emptySet())

        assertEquals(0, originals.deleted)
    }

    @Test
    fun `series rows follow the books that carry them`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += linkedBook("a", seriesId = "s1", title = "Volume 1")
        catalog.books += linkedBook("b", seriesId = "s1", title = "Volume 2")
        catalog.books += linkedBook("c", seriesId = "s2", title = "Alone")
        catalog.progressRows += LocalReadingProgressEntity(bookId = "a", page = 10, completed = true, updatedAtMs = 0)
        catalog.seriesRows["s2"] = seriesRow("s2")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        reconciler.rebuildSeries("local-linked-x")

        val s1 = catalog.seriesRows.getValue("s1")
        assertEquals(2, s1.bookCount)
        assertEquals(1, s1.unreadCount)
        assertEquals(1, catalog.seriesRows.getValue("s2").bookCount)
    }

    @Test
    fun `a series whose last volume left does not stay as an empty card`() = runTest {
        val catalog = FakeCatalog()
        catalog.seriesRows["gone"] = seriesRow("gone")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        reconciler.rebuildSeries("local-linked-x")

        assertTrue(catalog.seriesRows.isEmpty())
    }

    @Test
    fun `a folder series is titled by the series name its rows carry`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += linkedBook(
            "a",
            seriesId = "s1",
            title = "Saga 01",
            seriesTitle = "Saga",
        )
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        reconciler.rebuildSeries("local-linked-x")

        assertEquals("Saga", catalog.seriesRows.getValue("s1").title)
    }

    @Test
    fun `a linked book is committed without a managed original`() = runTest {
        val catalog = FakeCatalog()
        // No managed path resolves at all: a linked row must still commit.
        val originals = FakeOriginals().apply { resolveTo = null }
        val reconciler = LocalLibraryReconciler(catalog, originals)

        reconciler.commitLinkedBook(linkedBook("a"), linkedFile("a"))

        assertEquals(listOf("book", "file"), catalog.writes)
        assertEquals(1, catalog.transactions)
    }

    @Test
    fun `removing a linked library drops its rows and keeps its files`() = runTest {
        val catalog = FakeCatalog()
        catalog.files += linkedFile("a")
        catalog.books += linkedBook("a")
        catalog.seriesRows["s1"] = seriesRow("s1")
        catalog.sourceRows += LocalSourceEntity(
            libraryId = "local-linked-x",
            kind = LocalSourceKind.LINKED,
            displayName = "Folder",
            treeUri = "content://tree/x",
            createdAtMs = 0,
        )
        val originals = FakeOriginals()
        val reconciler = LocalLibraryReconciler(catalog, originals)

        reconciler.deleteLinkedLibrary("local-linked-x")

        assertTrue(catalog.books.isEmpty())
        assertTrue(catalog.files.isEmpty())
        assertTrue(catalog.seriesRows.isEmpty())
        assertTrue(catalog.sourceRows.isEmpty())
        assertEquals(0, originals.deleted)
    }

    @Test
    fun `write gate serializes overlapping mutations`() = runBlocking {        val gate = LocalWriteGate()
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        val jobs = (1..8).map {
            async(Dispatchers.Default) {
                gate.exclusive {
                    val now = active.incrementAndGet()
                    maxActive.updateAndGet { previous -> maxOf(previous, now) }
                    delay(10)
                    active.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()

        assertEquals(1, maxActive.get())
        assertFalse(gate.isLocked)
    }

    private fun managedBook() = LocalBookEntity(
        bookId = "book",
        libraryId = "local-default",
        title = "Book",
        number = "1",
        mediaType = "CBZ",
        pageCount = 20,
        numberSort = 1f,
        oneshot = false,
        createdAtMs = 1,
        lastModifiedAtMs = 2,
    )

    private fun managedFile() = LocalBookFileEntity(
        libraryId = "local-default",
        locationKey = "managed:local-default/book/book.cbz",
        bookId = "book",
        sourceKind = LocalSourceKind.MANAGED,
        displayPath = "local-default/book/book.cbz",
        displayName = "book.cbz",
        sizeBytes = 10,
        lastModifiedMs = 2,
        recordedAtMs = 3,
    )

    private fun metadata() = LocalMetadataIndexEntity(
        bookId = "book",
        kind = "author",
        value = "Author",
        normalizedValue = "author",
    )

    private fun linkedBook(
        bookId: String,
        seriesId: String? = null,
        title: String = bookId,
        seriesTitle: String = "",
    ) = LocalBookEntity(
        bookId = bookId,
        libraryId = "local-linked-x",
        seriesId = seriesId,
        title = title,
        number = "1",
        mediaType = "application/zip",
        pageCount = 20,
        numberSort = 1f,
        oneshot = seriesId == null,
        createdAtMs = 1,
        lastModifiedAtMs = 2,
        metadataJson = LocalMetadataCodec.encode(
            LocalBookMetadata(title = title, seriesTitle = seriesTitle),
        ),
    )

    private fun linkedFile(bookId: String) = LocalBookFileEntity(
        libraryId = "local-linked-x",
        locationKey = "content://document/$bookId",
        bookId = bookId,
        sourceKind = LocalSourceKind.LINKED,
        documentId = "document:$bookId",
        displayName = "$bookId.cbz",
        sizeBytes = 10,
        lastModifiedMs = 2,
        recordedAtMs = 3,
    )

    private fun seriesRow(seriesId: String) = LocalSeriesEntity(
        seriesId = seriesId,
        libraryId = "local-linked-x",
        title = seriesId,
        createdAtMs = 1,
        lastModifiedAtMs = 2,
    )

    private class FakeCatalog : LocalCatalogStore {
        var transactions = 0
        val writes = mutableListOf<String>()
        var book: LocalBookEntity? = null
        var file: LocalBookFileEntity? = null
        val books = mutableListOf<LocalBookEntity>()
        val files = mutableListOf<LocalBookFileEntity>()
        val seriesRows = mutableMapOf<String, LocalSeriesEntity>()
        val progressRows = mutableListOf<LocalReadingProgressEntity>()
        val sourceRows = mutableListOf<LocalSourceEntity>()
        val collectionsRows = mutableListOf<LocalCollectionEntity>()
        val collectionSeriesRows = mutableListOf<LocalCollectionSeriesEntity>()
        val readListRows = mutableListOf<LocalReadListEntity>()
        val readListBookRows = mutableListOf<LocalReadListBookEntity>()

        override suspend fun <T> transaction(block: suspend () -> T): T {
            transactions++
            return block()
        }

        override suspend fun source(libraryId: String): LocalSourceEntity? =
            sourceRows.firstOrNull { it.libraryId == libraryId }

        override suspend fun book(bookId: String): LocalBookEntity? =
            books.firstOrNull { it.bookId == bookId } ?: this.book

        override suspend fun fileForBook(bookId: String): LocalBookFileEntity? =
            files.firstOrNull { it.bookId == bookId } ?: file

        override suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity? =
            files.firstOrNull { it.libraryId == libraryId && it.fullHash == fullHash }

        override suspend fun filesForLibrary(libraryId: String): List<LocalBookFileEntity> =
            files.filter { it.libraryId == libraryId }

        override suspend fun booksForLibrary(libraryId: String): List<LocalBookEntity> =
            books.filter { it.libraryId == libraryId }

        override suspend fun seriesForLibrary(libraryId: String): List<LocalSeriesEntity> =
            seriesRows.values.filter { it.libraryId == libraryId }

        override suspend fun allProgress(): List<LocalReadingProgressEntity> = progressRows

        override suspend fun allBooks(): List<LocalBookEntity> = books

        override suspend fun collections(): List<LocalCollectionEntity> = collectionsRows

        override suspend fun readLists(): List<LocalReadListEntity> = readListRows

        override suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity> = collectionSeriesRows

        override suspend fun allReadListBooks(): List<LocalReadListBookEntity> = readListBookRows

        override suspend fun upsertCollection(collection: LocalCollectionEntity) {
            collectionsRows.removeAll { it.collectionId == collection.collectionId }
            collectionsRows += collection
            writes += "collection"
        }

        override suspend fun upsertCollectionSeries(entries: List<LocalCollectionSeriesEntity>) {
            entries.forEach { entry ->
                collectionSeriesRows.removeAll {
                    it.collectionId == entry.collectionId && it.seriesId == entry.seriesId
                }
                collectionSeriesRows += entry
            }
            writes += "collection-series"
        }

        override suspend fun upsertReadList(readList: LocalReadListEntity) {
            readListRows.removeAll { it.readListId == readList.readListId }
            readListRows += readList
            writes += "read-list"
        }

        override suspend fun upsertReadListBooks(entries: List<LocalReadListBookEntity>) {
            entries.forEach { entry ->
                readListBookRows.removeAll {
                    it.readListId == entry.readListId && it.bookId == entry.bookId
                }
                readListBookRows += entry
            }
            writes += "read-list-books"
        }

        override suspend fun deleteAllCollections() {
            collectionsRows.clear()
            writes += "clear-collections"
        }

        override suspend fun deleteAllCollectionSeries() {
            collectionSeriesRows.clear()
            writes += "clear-collection-series"
        }

        override suspend fun deleteAllReadLists() {
            readListRows.clear()
            writes += "clear-read-lists"
        }

        override suspend fun deleteAllReadListBooks() {
            readListBookRows.clear()
            writes += "clear-read-list-books"
        }

        override suspend fun upsertBook(book: LocalBookEntity) {
            this.book = book
            books.removeAll { it.bookId == book.bookId }
            books += book
            writes += "book"
        }

        override suspend fun upsertFile(file: LocalBookFileEntity) {
            files.removeAll { it.libraryId == file.libraryId && it.locationKey == file.locationKey }
            files += file
            writes += "file"
        }

        override suspend fun upsertSeries(series: LocalSeriesEntity) {
            seriesRows[series.seriesId] = series
            writes += "series"
        }

        override suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>) {
            writes += "metadata"
        }

        override suspend fun deleteBookCascade(bookId: String) {
            books.removeAll { it.bookId == bookId }
            files.removeAll { it.bookId == bookId }
            writes += "cascade"
        }

        override suspend fun deleteSeriesRow(seriesId: String) {
            seriesRows.remove(seriesId)
            writes += "delete-series"
        }

        override suspend fun deleteSeriesForLibrary(libraryId: String) {
            seriesRows.values.removeAll { it.libraryId == libraryId }
            writes += "delete-series-all"
        }

        override suspend fun deleteSeriesSourcesForLibrary(libraryId: String) {
            writes += "delete-series-sources"
        }

        override suspend fun deleteSourceRow(libraryId: String) {
            sourceRows.removeAll { it.libraryId == libraryId }
            writes += "delete-source"
        }
    }

    private class FakeOriginals : LocalOriginalStore {
        var resolveTo: File? = File.createTempFile("kmreader-local-", ".cbz").apply {
            writeText("bytes")
            deleteOnExit()
        }
        var deleted = 0
        var deleteResult = true

        override fun resolve(file: LocalBookFileEntity): File? = resolveTo

        override suspend fun delete(file: File): Boolean {
            deleted++
            return deleteResult
        }
    }
}
