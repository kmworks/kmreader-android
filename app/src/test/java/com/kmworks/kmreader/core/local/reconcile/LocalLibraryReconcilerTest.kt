package com.kmworks.kmreader.core.local.reconcile

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalMetadataIndexEntity
import com.kmworks.kmreader.core.local.db.LocalSourceEntity
import com.kmworks.kmreader.core.local.db.LocalSourceKind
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
    fun `write gate serializes overlapping mutations`() = runBlocking {
        val gate = LocalWriteGate()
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

    private class FakeCatalog : LocalCatalogStore {
        var transactions = 0
        val writes = mutableListOf<String>()
        var book: LocalBookEntity? = null
        var file: LocalBookFileEntity? = null

        override suspend fun <T> transaction(block: suspend () -> T): T {
            transactions++
            return block()
        }

        override suspend fun source(libraryId: String): LocalSourceEntity? = null
        override suspend fun book(bookId: String): LocalBookEntity? = book
        override suspend fun fileForBook(bookId: String): LocalBookFileEntity? = file
        override suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity? = null

        override suspend fun upsertBook(book: LocalBookEntity) {
            this.book = book
            writes += "book"
        }

        override suspend fun upsertFile(file: LocalBookFileEntity) {
            writes += "file"
        }

        override suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>) {
            writes += "metadata"
        }

        override suspend fun deleteBookCascade(bookId: String) {
            writes += "cascade"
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
