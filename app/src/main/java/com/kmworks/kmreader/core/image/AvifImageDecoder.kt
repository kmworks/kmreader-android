package com.kmworks.kmreader.core.image

import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Size
import com.kmworks.kmreader.core.logging.AppLog
import com.radzivon.bartoshyk.avif.coder.Coder
import com.radzivon.bartoshyk.avif.coder.PreferredColorConfig
import com.radzivon.bartoshyk.avif.coder.ScaleMode
import java.io.File
import kotlinx.coroutines.runInterruptible
import okio.Buffer

/**
 * Shared AVIF decoding for every path that bypasses Coil's default decoders.
 *
 * Android's platform decoders only document baseline AVIF (4:2,0, 8-bit, Android 12+) and reject
 * 4:4:4 / 10-bit files; Android 9-11 have no AVIF support at all (issue #202). [Coder] bundles
 * libavif + dav1d so those pages decode consistently on every supported SDK, including offline
 * downloads, On My Device archives, EPUB plates and waifu2x upscaling.
 *
 * Only AVIF brands are matched here (matching the scope of #202). The native library also ships
 * an HEVC decoder, so extending `isAvifHeader` / [BRANDS] to HEIF brands is a future opt-in.
 */
object AvifImageDecoder {

    /** Leading bytes enough to cover the ISO BMFF `ftyp` box and its compatible-brand list. */
    const val HEADER_BYTES = 128

    private const val TAG = "Avif"
    private val AVIF_BRANDS = arrayOf("avif", "avis")
    /** Loaded only when an AVIF actually needs decoding; header sniffing stays pure JVM code. */
    private val coder: Coder by lazy { Coder() }

    /**
     * Parse the ISO BMFF `ftyp` box and report whether its major or compatible brands include
     * `avif` / `avis`. Pure Kotlin (no native load) so the header logic is JVM-testable and cheap
     * enough to call before reading a whole file into memory.
     */
    fun isAvifHeader(header: ByteArray, length: Int = header.size): Boolean {
        val end = minOf(length, header.size)
        if (end < 12) return false
        // Box layout: [0..4) size, [4..8) "ftyp", [8..12) major brand, [16..) compatible brands.
        if (header[4] != 'f'.code.toByte() ||
            header[5] != 't'.code.toByte() ||
            header[6] != 'y'.code.toByte() ||
            header[7] != 'p'.code.toByte()
        ) {
            return false
        }
        val boxSize = ((header[0].toInt() and 0xff) shl 24) or
            ((header[1].toInt() and 0xff) shl 16) or
            ((header[2].toInt() and 0xff) shl 8) or
            (header[3].toInt() and 0xff)
        // size == 0 means "to EOF"; size == 1 is the 64-bit extended-size form (not used by ftyp).
        val limit = if (boxSize >= 16) minOf(boxSize, end) else end
        if (hasBrand(header, 8)) return true
        var offset = 16
        while (offset + 4 <= limit) {
            if (hasBrand(header, offset)) return true
            offset += 4
        }
        return false
    }

    private fun hasBrand(header: ByteArray, offset: Int): Boolean {
        if (offset + 4 > header.size) return false
        for (brand in AVIF_BRANDS) {
            if (header[offset] == brand[0].code.toByte() &&
                header[offset + 1] == brand[1].code.toByte() &&
                header[offset + 2] == brand[2].code.toByte() &&
                header[offset + 3] == brand[3].code.toByte()
            ) {
                return true
            }
        }
        return false
    }

    fun isAvif(bytes: ByteArray): Boolean = isAvifHeader(bytes, minOf(bytes.size, HEADER_BYTES))

    fun isAvif(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val header = ByteArray(HEADER_BYTES)
            val read = input.read(header)
            read > 0 && isAvifHeader(header, read)
        }
    }.getOrDefault(false)

    /** Dimensions from the AVIF header, without decoding pixels; null for non-AVIF or malformed data. */
    fun sizeOf(bytes: ByteArray): Pair<Int, Int>? {
        if (!isAvif(bytes)) return null
        return runCatching {
            coder.getSize(bytes)?.let { it.width to it.height }
                ?.takeIf { it.first > 0 && it.second > 0 }
        }.getOrNull()
    }

    fun sizeOf(file: File): Pair<Int, Int>? {
        if (!isAvif(file)) return null
        return runCatching { file.readBytes() }.getOrNull()?.let(::sizeOf)
    }

    /**
     * Decode an AVIF byte array, bounded by [maxWidth] / [maxHeight] (0 = unbounded) while keeping
     * the aspect ratio. Returns null for non-AVIF input or a native decode failure.
     */
    fun decode(bytes: ByteArray, maxWidth: Int = 0, maxHeight: Int = 0): Bitmap? {
        if (!isAvif(bytes)) return null
        return runCatching {
            val (width, height) = sizeOf(bytes) ?: return@runCatching null
            val scale = minOf(
                1f,
                if (maxWidth > 0) maxWidth.toFloat() / width else Float.MAX_VALUE,
                if (maxHeight > 0) maxHeight.toFloat() / height else Float.MAX_VALUE,
            )
            if (scale >= 1f) {
                coder.decode(bytes, PreferredColorConfig.DEFAULT)
            } else {
                val targetWidth = (width * scale).toInt().coerceAtLeast(1)
                val targetHeight = (height * scale).toInt().coerceAtLeast(1)
                coder.decodeSampled(
                    bytes,
                    targetWidth,
                    targetHeight,
                    PreferredColorConfig.DEFAULT,
                    ScaleMode.FIT,
                )
            }
        }.getOrElse { error ->
            AppLog.w(TAG, "AVIF decode failed: ${error.message}")
            null
        }
    }

    fun decode(file: File, maxWidth: Int = 0, maxHeight: Int = 0): Bitmap? {
        if (!isAvif(file)) return null
        return runCatching { file.readBytes() }.getOrNull()?.let { decode(it, maxWidth, maxHeight) }
    }
}

/**
 * Coil decoder for AVIF pages and covers.
 *
 * Registered after [com.kmworks.kmreader.core.image.upscale.EnhancementDecoder.Factory] on the
 * page loader: upscaling requests decode with their own bounds/sample path (which delegates to
 * [AvifImageDecoder]), while plain page and cover loads land here. The default Android decoders
 * remain responsible for JPEG/PNG/WebP and all other formats.
 */
class AvifDecoderFactory : Decoder.Factory {
    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
        // peek() does not consume the shared ImageSource; closing it would close the underlying source.
        val header = runCatching {
            val buffer = Buffer()
            result.source.source().peek().read(buffer, AvifImageDecoder.HEADER_BYTES.toLong())
            buffer.readByteArray()
        }.getOrDefault(byteArrayOf())
        if (!AvifImageDecoder.isAvifHeader(header)) return null
        return AvifDecoder(result, options)
    }
}

private class AvifDecoder(
    private val result: SourceFetchResult,
    private val options: Options,
) : Decoder {
    override suspend fun decode(): DecodeResult? = runInterruptible {
        // Do not close the shared ImageSource here; Coil closes it when the request finishes.
        val bytes = result.source.source().readByteArray()
        val width = (options.size.width as? Dimension.Pixels)?.px?.takeIf { it > 0 } ?: 0
        val height = (options.size.height as? Dimension.Pixels)?.px?.takeIf { it > 0 } ?: 0
        val bitmap = AvifImageDecoder.decode(bytes, width, height) ?: return@runInterruptible null
        DecodeResult(bitmap.asImage(), isSampled = options.size != Size.ORIGINAL)
    }
}
