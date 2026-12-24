package com.kmworks.kmreader.core.pdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Verifies the PDFBox outline paths used by [PdfOutlineReader] with Bouncy Castle excluded from the
 * runtime classpath (`pdfbox-android` excludes it because only certificate-encrypted PDFs use it).
 */
class PdfOutlineReaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val memoryUsage: MemoryUsageSetting = MemoryUsageSetting.setupMainMemoryOnly(64L * 1024L * 1024L)

    @Test
    fun `bouncy castle is absent from test runtime classpath`() {
        assertBouncyCastleAbsent()
    }

    @Test
    fun `unencrypted pdf outline reads nested bookmarks and 0-based page numbers`() {
        assertBouncyCastleAbsent()
        val file = File(temp.root, "outline.pdf")
        writePdf(file, policy = null)

        PDDocument.load(file, memoryUsage).use { doc ->
            assertEquals(3, doc.numberOfPages)
            val root = doc.documentCatalog?.documentOutline
            assertNotNull(root)
            val first = root?.firstChild
            assertEquals("Chapter 1", first?.title)
            assertEquals(0, (first?.destination as? PDPageDestination)?.retrievePageNumber())
            assertEquals("Section 1.1", first?.firstChild?.title)
            assertEquals(1, (first?.firstChild?.destination as? PDPageDestination)?.retrievePageNumber())
            assertNull(first?.firstChild?.nextSibling)
            val second = first?.nextSibling
            assertEquals("Chapter 2", second?.title)
            assertEquals(2, (second?.destination as? PDPageDestination)?.retrievePageNumber())
            assertNull(second?.nextSibling)
        }
    }

    @Test
    fun `owner-password-only pdf opens with empty password and reads outline without bouncy castle`() {
        assertBouncyCastleAbsent()
        val file = File(temp.root, "owner-encrypted.pdf")
        // Matches PDF outline reading on Android: owner password restricts permissions, user password is empty.
        writePdf(file, policy = StandardProtectionPolicy("owner-secret", "", AccessPermission()))

        PDDocument.load(file, "", memoryUsage).use { doc ->
            assertEquals(3, doc.numberOfPages)
            assertEquals("Chapter 1", doc.documentCatalog?.documentOutline?.firstChild?.title)
        }
    }

    @Test
    fun `user-password pdf fails with catchable password exception without bouncy castle`() {
        assertBouncyCastleAbsent()
        val file = File(temp.root, "user-encrypted.pdf")
        writePdf(file, policy = StandardProtectionPolicy("owner-secret", "user-secret", AccessPermission()))

        try {
            PDDocument.load(file, "", memoryUsage).close()
            fail("Expected InvalidPasswordException for a password-protected user password")
        } catch (expected: InvalidPasswordException) {
            // PdfOutlineReader catches Exception, so this fails gracefully without crashing.
        }
    }

    private fun assertBouncyCastleAbsent() {
        try {
            Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
            fail("BouncyCastleProvider should not be on the classpath after excluding org.bouncycastle")
        } catch (expected: ClassNotFoundException) {
            // Expected.
        }
    }

    private fun writePdf(file: File, policy: StandardProtectionPolicy?) {
        PDDocument().use { doc ->
            val pages = List(3) { PDPage().also { page -> doc.addPage(page) } }
            val outline = PDDocumentOutline()
            doc.documentCatalog.documentOutline = outline

            val chapter1 = PDOutlineItem()
            chapter1.title = "Chapter 1"
            chapter1.setDestination(pages[0])
            val section = PDOutlineItem()
            section.title = "Section 1.1"
            section.setDestination(pages[1])
            chapter1.addLast(section)
            outline.addLast(chapter1)

            val chapter2 = PDOutlineItem()
            chapter2.title = "Chapter 2"
            chapter2.setDestination(pages[2])
            outline.addLast(chapter2)

            if (policy != null) doc.protect(policy)
            doc.save(file)
        }
    }
}
