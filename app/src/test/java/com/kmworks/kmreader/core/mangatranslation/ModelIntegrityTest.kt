package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.ModelIntegrity
import com.kmworks.kmreader.core.mangatranslation.inference.ModelIntegrityError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelIntegrityTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `file verification streams valid content without changing digest`() {
        val bytes = ByteArray(256 * 1024) { index -> (index % 251).toByte() }
        val file = temporaryFolder.newFile("model.bin").apply { writeBytes(bytes) }
        val expectedHash = ModelIntegrity.sha256(bytes)

        assertEquals(expectedHash, ModelIntegrity.sha256(file))
        assertNull(ModelIntegrity.verify(file, expectedHash, bytes.size.toLong()))
    }

    @Test
    fun `file verification rejects wrong size before checksum`() {
        val file = temporaryFolder.newFile("short.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertEquals(
            ModelIntegrityError.SIZE_MISMATCH,
            ModelIntegrity.verify(file, ModelIntegrity.sha256(byteArrayOf(1, 2, 3)), 4),
        )
    }

    @Test
    fun `file verification rejects same size content changes`() {
        val original = byteArrayOf(1, 2, 3, 4)
        val changed = byteArrayOf(1, 2, 3, 5)
        val file = temporaryFolder.newFile("changed.bin").apply { writeBytes(changed) }
        assertEquals(
            ModelIntegrityError.CHECKSUM_MISMATCH,
            ModelIntegrity.verify(file, ModelIntegrity.sha256(original), original.size.toLong()),
        )
    }
}
