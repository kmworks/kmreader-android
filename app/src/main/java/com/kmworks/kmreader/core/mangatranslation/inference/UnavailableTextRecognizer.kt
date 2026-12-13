package com.kmworks.kmreader.core.mangatranslation.inference

import android.graphics.Bitmap
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation

/**
 * Placeholder recognizer bound until the TFLite manga-ocr decoder is wired.
 *
 * The detector, cache, network translation and prompt layers are fully implemented; the only missing
 * piece is the self-regressing manga-ocr TFLite decoder, whose tensor signature must be confirmed from
 * the converted model before a correct implementation can be written. Binding this implementation
 * keeps the DI graph complete and surfaces a clear, actionable message instead of a native crash.
 */
class UnavailableTextRecognizer : TextRecognizer {
    override fun recognize(crop: Bitmap, orientation: TextOrientation): String =
        throw UnsupportedOperationException("本地 OCR 识别器尚未接入：需要确认 manga-ocr TFLite 解码器的 tensor 签名")

    override fun close() = Unit
}
