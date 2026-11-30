package com.kmworks.kmreader.core.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The long-press payload is a plain string off the JS bridge: a malformed record must be dropped
 * silently (no menu, no crash), and only images the reader could re-fetch may reach the menu.
 */
class EpubImagePressTest {

    /** Stand-in for [EpubWeb.hrefFromUrl], which needs android.net.Uri. */
    private val hrefOf: (String) -> String? = { url ->
        if (url.startsWith("https://kmreader-epub.local/")) {
            url.removePrefix("https://kmreader-epub.local/").substringAfter('/', "").ifEmpty { null }
        } else {
            null
        }
    }

    @Test
    fun `parse maps the page URL back to an archive href`() {
        val target = EpubImagePress.parse(
            """{"src":"https://kmreader-epub.local/dto1/OEBPS/Images/plate.jpg","alt":"Plate 3"}""",
            hrefOf,
        )
        assertEquals("OEBPS/Images/plate.jpg", target!!.href)
        assertEquals("plate.jpg", target.fileName)
        assertEquals("Plate 3", target.alt)
    }

    @Test
    fun `parse drops sources this reader cannot re-fetch`() {
        // data:/blob: images and remote hosts have no archive href: view and save would both fail.
        assertNull(EpubImagePress.parse("""{"src":"data:image/png;base64,AAAA"}""", hrefOf))
        assertNull(EpubImagePress.parse("""{"src":"https://example.com/a.jpg"}""", hrefOf))
        assertNull(EpubImagePress.parse("""{"src":"blob:xyz"}""", hrefOf))
    }

    @Test
    fun `parse drops malformed payloads`() {
        assertNull(EpubImagePress.parse("not json", hrefOf))
        assertNull(EpubImagePress.parse("{}", hrefOf))
        assertNull(EpubImagePress.parse("""{"src":"   "}""", hrefOf))
        // A URL with no resource path cannot be resolved to an href by the mapper either.
        assertNull(EpubImagePress.parse("""{"src":"https://kmreader-epub.local/dto1"}""", hrefOf))
    }

    @Test
    fun `parse caps the alt text used as the menu title`() {
        val long = "a".repeat(EpubImagePress.MAX_ALT_CHARS + 500)
        val target = EpubImagePress.parse(
            """{"src":"https://kmreader-epub.local/dto1/a.jpg","alt":"$long"}""",
            hrefOf,
        )
        assertEquals(EpubImagePress.MAX_ALT_CHARS, target!!.alt.length)
    }
}
