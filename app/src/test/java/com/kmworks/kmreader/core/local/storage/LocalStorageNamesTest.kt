package com.kmworks.kmreader.core.local.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalStorageNamesTest {

    @Test
    fun `file names cannot escape their directory`() {
        assertEquals("secret.cbz", LocalStorageNames.sanitizeFileName("../secret.cbz"))
        assertEquals("passwd.pdf", LocalStorageNames.sanitizeFileName("/etc/passwd.pdf"))
        assertEquals("book", LocalStorageNames.sanitizeFileName("..."))
        assertEquals("book", LocalStorageNames.sanitizeFileName("   "))
    }

    @Test
    fun `illegal characters and reserved names stay portable`() {
        assertEquals("Bat_man_.01.cbz", LocalStorageNames.sanitizeFileName("Bat:man?.01.cbz"))
        assertEquals("_CON.epub", LocalStorageNames.sanitizeFileName("CON.epub"))
        assertEquals("café.cbz", LocalStorageNames.sanitizeFileName("café.cbz"))
    }

    @Test
    fun `conflict suffixes keep the extension last`() {
        assertEquals("book-2.cbz", LocalStorageNames.withConflictSuffix("book.cbz", 2))
        assertEquals("book-3", LocalStorageNames.withConflictSuffix("book", 3))
    }

    @Test
    fun `directory segments are not allowed to become dot segments`() {
        val segment = LocalStorageNames.sanitizeSegment("../..", "library")
        assertFalse(segment.contains(".."))
        assertEquals("library", LocalStorageNames.sanitizeSegment("..", "library"))
        assertEquals("book", LocalStorageNames.sanitizeSegment(" ", "book"))
        assertTrue(LocalStorageNames.sanitizeSegment("local-default", "library").isNotEmpty())
    }
}
