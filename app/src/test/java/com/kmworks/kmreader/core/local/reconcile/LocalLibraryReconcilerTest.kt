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
import com.kmworks.kmreader.core.local.importer.LocalSeriesMetadata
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
    fun `adding a series to a declared collection survives the next rebuild`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        catalog.books += bookWithoutGroup("b", "s2")
        catalog.seriesRows["s2"] = seriesRow("s2")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.collectionsRows.single().collectionId

        assertTrue(reconciler.addSeriesToCollection(id, listOf("s2")))
        reconciler.rebuildLists()

        assertEquals(setOf("s1", "s2"), catalog.collectionSeriesRows.map { it.seriesId }.toSet())
        // The user's own member is recorded as theirs, so the derivation can never re-derive it away.
        assertTrue(catalog.collectionSeriesRows.any { it.seriesId == "s2" })
    }

    @Test
    fun `a member whose series was deleted leaves its collection`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        catalog.books += bookWithoutGroup("b", "s2")
        catalog.seriesRows["s2"] = seriesRow("s2")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.collectionsRows.single().collectionId
        reconciler.addSeriesToCollection(id, listOf("s2"))

        catalog.books.removeAll { it.bookId == "b" }
        reconciler.rebuildLists()

        assertEquals(listOf("s1"), catalog.collectionSeriesRows.map { it.seriesId })
    }

    @Test
    fun `creating a collection with an existing name adds to that collection`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        catalog.books += bookWithoutGroup("b", "s2")
        catalog.seriesRows["s2"] = seriesRow("s2")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val declared = catalog.collectionsRows.single()

        val id = reconciler.createCollection("favorites", ordered = false, seriesIds = listOf("s2"))

        assertEquals(declared.collectionId, id)
        assertEquals(1, catalog.collectionsRows.size)
        assertEquals(setOf("s1", "s2"), catalog.collectionSeriesRows.map { it.seriesId }.toSet())
    }

    @Test
    fun `a member removed by the user is not re-added by a rescan`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        catalog.books += bookWithGroup("b", "s2", "Favorites")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.collectionsRows.single().collectionId

        assertTrue(reconciler.removeSeriesFromCollection(id, listOf("s1")))
        reconciler.rebuildLists()

        assertEquals(listOf("s2"), catalog.collectionSeriesRows.filterNot { it.removed }.map { it.seriesId })
        assertTrue(catalog.collectionSeriesRows.any { it.seriesId == "s1" && it.removed })
    }

    @Test
    fun `deleting a declared collection keeps a tombstone the scan cannot resurrect`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.collectionsRows.single().collectionId

        assertTrue(reconciler.deleteCollection(id))
        reconciler.rebuildLists()

        assertTrue(catalog.collectionsRows.single().deleted)
        assertTrue(catalog.collectionSeriesRows.isEmpty())
    }

    @Test
    fun `emptying a collection by removing members is refused`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.collectionsRows.single().collectionId

        assertFalse(reconciler.removeSeriesFromCollection(id, listOf("s1")))

        assertEquals(listOf("s1"), catalog.collectionSeriesRows.filterNot { it.removed }.map { it.seriesId })
    }

    @Test
    fun `a book removed from a declared read list stays out of it`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += arcBook("a", "1")
        catalog.books += arcBook("b", "2")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.readListRows.single().readListId

        assertTrue(reconciler.removeBooksFromReadList(id, listOf("a")))
        reconciler.rebuildLists()

        assertEquals(listOf("b"), catalog.readListBookRows.filterNot { it.removed }.map { it.bookId })
        assertTrue(catalog.readListBookRows.any { it.bookId == "a" && it.removed })
    }

    @Test
    fun `drag ordering a read list survives the next derivation`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += arcBook("a", "1")
        catalog.books += arcBook("b", "2")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.readListRows.single().readListId

        assertTrue(reconciler.reorderReadList(id, listOf("b", "a")))
        reconciler.rebuildLists()

        assertEquals(
            listOf("b", "a"),
            catalog.readListBookRows.filterNot { it.removed }.sortedBy { it.sortNumber }.map { it.bookId },
        )
    }

    @Test
    fun `drag ordering makes a collection ordered and keeps its sequence`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += bookWithGroup("a", "s1", "Favorites")
        catalog.books += bookWithGroup("b", "s2", "Favorites")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.rebuildLists()
        val id = catalog.collectionsRows.single().collectionId

        assertTrue(reconciler.reorderCollection(id, listOf("s2", "s1")))
        reconciler.rebuildLists()

        assertTrue(catalog.collectionsRows.single().ordered)
        assertEquals(
            listOf("s2", "s1"),
            catalog.collectionSeriesRows.filterNot { it.removed }.sortedBy { it.sortNumber }.map { it.seriesId },
        )
    }

    @Test
    fun `editing a book's metadata marks the row as user edited`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += linkedBook("a", seriesId = "s1", seriesTitle = "Saga")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        assertTrue(
            reconciler.updateBookMetadata(
                "a",
                LocalBookMetadata(
                    title = "Edited",
                    seriesTitle = "Saga",
                    number = "3",
                    writers = listOf("Alice"),
                    genres = listOf("Drama"),
                ),
            ),
        )

        val edited = catalog.books.single()
        assertTrue(edited.metadataEdited)
        assertEquals("Edited", edited.title)
        val decoded = LocalMetadataCodec.decode(edited.metadataJson)
        assertEquals(listOf("Alice"), decoded.writers)
        assertEquals(listOf("Drama"), decoded.genres)
        assertTrue(catalog.writes.contains("delete-metadata"))
    }

    @Test
    fun `refresh keeps a user's metadata but refreshes the file facts`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += linkedBook("a", seriesId = "s1", seriesTitle = "Saga")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())
        reconciler.updateBookMetadata("a", LocalBookMetadata(title = "Mine", seriesTitle = "Saga"))

        assertTrue(reconciler.refreshBookMetadata("a", LocalBookMetadata(title = "From file", seriesTitle = "Saga"), pageCount = 42))

        val book = catalog.books.single()
        assertEquals("Mine", LocalMetadataCodec.decode(book.metadataJson).title)
        assertEquals(42, book.pageCount)
    }

    @Test
    fun `refresh replaces metadata the user never edited`() = runTest {
        val catalog = FakeCatalog()
        catalog.books += linkedBook("a", seriesId = "s1", seriesTitle = "Saga")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        assertTrue(reconciler.refreshBookMetadata("a", LocalBookMetadata(title = "From file", seriesTitle = "Saga"), pageCount = 42))

        assertEquals("From file", LocalMetadataCodec.decode(catalog.books.single().metadataJson).title)
    }

    @Test
    fun `editing a series merges the override with the previous one`() = runTest {
        val catalog = FakeCatalog()
        catalog.seriesRows["s1"] = seriesRow("s1")
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        assertTrue(reconciler.updateSeriesMetadata("s1", LocalSeriesMetadata(title = "Renamed")))
        assertTrue(reconciler.updateSeriesMetadata("s1", LocalSeriesMetadata(publisher = "Shu")))

        val edited = catalog.seriesRows.getValue("s1")
        assertTrue(edited.metadataEdited)
        assertEquals("Renamed", edited.title)
        val decoded = LocalMetadataCodec.decodeSeries(edited.metadataJson)
        assertEquals("Renamed", decoded.title)
        assertEquals("Shu", decoded.publisher)
    }

    @Test
    fun `backfill refreshes the resolved number and parser version`() = runTest {
        val catalog = FakeCatalog()
        catalog.book = managedBook()
        catalog.file = managedFile()
        val reconciler = LocalLibraryReconciler(catalog, FakeOriginals())

        assertTrue(
            reconciler.applyBackfill(
                bookId = "book",
                metadata = LocalBookMetadata(title = "Book", number = "7"),
                pageCount = 20,
                comicPages = emptyList(),
                parserVersion = 5,
            ),
        )

        assertEquals("7", catalog.book?.number)
        assertEquals(7f, catalog.book?.numberSort)
        assertEquals(5, catalog.book?.metadataParserVersion)
        assertEquals(5, catalog.files.single().metadataParserVersion)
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

    /** A book whose ComicInfo declares a `<SeriesGroup>`, which is what a collection comes from. */
    private fun bookWithGroup(bookId: String, seriesId: String, group: String) =
        linkedBook(bookId, seriesId = seriesId, seriesTitle = "Saga").copy(
            metadataJson = LocalMetadataCodec.encode(
                LocalBookMetadata(seriesTitle = "Saga", seriesGroups = listOf(group)),
            ),
        )

    /** A book that declares no list at all, so only the user can put it in one. */
    private fun bookWithoutGroup(bookId: String, seriesId: String) =
        linkedBook(bookId, seriesId = seriesId, seriesTitle = "Saga")

    /** A book whose ComicInfo names an `<AlternateSeries>` read list and its place in it. */
    private fun arcBook(bookId: String, number: String) = bookWithGroup(bookId, "s1", "Favorites").copy(
        metadataJson = LocalMetadataCodec.encode(
            LocalBookMetadata(seriesTitle = "Saga", alternateSeries = "Arc", alternateNumber = number),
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

        override suspend fun series(seriesId: String): LocalSeriesEntity? = seriesRows[seriesId]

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

        override suspend fun collection(collectionId: String): LocalCollectionEntity? =
            collectionsRows.firstOrNull { it.collectionId == collectionId }

        override suspend fun readLists(): List<LocalReadListEntity> = readListRows

        override suspend fun readList(readListId: String): LocalReadListEntity? =
            readListRows.firstOrNull { it.readListId == readListId }

        override suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity> = collectionSeriesRows

        override suspend fun collectionSeriesFor(collectionId: String): List<LocalCollectionSeriesEntity> =
            collectionSeriesRows.filter { it.collectionId == collectionId }

        override suspend fun allReadListBooks(): List<LocalReadListBookEntity> = readListBookRows

        override suspend fun readListBooksFor(readListId: String): List<LocalReadListBookEntity> =
            readListBookRows.filter { it.readListId == readListId }

        override suspend fun maxCollectionSeriesSort(collectionId: String): Float? =
            collectionSeriesFor(collectionId).maxOfOrNull { it.sortNumber }

        override suspend fun maxReadListBookSort(readListId: String): Float? =
            readListBooksFor(readListId).maxOfOrNull { it.sortNumber }

        override suspend fun deleteCollectionSeries(collectionId: String) {
            collectionSeriesRows.removeAll { it.collectionId == collectionId }
            writes += "delete-collection-series"
        }

        override suspend fun deleteCollectionSeriesRow(collectionId: String, seriesId: String) {
            collectionSeriesRows.removeAll { it.collectionId == collectionId && it.seriesId == seriesId }
            writes += "delete-collection-series-row"
        }

        override suspend fun deleteCollectionRow(collectionId: String) {
            collectionsRows.removeAll { it.collectionId == collectionId }
            writes += "delete-collection"
        }

        override suspend fun deleteReadListBooks(readListId: String) {
            readListBookRows.removeAll { it.readListId == readListId }
            writes += "delete-read-list-books"
        }

        override suspend fun deleteReadListBookRow(readListId: String, bookId: String) {
            readListBookRows.removeAll { it.readListId == readListId && it.bookId == bookId }
            writes += "delete-read-list-book-row"
        }

        override suspend fun deleteReadListRow(readListId: String) {
            readListRows.removeAll { it.readListId == readListId }
            writes += "delete-read-list"
        }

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

        override suspend fun deleteBookMetadata(bookId: String) {
            writes += "delete-metadata"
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
