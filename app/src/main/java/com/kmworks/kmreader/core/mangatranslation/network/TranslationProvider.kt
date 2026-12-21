package com.kmworks.kmreader.core.mangatranslation.network

import androidx.annotation.StringRes
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.LocalizedFailure
import com.kmworks.kmreader.core.mangatranslation.asLocalizedArgument
import com.kmworks.kmreader.core.mangatranslation.model.ApiFormat
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingCapabilityRegistry
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingProviderKey
import com.kmworks.kmreader.core.mangatranslation.model.TranslatedBlock
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import kotlinx.serialization.SerialName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Failure with a user-readable resource reason; never leaks the API key. */
class TranslationException(
    @StringRes override val messageRes: Int,
    override val messageArgs: List<Any?> = emptyList(),
    cause: Throwable? = null,
) : Exception("MangaTranslationError(res=$messageRes, args=$messageArgs)", cause), LocalizedFailure

/**
 * BYOK text translation provider. Sends ONLY the recognized plain-text segments — never a page image —
 * matching the iOS privacy contract. Chat Completions mirrors the iOS custom provider; Responses and
 * Gemini are Android extensions.
 */
@Singleton
class TranslationProviderClient @Inject constructor() {

    // explicitNulls = false so the optional thinking fields are simply omitted when not set,
    // instead of sending "enable_thinking": null to providers that would reject it.
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    /** Bound paid requests across visible pages, prefetch, retries and settings probes. */
    private val requestSlots = Semaphore(CLOUD_TRANSLATION_CONCURRENCY)

    /**
     * Translate [segments] with [provider]. Returns one [TranslatedBlock] per input id.
     * Throws [TranslationException] on HTTP/network errors; ID validation is done by [TranslationResponseParser].
     */
    suspend fun translate(
        provider: TranslationProvider,
        segments: List<Pair<Int, String>>,
        systemPrompt: String,
        enableThinking: Boolean? = false,
        thinkingLength: ThinkingLength = ThinkingLength.DEFAULT,
    ): List<TranslatedBlock> = requestSlots.withPermit {
        withContext(Dispatchers.IO) {
            translateLocked(provider, segments, systemPrompt, enableThinking, thinkingLength)
        }
    }

    private fun translateLocked(
        provider: TranslationProvider,
        segments: List<Pair<Int, String>>,
        systemPrompt: String,
        enableThinking: Boolean?,
        thinkingLength: ThinkingLength,
    ): List<TranslatedBlock> {
        if (segments.isEmpty()) return emptyList()
        val capabilityKey = ThinkingProviderKey(provider.baseUrl.trim(), provider.format, provider.model.trim())
        var rejectedEfforts = ThinkingCapabilityRegistry.capability(capabilityKey).rejectedEfforts
        var body = buildRequestBody(provider, segments, systemPrompt, enableThinking, thinkingLength, rejectedEfforts)
        val endpoint = buildEndpoint(provider)
        AppLog.i(
            "MTTranslate",
            "translate POST ${endpoint.replace(Regex("key=[^&]+"), "key=***")} " +
                "(format=${provider.format}, model=${provider.model}, segments=${segments.size})",
        )
        var retried = false
        while (true) {
            val request = Request.Builder()
                .url(endpoint)
                .authorize(provider)
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json")
                .post(body.toRequestBody(JSON_MEDIA))
                .build()
            val response = try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                throw TranslationException(
                    R.string.manga_translation_error_network,
                    listOf(e.asLocalizedArgument()),
                    e,
                )
            }
            var shouldRetry = false
            response.use { resp ->
                val text = resp.body.string()
                if (!resp.isSuccessful) {
                    val rejected = if (provider.format == ApiFormat.OpenAIResponses && resp.code == 400) {
                        unsupportedReasoningEffort(text)
                    } else {
                        null
                    }
                    if (!retried && rejected != null &&
                        ThinkingCapabilityRegistry.recordRejectedEffort(capabilityKey, rejected)
                    ) {
                        // The provider has told us an actual capability. Remove only that value and
                        // retry once with the server default; never repeat the same invalid request.
                        AppLog.w("MTTranslate", "reasoning effort '$rejected' rejected; retrying without it")
                        rejectedEfforts = ThinkingCapabilityRegistry.capability(capabilityKey).rejectedEfforts
                        shouldRetry = true
                        return@use
                    }
                    // Truncate the body so an upstream HTML error page cannot flood the UI.
                    throw TranslationException(
                        R.string.manga_translation_error_http,
                        listOf(resp.code, text.take(200)),
                    )
                }
                val content = extractMessageContent(provider.format, text)
                    ?: throw TranslationException(R.string.manga_translation_error_missing_content)
                return when (
                    val parsed = TranslationResponseParser.parse(content, segments.map { it.first }.toSet())
                ) {
                    is ParseResult.Success -> parsed.blocks
                    is ParseResult.Failure -> throw TranslationException(parsed.reasonRes)
                }
            }
            if (shouldRetry) {
                retried = true
                body = buildRequestBody(
                    provider, segments, systemPrompt, enableThinking, thinkingLength, rejectedEfforts,
                )
            }
        }
    }

    private fun buildRequestBody(
        provider: TranslationProvider,
        segments: List<Pair<Int, String>>,
        systemPrompt: String,
        enableThinking: Boolean?,
        thinkingLength: ThinkingLength,
        rejectedEfforts: Set<String>,
    ): String {
        val capability = provider.thinkingCapability
        return when (provider.format) {
            ApiFormat.OpenAICompatible -> buildChatBody(
                provider.model,
                systemPrompt,
                segments,
                enableThinking,
                thinkingLength,
                supportedEfforts = capability.efforts.toSet().takeIf { it.isNotEmpty() },
                reasoningSupported = capability.reasoning,
            )
            ApiFormat.OpenAIResponses -> buildResponsesBody(
                provider.model,
                systemPrompt,
                segments,
                enableThinking,
                thinkingLength,
                supportedEfforts = capability.efforts.toSet().takeIf { it.isNotEmpty() },
                rejectedEfforts = rejectedEfforts,
                reasoningSupported = capability.reasoning,
            )
            ApiFormat.Gemini -> buildGeminiBody(
                provider.model, systemPrompt, segments, enableThinking, thinkingLength, capability.reasoning,
            )
        }
    }

    internal fun buildEndpoint(provider: TranslationProvider): String {
        val base = normalizedBase(provider.baseUrl)
        return when (provider.format) {
            ApiFormat.OpenAICompatible -> when {
                base.endsWith("/chat/completions") -> base
                // Users often paste the API root WITH /v1 already; appending another /v1 yields
                // /v1/v1/chat/completions and a 404. Handle all three common base shapes.
                base.endsWith("/v1") -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
            ApiFormat.OpenAIResponses -> when {
                base.endsWith("/responses") -> base
                base.endsWith("/v1") -> "$base/responses"
                else -> "$base/v1/responses"
            }
            ApiFormat.Gemini -> {
                val model = provider.model
                val prefix = if (base.endsWith("/v1beta")) base else "$base/v1beta"
                "$prefix/models/$model:generateContent"
            }
        }
    }

    /** Endpoint for the models list, mirroring iOS `endpoint("models")` with the same /v1 handling. */
    internal fun buildModelsEndpoint(provider: TranslationProvider): String {
        val base = normalizedBase(provider.baseUrl)
        return when {
            base.endsWith("/models") -> base
            base.endsWith("/v1") -> "$base/models"
            base.endsWith("/v1beta") && provider.format == ApiFormat.Gemini -> "$base/models"
            provider.format == ApiFormat.Gemini -> "$base/v1beta/models"
            else -> "$base/v1/models"
        }
    }

    /** HTTP remains supported for explicitly configured LAN/local model gateways. */
    private fun normalizedBase(baseUrl: String): String = baseUrl.trim().trimEnd('/')

    internal fun Request.Builder.authorize(provider: TranslationProvider) = apply {
        if (provider.format == ApiFormat.Gemini) {
            addHeader("x-goog-api-key", provider.apiKey)
        } else {
            addHeader("Authorization", "Bearer ${provider.apiKey}")
        }
    }

    /**
     * Fetch the provider's model ids (GET {base}/models), mirroring iOS `MangaProviderModelService`.
     * Also serves as the connectivity test: a successful call proves base URL + API key work.
     * Throws [TranslationException] with a readable reason on failure.
     */
    fun fetchModels(provider: TranslationProvider): List<String> {
        if (provider.apiKey.isBlank()) {
            throw TranslationException(R.string.manga_translation_error_api_key_required)
        }
        val endpoint = buildModelsEndpoint(provider)
        val request = Request.Builder()
            .url(endpoint)
            .authorize(provider)
            .addHeader("Accept", "application/json")
            .get()
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw TranslationException(
                R.string.manga_translation_error_network,
                listOf(e.asLocalizedArgument()),
                e,
            )
        }
        response.use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) {
                throw TranslationException(
                    R.string.manga_translation_error_http,
                    listOf(resp.code, text.take(200)),
                )
            }
            return parseModelIds(text, provider.format)
        }
    }

    /** Parse OpenAI `data[].id` or Gemini `models[].name`, returning distinct sorted model ids. */
    internal fun parseModelIds(text: String, format: ApiFormat): List<String> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw TranslationException(R.string.manga_translation_error_invalid_model_list)
        val arrayName = if (format == ApiFormat.Gemini) "models" else "data"
        val data = root[arrayName] as? kotlinx.serialization.json.JsonArray
            ?: throw TranslationException(R.string.manga_translation_error_missing_model_data)
        val field = if (format == ApiFormat.Gemini) "name" else "id"
        return data.mapNotNull { item ->
            (item as? kotlinx.serialization.json.JsonObject)
                ?.get(field)?.let { it as? kotlinx.serialization.json.JsonPrimitive }
                ?.content?.trim()?.removePrefix("models/")
        }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    internal fun buildChatBody(
        model: String, system: String, segments: List<Pair<Int, String>>,
        enableThinking: Boolean?, thinkingLength: ThinkingLength,
        supportedEfforts: Set<String>? = null,
        reasoningSupported: Boolean? = null,
    ): String {
        val payload = MangaTranslationPrompt.userPayload(segments)
        return json.encodeToString(
            ChatRequest(
                model = model,
                messages = listOf(
                    ChatMessage("system", system),
                    ChatMessage("user", payload),
                ),
                // Qwen-style switch; a budget is only sent when thinking is explicitly enabled.
                enableThinking = enableThinking.takeIf { reasoningSupported != false },
                thinkingBudget = if (reasoningSupported != false && enableThinking == true) {
                    thinkingLength.openAiBudgetTokens()
                } else {
                    null
                },
                reasoningEffort = if (reasoningSupported != false && enableThinking != false) {
                    thinkingLength.openAiEffort()
                        ?.takeIf { supportedEfforts == null || it in supportedEfforts }
                } else {
                    null
                },
            ),
        )
    }

    internal fun buildResponsesBody(
        model: String, system: String, segments: List<Pair<Int, String>>,
        enableThinking: Boolean?, thinkingLength: ThinkingLength,
        supportedEfforts: Set<String>? = null,
        rejectedEfforts: Set<String> = emptySet(),
        reasoningSupported: Boolean? = null,
    ): String {
        val payload = MangaTranslationPrompt.userPayload(segments)
        // Start with the protocol's "none" disable value. If the real provider rejects it, the
        // registry supplies it in rejectedEfforts and we omit reasoning instead of repeating HTTP 400.
        // The same rule applies to an enabled tier rejected by this particular provider/model.
        val requestedEffort = when {
            reasoningSupported == false -> null
            enableThinking == false -> "none"
            enableThinking == true -> thinkingLength.openAiEffort()
            else -> null
        }
        val reasoning = requestedEffort
            ?.takeIf { (supportedEfforts == null || it in supportedEfforts) && it !in rejectedEfforts }
            ?.let { ResponsesReasoning(effort = it) }
        return json.encodeToString(
            ResponsesRequest(
                model = model,
                instructions = system,
                input = payload,
                reasoning = reasoning,
            ),
        )
    }

    internal fun buildGeminiBody(
        model: String, system: String, segments: List<Pair<Int, String>>,
        enableThinking: Boolean?, thinkingLength: ThinkingLength,
        reasoningSupported: Boolean? = null,
    ): String {
        val payload = MangaTranslationPrompt.userPayload(segments)
        // Gemini thinkingConfig.thinkingBudget: 0 disables thinking; AUTO maps to -1 (dynamic).
        val thinkingBudget = when {
            reasoningSupported == false -> null
            enableThinking == false -> 0
            enableThinking == true -> thinkingLength.geminiThinkingBudget()
            else -> null
        }
        return json.encodeToString(
            GeminiRequest(
                systemInstruction = GeminiContent(listOf(GeminiPart(system))),
                contents = listOf(GeminiContent(listOf(GeminiPart(payload)))),
                generationConfig = thinkingBudget?.let {
                    GeminiGenerationConfig(thinkingConfig = GeminiThinkingConfig(thinkingBudget = it))
                },
            ),
        )
    }

    /** Pull the assistant text out of each wire format's response shape. */
    private fun extractMessageContent(format: ApiFormat, body: String): String? = runCatching {
        when (format) {
            ApiFormat.OpenAICompatible ->
                json.decodeFromString<ChatResponse>(body).choices.firstOrNull()?.message?.content
            ApiFormat.OpenAIResponses ->
                json.decodeFromString<ResponsesResponse>(body).output
                    ?.firstOrNull { it.type == "message" }
                    ?.content?.firstOrNull()?.text
            ApiFormat.Gemini ->
                json.decodeFromString<GeminiResponse>(body).candidates
                    ?.firstOrNull()?.content?.parts?.firstOrNull()?.text
        }
    }.getOrNull()

    companion object {
        private const val CLOUD_TRANSLATION_CONCURRENCY = 2
        private val JSON_MEDIA = "application/json".toMediaType()
        private val unsupportedEffortPattern = Regex(
            "reasoning(?:[._]|\\s+)effort\\s+value\\s+[\"']([^\"']+)[\"']\\s+is\\s+not\\s+supported",
            RegexOption.IGNORE_CASE,
        )

        /** Extract the rejected value from the actual OpenAI-style HTTP 400 error envelope. */
        internal fun unsupportedReasoningEffort(body: String): String? {
            val message = runCatching {
                val root = Json.parseToJsonElement(body).jsonObject
                root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
            }.getOrNull() ?: body
            return unsupportedEffortPattern.find(message)?.groupValues?.get(1)?.lowercase()
        }
    }
}

@Serializable
private data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    @SerialName("enable_thinking") val enableThinking: Boolean? = null,
    @SerialName("thinking_budget") val thinkingBudget: Int? = null,
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
)

@Serializable
private data class ChatMessage(val role: String, val content: String)

@Serializable
private data class ChatResponse(val choices: List<ChatChoice> = emptyList())

@Serializable
private data class ChatChoice(val message: ChatMessage)

@Serializable
private data class ResponsesRequest(
    val model: String,
    val instructions: String,
    val input: String,
    val reasoning: ResponsesReasoning? = null,
)

@Serializable
private data class ResponsesReasoning(val effort: String)

@Serializable
private data class ResponsesResponse(val output: List<ResponsesOutput>? = null)

@Serializable
private data class ResponsesOutput(val type: String? = null, val content: List<ResponsesContent>? = null)

@Serializable
private data class ResponsesContent(val text: String? = null)

@Serializable
private data class GeminiRequest(
    val systemInstruction: GeminiContent,
    val contents: List<GeminiContent>,
    val generationConfig: GeminiGenerationConfig? = null,
)

@Serializable
private data class GeminiGenerationConfig(val thinkingConfig: GeminiThinkingConfig? = null)

@Serializable
private data class GeminiThinkingConfig(val thinkingBudget: Int? = null)

@Serializable
private data class GeminiContent(val parts: List<GeminiPart>)

@Serializable
private data class GeminiPart(val text: String)

@Serializable
private data class GeminiResponse(val candidates: List<GeminiCandidate>? = null)

@Serializable
private data class GeminiCandidate(val content: GeminiContent? = null)
