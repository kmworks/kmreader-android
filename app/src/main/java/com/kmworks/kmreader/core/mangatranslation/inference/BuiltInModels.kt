package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.model.MangaModelEngine
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.model.ModelFile

/**
 * Built-in model catalog for on-device manga OCR.
 *
 * These are the Android-loadable equivalents of the iOS CoreML catalog. Every entry is Apache-2.0
 * and pinned to an immutable revision + sha256 so each file is verified before it is loaded.
 *
 * The detector is ogkalu's RT-DETR v4-s INT8 — byte-identical to the model bundled in byok-translate
 * and carrying the same three labels (0 bubble / 1 text_bubble / 2 text_free) as the iOS detector.
 * The recognizer is the community TFLite conversion of kha-white/manga-ocr (same upstream as the
 * iOS `manga-ocr-*` models), which supports vertical text, furigana and multi-line bubbles.
 */
object BuiltInModels {

    const val DETECTOR_ID = "ogkalu-rt-detr-v4-s-int8"
    const val RECOGNIZER_ID = "manga-ocr-tflite-2025"
    const val KEMOLATE_ID = "kemolate-ocr-out26-int8"

    // Kemolate OCR (azeranex/kemolate-ocr): 11,331-token ja/ko/zh vocab; English is also supported
    // and has been verified on device.
    // Pinned to the out26 tag's immutable commit (its README says to use a tag, not main).
    const val KEMOLATE_REVISION = "54c99154a7f49b3fdd80102c117414ff8d2edac3"
    private const val KEMOLATE_BASE =
        "https://huggingface.co/azeranex/kemolate-ocr/resolve/$KEMOLATE_REVISION"

    const val DETECTOR_REVISION = "16e8a622f91fabc6b5b65c96d32d1183f8843546"
    private const val DETECTOR_BASE =
        "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/$DETECTOR_REVISION"

    // Pinned to an immutable revision (not `main`) so a later upstream edit can never silently change
    // the bytes the sha256 pins expect. Verified identical to `main` on 2026-12-19.
    const val RECOGNIZER_REVISION = "12bc15a682790db3de01b7fbdd44606de545e4b3"
    private const val OCR_BASE =
        "https://huggingface.co/bluolightning/manga-ocr-tflite/resolve/$RECOGNIZER_REVISION"

    val detector = MangaModelInfo(
        id = DETECTOR_ID,
        name = "Comic text & bubble detector (RT-DETR v4-s int8)",
        version = 1,
        license = "Apache-2.0",
        capability = "detection",
        role = "detector",
        engine = MangaModelEngine.RtDetrV2,
        files = listOf(
            ModelFile(
                fileName = "detector-v4-s_int8.onnx",
                url = "$DETECTOR_BASE/detector-v4-s_int8.onnx",
                sha256 = "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79",
                bytes = 11_120_765L,
            ),
        ),
    )

    /**
     * 2025 manga-ocr in float16 — the mobile-friendly tier. encoder 11.2 MB + decoder 49.4 MB,
     * plus the float32 embeddings file the decoder needs and the vocab CSV tokenizer.
     * Total ≈ 80 MB, comparable to the iOS `manga-ocr-mobile-2026` 29 MB package but with full 2025 weights.
     */
    val recognizer = MangaModelInfo(
        id = RECOGNIZER_ID,
        name = "Manga OCR 2025 (TFLite fp16)",
        version = 1,
        license = "Apache-2.0",
        capability = "ocr",
        role = "recognizer",
        engine = MangaModelEngine.MangaOcrTransformer,
        languageCodes = listOf("ja"),
        files = listOf(
            ModelFile(
                fileName = "mocr_2025_encoder_float16.tflite",
                url = "$OCR_BASE/mocr_2025_encoder_float16.tflite",
                sha256 = "7f0abf3d3143ce6335e31f6259f71fc84de0cc5693f6d31bcf0828fd34ab06bc",
                bytes = 11_218_620L,
            ),
            ModelFile(
                fileName = "mocr_2025_decoder_float16.tflite",
                url = "$OCR_BASE/mocr_2025_decoder_float16.tflite",
                sha256 = "543e569c9aac6b14dd355c39a27dc4b10c9cfa467290cddcbc88b59af3603642",
                bytes = 49_433_300L,
            ),
            // NOTE: mocr_2025_embeddings_float32.bin is intentionally NOT downloaded — this decoder
            // consumes integer input_ids and embeds them internally, so the embeddings table is unused.
            ModelFile(
                fileName = "vocab.csv",
                url = "$OCR_BASE/vocab.csv",
                // Non-LFS file, so the hash is computed from the content itself (not an LFS oid).
                // Verified against the live file on 2026-12-19.
                sha256 = "b16c1cd27ecce8ede5fd358c706eec910cb632d5e032a8709e7703d0365b6d51",
                bytes = 48_468L,
            ),
        ),
    )

    /**
     * Kemolate OCR (int8 ONNX): same cacheless encoder-decoder contract as the TFLite manga-ocr
     * recognizer, but with the extended 11,331-token ja/ko/zh vocabulary and verified English support. ~125 MB.
     */
    val kemolateRecognizer = MangaModelInfo(
        id = KEMOLATE_ID,
        name = "Kemolate OCR (ONNX int8)",
        version = 1,
        license = "CC-BY-SA-4.0",
        capability = "ocr",
        role = "recognizer",
        engine = MangaModelEngine.KemolateOcr,
        languageCodes = listOf("ja", "ko", "zh", "en"),
        files = listOf(
            ModelFile(
                fileName = "encoder_model_quantized.onnx",
                url = "$KEMOLATE_BASE/encoder_model_quantized.onnx",
                sha256 = "f3b44b8ec5098198c746de485c02007a93247de179c1f113b0640e43d6721e4b",
                bytes = 87_069_314L,
            ),
            ModelFile(
                fileName = "decoder_model_quantized.onnx",
                url = "$KEMOLATE_BASE/decoder_model_quantized.onnx",
                sha256 = "0bb9019c734d28b0c1f0257e9811ae5268f01e60ef5c4de48d4310a12de942ef",
                bytes = 37_644_136L,
            ),
            ModelFile(
                fileName = "tokenizer.json",
                url = "$KEMOLATE_BASE/tokenizer.json",
                sha256 = "b2503bc8bdc90aedda467b07888627a14f0522f8b6762e1c179cc18c9d99b0f9",
                bytes = 148_655L,
            ),
        ),
    )

    val all: List<MangaModelInfo> = listOf(detector, recognizer, kemolateRecognizer)

    fun byId(id: String): MangaModelInfo? = all.firstOrNull { it.id == id }
}
