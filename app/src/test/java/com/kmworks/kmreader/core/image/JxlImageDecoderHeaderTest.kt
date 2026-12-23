package com.kmworks.kmreader.core.image

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the JPEG XL header sniffing (bare codestream and ISO BMFF container). */
class JxlImageDecoderHeaderTest {

    @Test
    fun bareCodestreamMagicIsDetected() {
        assertTrue(JxlImageDecoder.isJxlHeader(byteArrayOf(0xff.toByte(), 0x0a, 0x00, 0x00)))
    }

    @Test
    fun isoBmffContainerMagicIsDetected() {
        assertTrue(JxlImageDecoder.isJxlHeader(CONTAINER_MAGIC.copyOf(32)))
        assertTrue(JxlImageDecoder.isJxlHeader(CONTAINER_MAGIC))
    }

    @Test
    fun otherFormatsAreRejected() {
        assertFalse(JxlImageDecoder.isJxlHeader("RIFF....WEBPVP8 ".toByteArray()))
        assertFalse(JxlImageDecoder.isJxlHeader(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())))
        assertFalse(JxlImageDecoder.isJxlHeader(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        // An AVIF ftyp box carries no JXL magic.
        val avif = ByteArray(32)
        "ftyp".forEachIndexed { i, c -> avif[4 + i] = c.code.toByte() }
        "avif".forEachIndexed { i, c -> avif[8 + i] = c.code.toByte() }
        assertFalse(JxlImageDecoder.isJxlHeader(avif))
    }

    @Test
    fun truncatedHeadersAreRejected() {
        assertFalse(JxlImageDecoder.isJxlHeader(byteArrayOf()))
        assertFalse(JxlImageDecoder.isJxlHeader(byteArrayOf(0xff.toByte())))
        assertFalse(JxlImageDecoder.isJxlHeader(CONTAINER_MAGIC.copyOf(CONTAINER_MAGIC.size - 1)))
    }

    private companion object {
        val CONTAINER_MAGIC = byteArrayOf(
            0x00, 0x00, 0x00, 0x0c,
            'J'.code.toByte(), 'X'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(),
            0x0d, 0x0a, 0x87.toByte(), 0x0a,
        )
    }
}
