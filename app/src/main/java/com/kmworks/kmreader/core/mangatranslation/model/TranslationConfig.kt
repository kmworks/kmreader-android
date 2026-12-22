package com.kmworks.kmreader.core.mangatranslation.model

import kotlinx.serialization.Serializable

/** BYOK wire format. Chat Completions mirrors iOS; Responses and Gemini are Android extensions. */
enum class ApiFormat { OpenAICompatible, OpenAIResponses, Gemini }

/**
 * A user-configured translation endpoint (BYOK). The API key is stored locally and, critically, is
 * never included in a cache key or sent anywhere except the configured endpoint.
 */
@Serializable
data class TranslationProvider(
    val id: String,
    val displayName: String,
    val format: ApiFormat,
    val baseUrl: String,
    val apiKey: String,
    /** Translation model id, e.g. gpt-4o-mini. */
    val model: String,
    /** Optional system prompt override; blank uses the built-in manga prompt. */
    val promptOverride: String = "",
    /**
     * Reasoning-model thinking switch for THIS provider/model (null = server default, false = off).
     * Per-provider because thinking support differs per model; off by default for bubble translation.
     */
    val enableThinking: Boolean? = false,
    /** Reasoning depth when enabled (ThinkingLength.prefValue), offered per the model's capability. */
    val thinkingLength: String = ThinkingLength.DEFAULT.prefValue,
    /** models.dev metadata for this exact provider/model; unknown fields remain null/empty. */
    val thinkingCapability: ModelThinkingCapability = ModelThinkingCapability(),
)

/** Persisted reasoning metadata obtained from models.dev, not inferred from the model name. */
@Serializable
data class ModelThinkingCapability(
    val reasoning: Boolean? = null,
    val efforts: List<String> = emptyList(),
)

/** The complete per-instance translation configuration. */
@Serializable
data class TranslationPreferences(
    val enabled: Boolean = false,
    /** Default true preserves the pre-split enabled/auto behavior for existing installs. */
    val autoTranslate: Boolean = true,
    val providerId: String? = null,
    val detectorModelId: String? = null,
    val recognizerModelId: String? = null,
    val sourceLanguage: String = "ja",
    val targetLanguage: String = "zh-CN",
    /** Include series title/author/genres in the prompt (mirrors iOS includeMetadata). */
    val includeMetadata: Boolean = false,
    /** Per-book automatic/feature overrides, keyed by Komga DTO id within this instance. */
    val bookTranslationOverrides: Map<String, Boolean> = emptyMap(),
)

/** One file of a downloadable model, pinned by exact revision URL + sha256. */
@Serializable
data class ModelFile(
    val fileName: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
)

/** A downloadable local model, mirroring one entry of `models.kmworks.date/v1/catalog.json`. */
@Serializable
data class MangaModelInfo(
    val id: String,
    val name: String,
    val version: Int,
    val license: String,
    /** "detection" or "ocr". */
    val capability: String,
    /** "detector" or "recognizer". */
    val role: String,
    /** Selects the runtime adapter; model ids are storage identities, never engine switches. */
    val engine: MangaModelEngine,
    val engineVersion: Int = 1,
    /** OCR language tags shown in the model library; empty for language-independent detectors. */
    val languageCodes: List<String> = emptyList(),
    val comment: String? = null,
    /** Files to download. A detector has one; a recognizer has encoder + decoder + vocab (+ embeddings). */
    val files: List<ModelFile>,
)


/** Runtime status of one downloaded model, used by the settings UI. */
enum class ModelStatus { NotDownloaded, Downloading, Ready, Failed }
