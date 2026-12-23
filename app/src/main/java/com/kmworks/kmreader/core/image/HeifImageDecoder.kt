package com.kmworks.kmreader.core.image

import android.graphics.Bitmap
import android.os.Build
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.bitmapConfig
import coil3.size.Dimension
import coil3.size.Scale
import coil3.size.Size
import com.kmworks.kmreader.core.logging.AppLog
import com.radzivon.bartoshyk.avif.coder.Coder
import com.radzivon.bartoshyk.avif.coder.PreferredColorConfig
import com.radzivon.bartoshyk.avif.coder.ScaleMode
import java.io.File
import kotlinx.coroutines.runInterruptible
import okio.Buffer

/**
 * Shared HEIF/AVIF decoding for every path that bypasses Coil's default decoders.
 *
 * Android's platform decoders only document baseline AVIF (4:2:0, 8-bit, Android 12+) and reject
 * 4:4:4 / 10-bit files; Android 9-11 have no AVIF support at all (issue #202). HEIC/HEIF has the
 * same 4:4:4 / Main10 gap on older devices. [Coder] bundles libavif + libdav1d + an HEVC decoder,
 * so both container families decode consistently on every supported SDK, including offline
 * downloads, On My Device archives, EPUB plates and waifu2x upscaling.
 *
 * Only the ISO BMFF brands listed in [BRANDS] are matched, so JPEG/PNG/WebP and other formats stay
 * on the platform decoders. Note that the bundled HEVC decoder may require patent licensing in some
 * jurisdictions.
 */
object HeifImageDecoder {

    /** Leading bytes enough to cover the ISO BMFF `ftyp` box and its compatible-brand list. */
    const val HEADER_BYTES = 128

    private const val TAG = "Heif"

    /** AVIF (`avif`/`avis`) and HEIF/HEIC (`mif1`/`msf1`/`heic`/`heix`/`hevc`/`hevx`) brands. */
    private val BRANDS = arrayOf("avif", "avis", "mif1", "msf1", "heic", "heix", "hevc", "hevx")

    /** Loaded only when a HEIF/AVIF actually needs decoding; header sniffing stays pure JVM code. */
    private val coder: Coder by lazy { Coder() }

    /**
     * Parse the ISO BMFF `ftyp` box and report whether its major or compatible brands include a
     * supported HEIF/AVIF brand. Pure Kotlin (no native load) so the header logic is JVM-testable
     * and cheap enough to call before reading a whole file into memory.
     */
    fun isHeifHeader(header: ByteArray, length: Int = header.size): Boolean {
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
        for (brand in BRANDS) {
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

    fun isHeif(bytes: ByteArray): Boolean = isHeifHeader(bytes, minOf(bytes.size, HEADER_BYTES))

    fun isHeif(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val header = ByteArray(HEADER_BYTES)
            val read = input.read(header)
            read > 0 && isHeifHeader(header, read)
        }
    }.getOrDefault(false)

    /** Dimensions from the HEIF/AVIF header, without decoding pixels; null for malformed data. */
    fun sizeOf(bytes: ByteArray): Pair<Int, Int>? {
        if (!isHeif(bytes)) return null
        return runCatching {
            coder.getSize(bytes)?.let { it.width to it.height }
                ?.takeIf { it.first > 0 && it.second > 0 }
        }.getOrNull()
    }

    fun sizeOf(file: File): Pair<Int, Int>? {
        if (!isHeif(file)) return null
        return runCatching { file.readBytes() }.getOrNull()?.let(::sizeOf)
    }

    /**
     * Decode a HEIF/AVIF byte array, bounded by [maxWidth] / [maxHeight] (0 = unbounded) while
     * keeping the aspect ratio. Returns null for non-HEIF input or a native decode failure.
     */
    fun decode(
        bytes: ByteArray,
        maxWidth: Int = 0,
        maxHeight: Int = 0,
        preferredColorConfig: PreferredColorConfig = PreferredColorConfig.DEFAULT,
    ): Bitmap? {
        if (!isHeif(bytes)) return null
        return runCatching {
            val (width, height) = sizeOf(bytes) ?: return@runCatching null
            val scale = minOf(
                1f,
                if (maxWidth > 0) maxWidth.toFloat() / width else Float.MAX_VALUE,
                if (maxHeight > 0) maxHeight.toFloat() / height else Float.MAX_VALUE,
            )
            if (scale >= 1f) {
                coder.decode(bytes, preferredColorConfig)
            } else {
                val targetWidth = (width * scale).toInt().coerceAtLeast(1)
                val targetHeight = (height * scale).toInt().coerceAtLeast(1)
                coder.decodeSampled(
                    bytes,
                    targetWidth,
                    targetHeight,
                    preferredColorConfig,
                    ScaleMode.FIT,
                )
            }
        }.getOrElse { error ->
            AppLog.w(TAG, "HEIF/AVIF decode failed: ${error.message}")
            null
        }
    }

    fun decode(file: File, maxWidth: Int = 0, maxHeight: Int = 0): Bitmap? {
        if (!isHeif(file)) return null
        return runCatching { file.readBytes() }.getOrNull()?.let { decode(it, maxWidth, maxHeight) }
    }

    /** Coil's sampled decode, honoring [scaleMode] (FIT/FILL) and [preferredColorConfig]. */
    fun decodeSampled(
        bytes: ByteArray,
        width: Int,
        height: Int,
        scaleMode: ScaleMode = ScaleMode.FIT,
        preferredColorConfig: PreferredColorConfig = PreferredColorConfig.DEFAULT,
    ): Bitmap? {
        if (!isHeif(bytes)) return null
        if (width <= 0 && height <= 0) return decode(bytes, preferredColorConfig = preferredColorConfig)
        return runCatching {
            coder.decodeSampled(bytes, width, height, preferredColorConfig, scaleMode)
        }.getOrElse { error ->
            AppLog.w(TAG, "HEIF/AVIF sampled decode failed: ${error.message}")
            null
        }
    }
}

/**
 * Coil decoder for HEIF/AVIF pages and covers.
 *
 * Registered after [com.kmworks.kmreader.core.image.upscale.EnhancementDecoder.Factory] on the
 * page loader: upscaling requests decode with their own bounds/sample path (which delegates to
 * [HeifImageDecoder]), while plain page and cover loads land here. The default Android decoders
 * remain responsible for JPEG/PNG/WebP and all other formats.
 */
class HeifDecoderFactory : Decoder.Factory {
    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
        // peek() does not consume the shared ImageSource; closing it would close the underlying source.
        val header = runCatching {
            val buffer = Buffer()
            result.source.source().peek().read(buffer, HeifImageDecoder.HEADER_BYTES.toLong())
            buffer.readByteArray()
        }.getOrDefault(byteArrayOf())
        if (!HeifImageDecoder.isHeifHeader(header)) return null
        // Do not close the shared ImageSource here; Coil closes it when the request finishes.
        val bytes = runCatching { result.source.source().readByteArray() }.getOrNull() ?: return null
        return HeifDecoder(bytes, options, preferredColorConfig(options))
    }

    private fun preferredColorConfig(options: Options): PreferredColorConfig = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            options.bitmapConfig == Bitmap.Config.HARDWARE -> PreferredColorConfig.HARDWARE
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            options.bitmapConfig == Bitmap.Config.RGBA_F16 -> PreferredColorConfig.RGBA_F16
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            options.bitmapConfig == Bitmap.Config.RGBA_1010102 -> PreferredColorConfig.RGBA_1010102
        // DEFAULT lets libavif choose the best color space, preserving HDR when possible.
        else -> PreferredColorConfig.DEFAULT
    }
}

private class HeifDecoder(
    private val bytes: ByteArray,
    private val options: Options,
    private val colorConfig: PreferredColorConfig,
) : Decoder {
    override suspend fun decode(): DecodeResult? = runInterruptible {
        val width = (options.size.width as? Dimension.Pixels)?.px?.takeIf { it > 0 } ?: 0
        val height = (options.size.height as? Dimension.Pixels)?.px?.takeIf { it > 0 } ?: 0
        val scaleMode = when (options.scale) {
            Scale.FILL -> ScaleMode.FILL
            Scale.FIT -> ScaleMode.FIT
        }
        val bitmap = if (options.size == Size.ORIGINAL) {
            HeifImageDecoder.decode(bytes, preferredColorConfig = colorConfig)
        } else {
            HeifImageDecoder.decodeSampled(bytes, width, height, scaleMode, colorConfig)
        } ?: return@runInterruptible null
        DecodeResult(bitmap.asImage(), isSampled = options.size != Size.ORIGINAL)
    }
}
