package com.kmworks.kmreader.core.image

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the shared dispatch across all bundled formats without loading native libraries. */
class BundledImageDecoderHeaderTest {

    @Test
    fun heifAndJxlHeadersAreSupported() {
        val avif = ByteArray(32)
        avif[0] = 32
        "ftypavif".forEachIndexed { i, c -> avif[4 + i] = c.code.toByte() }
        assertTrue(BundledImageDecoder.isSupportedHeader(avif))

        val heic = ByteArray(32)
        heic[0] = 32
        "ftypheic".forEachIndexed { i, c -> heic[4 + i] = c.code.toByte() }
        assertTrue(BundledImageDecoder.isSupportedHeader(heic))

        assertTrue(BundledImageDecoder.isSupportedHeader(byteArrayOf(0xff.toByte(), 0x0a, 0x01)))
        assertTrue(
            BundledImageDecoder.isSupportedHeader(
                byteArrayOf(0x00, 0x00, 0x00, 0x0c, 'J'.code.toByte(), 'X'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(), 0x0d, 0x0a, 0x87.toByte(), 0x0a),
            ),
        )
    }

    @Test
    fun platformFormatsKeepDefaultDecoders() {
        assertFalse(BundledImageDecoder.isSupportedHeader("RIFF....WEBPVP8 ".toByteArray()))
        assertFalse(BundledImageDecoder.isSupportedHeader(byteArrayOf(0xff.toByte(), 0xd8.toByte())))
        assertFalse(BundledImageDecoder.isSupportedHeader(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertFalse(BundledImageDecoder.isSupportedHeader(byteArrayOf()))
    }
}
