package com.kmworks.kmreader.core.local.importer

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class LocalMetadataCacheTest {

    @Test
    fun `one row version decodes once and is reused`() {
        val cache = LocalMetadataCache()
        val book = book("a", title = "Saga", modified = 5L)

        val first = cache.get(book)
        val second = cache.get(book)

        assertSame(first, second)
        assertEquals("Saga", first.seriesTitle)
    }

    @Test
    fun `a re-scanned row is decoded again instead of served stale`() {
        val cache = LocalMetadataCache()
        val before = book("a", title = "Old", modified = 5L)
        val after = book("a", title = "New", modified = 6L)

        assertEquals("Old", cache.get(before).seriesTitle)
        assertEquals("New", cache.get(after).seriesTitle)
        assertNotSame(cache.get(before), cache.get(after))
    }

    private fun book(id: String, title: String, modified: Long) = LocalBookEntity(
        bookId = id,
        libraryId = "local-default",
        title = title,
        number = "1",
        mediaType = "CBZ",
        pageCount = 10,
        numberSort = 1f,
        oneshot = false,
        createdAtMs = 1,
        lastModifiedAtMs = modified,
        metadataJson = LocalMetadataCodec.encode(LocalBookMetadata(seriesTitle = title)),
    )
}
