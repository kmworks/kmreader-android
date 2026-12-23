package com.kmworks.kmreader.core.image

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the ISO BMFF `ftyp` sniffing used to route HEIF/AVIF pages to the bundled decoder. */
class HeifImageDecoderHeaderTest {

    @Test
    fun majorAvifAndHeifBrandsAreDetected() {
        for (brand in arrayOf("avif", "avis", "mif1", "msf1", "heic", "heix", "hevc", "hevx")) {
            assertTrue("major brand $brand", HeifImageDecoder.isHeifHeader(ftyp(brand, emptyArray())))
        }
    }

    @Test
    fun compatibleAvifAndHeifBrandsAreDetected() {
        assertTrue(HeifImageDecoder.isHeifHeader(ftyp("mif1", arrayOf("mif1", "miaf", "avif"))))
        assertTrue(HeifImageDecoder.isHeifHeader(ftyp("mif1", arrayOf("avis"))))
        assertTrue(HeifImageDecoder.isHeifHeader(ftyp("mif1", arrayOf("mif1", "heic", "mif1"))))
        assertTrue(HeifImageDecoder.isHeifHeader(ftyp("isom", arrayOf("isom", "heix"))))
    }

    @Test
    fun nonHeifBrandsAreRejected() {
        assertFalse(HeifImageDecoder.isHeifHeader(ftyp("jpeg", emptyArray())))
        assertFalse(HeifImageDecoder.isHeifHeader(ftyp("isom", arrayOf("isom", "mp42", "avc1"))))
    }

    @Test
    fun brandsOutsideTheFtypBoxAreIgnored() {
        val header = ftyp("isom", arrayOf("isom", "mp42")).copyOf(64)
        // Append "heic" past the ftyp box boundary (declared 24 bytes).
        "heic".forEachIndexed { i, c -> header[32 + i] = c.code.toByte() }
        assertFalse(HeifImageDecoder.isHeifHeader(header))
    }

    @Test
    fun sizeZeroFtypExtendsToEndOfHeader() {
        val header = ftyp("isom", arrayOf("isom", "mp42")).copyOf(40)
        header[0] = 0
        header[1] = 0
        header[2] = 0
        header[3] = 0
        "avif".forEachIndexed { i, c -> header[32 + i] = c.code.toByte() }
        assertTrue(HeifImageDecoder.isHeifHeader(header))
    }

    @Test
    fun nonIsoBmffHeadersAndShortInputsAreRejected() {
        assertFalse(HeifImageDecoder.isHeifHeader(byteArrayOf()))
        assertFalse(HeifImageDecoder.isHeifHeader("RIFF....WEBPVP8 ".toByteArray()))
        assertFalse(HeifImageDecoder.isHeifHeader("RIFF....WEBPheic".toByteArray()))
        assertFalse(HeifImageDecoder.isHeifHeader(ftyp("heic", emptyArray()).copyOf(11)))
        assertFalse(HeifImageDecoder.isHeif(byteArrayOf(0, 0, 0, 20, 'f'.code.toByte(), 't'.code.toByte())))
    }

    /** Builds a minimal `ftyp` box: [size][ftyp][major][minor][compatible brands...]. */
    private fun ftyp(major: String, compatible: Array<String>): ByteArray {
        val size = 16 + compatible.size * 4
        val box = ByteArray(size)
        box[0] = (size ushr 24).toByte()
        box[1] = (size ushr 16).toByte()
        box[2] = (size ushr 8).toByte()
        box[3] = size.toByte()
        "ftyp".forEachIndexed { i, c -> box[4 + i] = c.code.toByte() }
        major.forEachIndexed { i, c -> box[8 + i] = c.code.toByte() }
        compatible.forEachIndexed { index, brand ->
            brand.forEachIndexed { i, c -> box[16 + index * 4 + i] = c.code.toByte() }
        }
        return box
    }
}
