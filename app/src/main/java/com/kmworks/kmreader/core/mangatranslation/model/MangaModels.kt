package com.kmworks.kmreader.core.mangatranslation.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Domain types for on-device manga translation, mirroring the iOS `Features/MangaTranslation` module.
 *
 * The pipeline is: [DetectedRegion] (local detector) -> [OcrBlock] (local recognizer) ->
 * [TranslatedBlock] (text LLM) -> [PageTranslation] (cached, keyed by [PageTranslationKey]).
 * Every type here is plain Kotlin so the JVM unit tests can exercise the pipeline logic without
 * Android or Compose.
 */

/** Label ids emitted by the RT-DETR detector. Mirrors the ogkalu / kmworks catalog labels. */
enum class RegionLabel(val raw: Int) {
    /** Outer bubble contour. Never recognized or typeset; it only exists to derive a fill colour. */
    Bubble(0),
    /** Text inside a bubble. */
    TextBubble(1),
    /** Text floating outside any bubble. */
    TextFree(2);

    companion object {
        fun fromRaw(raw: Int): RegionLabel? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * A normalized text region from the detector. Coordinates are 0..1 relative to the full page image,
 * so they survive rotation / border crop / enhanced-bitmap swaps as long as the key carries those.
 */
@Serializable
data class DetectedRegion(
    val index: Int,
    val label: RegionLabel,
    /** Normalized left/top/right/bottom in 0..1. */
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val score: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Direction the recognizer should read a block in; drives both OCR rotation and typesetting. */
enum class TextOrientation { Horizontal, Vertical }

/** One recognized block. [id] is the stable 1-based number shown to the LLM and drawn on the page. */
@Serializable
data class OcrBlock(
    val id: Int,
    val text: String,
    val orientation: TextOrientation,
    val region: DetectedRegion,
    /** Recognizer confidence, used for the "low confidence -> AI OCR retry" policy. */
    val confidence: Float = 1f,
)

/** A block after translation. [id] must match the source [OcrBlock.id] exactly. */
@Serializable
data class TranslatedBlock(
    val id: Int,
    val text: String,
)

/**
 * Full result for one page. This is what gets serialized into the cache row and drawn by the overlay.
 * [sourceLanguage]/[targetLanguage] are stored for display and for cache validation.
 */
@Serializable
data class PageTranslation(
    val blocks: List<OcrBlock>,
    val translations: List<TranslatedBlock>,
    val sourceLanguage: String,
    val targetLanguage: String,
    val modelSignature: String,
    val providerSignature: String,
    @SerialName("createdAtMs") val createdAtMs: Long,
)

/**
 * Cache identity of one translated page, mirroring iOS `MangaTranslationPageKey`.
 *
 * Every geometric/input dimension that can change the pixel coordinates or the recognition result is
 * part of the key: a different split mode, rotation, border crop, model set or provider must never
 * reuse another variant's boxes. [instanceKey] isolates Komga instances from Local Mode.
 */
data class PageTranslationKey(
    val instanceKey: String,
    /** Komga string book id (dtoId), never the in-process Int stable id. */
    val bookId: String,
    val pageNumber: Int,
    /** "single" / "half:0" / "half:1" — half-split cells have their own coordinates and boxes. */
    val splitMode: String = SPLIT_SINGLE,
    val rotationDegrees: Int = 0,
    val borderCrop: String = "disabled",
    val modelSignature: String,
    val providerSignature: String,
) {
    /** Stable, collision-resistant cache key; a dot-delimited signature is enough for a primary key. */
    fun cacheKey(): String = listOf(
        instanceKey, bookId, pageNumber.toString(), splitMode,
        rotationDegrees.toString(), borderCrop, modelSignature, providerSignature,
    ).joinToString("|")

    companion object {
        const val SPLIT_SINGLE = "single"
        fun half(side: Int): String = "half:$side"
    }
}

/**
 * Composite signature of the two local models; changing either invalidates every cached page.
 *
 * The trailing token is the INFERENCE-CODE version, not the model version: it must be bumped whenever
 * a code change alters recognition results (preprocessing, coordinate space, post-processing, decode).
 * v2 = detector boxes are clamped in original-page space (the 640-space clamp bug returned 0 regions
 * and cached empty pages, which must not be served once the bug is fixed).
 * v3 = detector outputs are unwrapped from their nested [1,300]/[1,300,4] arrays (flat-array casts
 * returned null and, again, cached empty pages under the v2 signature).
 * v4 = OCR decoder rewritten for the real mocr_2025 contract (integer input_ids, no embeddings/mask);
 * the previous embeddings-based decode crashed before producing any text.
 */
fun modelSignature(detectorSha256: String, recognizerSha256: String): String =
    listOf(detectorSha256, recognizerSha256, "android-4").joinToString(":")

/** Complete translation-affecting provider identity. API keys are deliberately never signed. */
fun providerSignature(
    providerId: String,
    model: String,
    sourceLanguage: String,
    targetLanguage: String,
    baseUrl: String = "",
    format: String = "",
    contextSignature: String = "",
    customPrompt: String = "",
    enableThinking: Boolean? = false,
    thinkingLength: String = ThinkingLength.DEFAULT.prefValue,
    thinkingCapability: ModelThinkingCapability = ModelThinkingCapability(),
): String = listOf(
    providerId,
    model,
    baseUrl.trim().trimEnd('/'),
    format,
    sourceLanguage,
    targetLanguage,
    contextSignature,
    "provider-v2",
    customPrompt.trim(),
    enableThinking?.toString().orEmpty(),
    thinkingLength,
    thinkingCapability.reasoning?.toString().orEmpty(),
    thinkingCapability.efforts.joinToString(","),
).joinToString("|")

/** Resolve the exact signature used by both the reader key and the translation service. */
fun TranslationProvider?.cacheSignature(
    sourceLanguage: String,
    targetLanguage: String,
    metadataLines: List<String> = emptyList(),
): String = providerSignature(
    providerId = this?.id ?: "none",
    model = this?.model ?: "none",
    sourceLanguage = sourceLanguage,
    targetLanguage = targetLanguage,
    baseUrl = this?.baseUrl ?: "none",
    format = this?.format?.name ?: "none",
    contextSignature = metadataLines.joinToString("\n"),
    customPrompt = this?.promptOverride.orEmpty(),
    enableThinking = this?.enableThinking,
    thinkingLength = this?.thinkingLength ?: "none",
    thinkingCapability = this?.thinkingCapability ?: ModelThinkingCapability(),
)
