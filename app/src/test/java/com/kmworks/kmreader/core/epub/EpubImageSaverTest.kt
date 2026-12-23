package com.kmworks.kmreader.core.epub

import org.junit.Assert.assertEquals
import org.junit.Test

/** Naming rules for the saved copy: the gallery trusts the extension, so it must follow the mime. */
class EpubImageSaverTest {

    @Test
    fun `display name replaces the archive extension with the mime one`() {
        // EPUBs spell the same format in many ways; the stored bytes decide, not the href.
        assertEquals("plate.jpg", EpubImageSaver.displayName("plate.jpeg", "image/jpeg"))
        assertEquals("plate.jpg", EpubImageSaver.displayName("OEBPS/Images/plate.JPG", "image/jpeg"))
        assertEquals("scan.png", EpubImageSaver.displayName("scan.bmp", "image/png"))
        assertEquals("diagram.svg", EpubImageSaver.displayName("diagram.svg", "image/svg+xml"))
        assertEquals("cover.avif", EpubImageSaver.displayName("cover.jpg", "image/avif"))
        assertEquals("cover.heic", EpubImageSaver.displayName("cover.jpg", "image/heic"))
        assertEquals("cover.heif", EpubImageSaver.displayName("cover.jpg", "image/heif"))
        assertEquals("plate.jxl", EpubImageSaver.displayName("plate.jpg", "image/jxl"))
    }

    @Test
    fun `display name strips characters a file system would reject`() {
        assertEquals("cover1.jpg", EpubImageSaver.displayName("co:ver*1?.jpg", "image/jpeg"))
        // A name that sanitizes to nothing still has to produce a usable file.
        assertEquals("image.webp", EpubImageSaver.displayName("???.jpg", "image/webp"))
        assertEquals("image.png", EpubImageSaver.displayName("", "image/png"))
    }

    @Test
    fun `unknown image types fall back to jpg`() {
        assertEquals("jpg", EpubImageSaver.extensionFor("image/tiff"))
        assertEquals("jpg", EpubImageSaver.extensionFor("application/octet-stream"))
        // The vector case is the one that is easy to break: SVG has to keep its own extension.
        assertEquals("svg", EpubImageSaver.extensionFor("image/svg+xml"))
    }
}
