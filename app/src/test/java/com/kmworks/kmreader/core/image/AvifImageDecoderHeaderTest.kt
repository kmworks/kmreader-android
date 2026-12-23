package com.kmworks.kmreader.core.image

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the ISO BMFF `ftyp` sniffing used to route AVIF pages to the bundled decoder. */
class AvifImageDecoderHeaderTest {

    @Test
    fun majorAvifBrandIsDetected() {
        assertTrue(AvifImageDecoder.isAvifHeader(ftyp("avif", emptyArray())))
        assertTrue(AvifImageDecoder.isAvifHeader(ftyp("avis", emptyArray())))
    }

    @Test
    fun compatibleAvifBrandIsDetected() {
        assertTrue(AvifImageDecoder.isAvifHeader(ftyp("mif1", arrayOf("mif1", "miaf", "avif"))))
        assertTrue(AvifImageDecoder.isAvifHeader(ftyp("mif1", arrayOf("avis"))))
    }

    @Test
    fun nonAvifBrandsAreRejected() {
        assertFalse(AvifImageDecoder.isAvifHeader(ftyp("jpeg", emptyArray())))
        assertFalse(AvifImageDecoder.isAvifHeader(ftyp("mif1", arrayOf("mif1", "heic", "hevc"))))
        assertFalse(AvifImageDecoder.isAvifHeader(ftyp("heic", arrayOf("mif1", "heic"))))
    }

    @Test
    fun brandsOutsideTheFtypBoxAreIgnored() {
        val header = ftyp("mif1", arrayOf("mif1", "heic")).copyOf(64)
        // Append "avif" past the ftyp box boundary (declared 24 bytes).
        header[32] = 'a'.code.toByte()
        header[33] = 'v'.code.toByte()
        header[34] = 'i'.code.toByte()
        header[35] = 'f'.code.toByte()
        assertFalse(AvifImageDecoder.isAvifHeader(header))
    }

    @Test
    fun nonIsoBmffHeadersAndShortInputsAreRejected() {
        assertFalse(AvifImageDecoder.isAvifHeader(byteArrayOf()))
        assertFalse(AvifImageDecoder.isAvifHeader("RIFF....WEBPVP8 ".toByteArray()))
        val webpWithAvifText = "RIFF....WEBPavif".toByteArray()
        assertFalse(AvifImageDecoder.isAvifHeader(webpWithAvifText))
        assertFalse(AvifImageDecoder.isAvifHeader(ftyp("avif", emptyArray()).copyOf(11)))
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
