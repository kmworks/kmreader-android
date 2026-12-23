package com.kmworks.kmreader.core.image

import android.graphics.Bitmap
import java.io.File

/**
 * Single entry point for image formats Android's platform decoders cannot handle reliably:
 * HEIF/AVIF (4:4:4, 10-bit, Android 9–11; issue #202) and JPEG XL (all API levels).
 *
 * Header sniffing is pure Kotlin; the native libraries are loaded lazily by [HeifImageDecoder] /
 * [JxlImageDecoder] only when a matching image is actually decoded. Callers that bypass Coil
 * (upscaling, local covers, aspect detection, EPUB plates) use this object; Coil page and cover
 * loads use [HeifDecoderFactory] and [JxlDecoderFactory].
 */
object BundledImageDecoder {

    /** Leading bytes enough to cover a HEIF/AVIF `ftyp` box and its compatible-brand list. */
    const val HEADER_BYTES = HeifImageDecoder.HEADER_BYTES

    fun isSupportedHeader(header: ByteArray, length: Int = header.size): Boolean =
        HeifImageDecoder.isHeifHeader(header, length) || JxlImageDecoder.isJxlHeader(header, length)

    fun isSupported(bytes: ByteArray): Boolean =
        HeifImageDecoder.isHeif(bytes) || JxlImageDecoder.isJxl(bytes)

    fun isSupported(file: File): Boolean =
        HeifImageDecoder.isHeif(file) || JxlImageDecoder.isJxl(file)

    /** Dimensions without decoding pixels; null for non-bundled or malformed input. */
    fun sizeOf(bytes: ByteArray): Pair<Int, Int>? = when {
        HeifImageDecoder.isHeif(bytes) -> HeifImageDecoder.sizeOf(bytes)
        JxlImageDecoder.isJxl(bytes) -> JxlImageDecoder.sizeOf(bytes)
        else -> null
    }

    fun sizeOf(file: File): Pair<Int, Int>? {
        if (!isSupported(file)) return null
        return runCatching { file.readBytes() }.getOrNull()?.let(::sizeOf)
    }

    /** Decode to fit within [maxWidth] / [maxHeight] (0 = unbounded); null on failure. */
    fun decode(bytes: ByteArray, maxWidth: Int = 0, maxHeight: Int = 0): Bitmap? = when {
        HeifImageDecoder.isHeif(bytes) -> HeifImageDecoder.decode(bytes, maxWidth, maxHeight)
        JxlImageDecoder.isJxl(bytes) -> JxlImageDecoder.decode(bytes, maxWidth, maxHeight)
        else -> null
    }

    fun decode(file: File, maxWidth: Int = 0, maxHeight: Int = 0): Bitmap? {
        if (!isSupported(file)) return null
        return runCatching { file.readBytes() }.getOrNull()?.let { decode(it, maxWidth, maxHeight) }
    }
}
