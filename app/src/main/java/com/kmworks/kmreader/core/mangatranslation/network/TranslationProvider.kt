package com.kmworks.kmreader.core.mangatranslation.network

import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.model.ApiFormat
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import com.kmworks.kmreader.core.mangatranslation.model.TranslatedBlock
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Failure with a user-readable reason; never leaks the API key. */
class TranslationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * BYOK text translation provider. Sends ONLY the recognized plain-text segments — never a page image —
 * matching the iOS privacy contract. Supports the same three wire formats as the iOS app.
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

    /**
     * Translate [segments] with [provider]. Returns one [TranslatedBlock] per input id.
     * Throws [TranslationException] on HTTP/network errors; ID validation is done by [TranslationResponseParser].
     */
    fun translate(
        provider: TranslationProvider,
        segments: List<Pair<Int, String>>,
        systemPrompt: String,
        enableThinking: Boolean? = false,
        thinkingLength: ThinkingLength = ThinkingLength.DEFAULT,
    ): List<TranslatedBlock> {
        if (segments.isEmpty()) return emptyList()
        val body = when (provider.format) {
            ApiFormat.OpenAICompatible -> buildChatBody(provider.model, systemPrompt, segments, enableThinking, thinkingLength)
            ApiFormat.OpenAIResponses -> buildResponsesBody(provider.model, systemPrompt, segments, enableThinking, thinkingLength)
            ApiFormat.Gemini -> buildGeminiBody(provider.model, systemPrompt, segments, enableThinking, thinkingLength)
        }
        val endpoint = buildEndpoint(provider)
        AppLog.i(
            "MTTranslate",
            "translate POST ${endpoint.replace(Regex("key=[^&]+"), "key=***")} " +
                "(format=${provider.format}, model=${provider.model}, segments=${segments.size})",
        )
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${provider.apiKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/json")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw TranslationException("网络请求失败：${e.message ?: "未知错误"}", e)
        }
        response.use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) {
                // Truncate the body so an upstream HTML error page cannot flood the UI.
                throw TranslationException("HTTP ${resp.code}: ${text.take(200)}")
            }
            val content = extractMessageContent(provider.format, text)
                ?: throw TranslationException("响应缺少译文内容")
            return when (val parsed = TranslationResponseParser.parse(content, segments.map { it.first }.toSet())) {
                is ParseResult.Success -> parsed.blocks
                is ParseResult.Failure -> throw TranslationException(parsed.reason)
            }
        }
    }

    private fun buildEndpoint(provider: TranslationProvider): String {
        val base = provider.baseUrl.trimEnd('/')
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
                "$base/v1beta/models/$model:generateContent?key=${provider.apiKey}"
            }
        }
    }

    /** Endpoint for the models list, mirroring iOS `endpoint("models")` with the same /v1 handling. */
    private fun buildModelsEndpoint(provider: TranslationProvider): String {
        val base = provider.baseUrl.trimEnd('/')
        return when {
            base.endsWith("/models") -> base
            base.endsWith("/v1") -> "$base/models"
            else -> "$base/v1/models"
        }
    }

    /**
     * Fetch the provider's model ids (GET {base}/models), mirroring iOS `MangaProviderModelService`.
     * Also serves as the connectivity test: a successful call proves base URL + API key work.
     * Throws [TranslationException] with a readable reason on failure.
     */
    fun fetchModels(provider: TranslationProvider): List<String> {
        if (provider.apiKey.isBlank()) throw TranslationException("请先填写 API Key")
        val endpoint = buildModelsEndpoint(provider)
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${provider.apiKey}")
            .addHeader("Accept", "application/json")
            .get()
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw TranslationException("网络请求失败：${e.message ?: "未知错误"}", e)
        }
        response.use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) {
                throw TranslationException("HTTP ${resp.code}: ${text.take(200)}")
            }
            return parseModelIds(text)
        }
    }

    /** Parse `{ "data": [ { "id": "..." }, ... ] }`, returning distinct sorted ids. */
    private fun parseModelIds(text: String): List<String> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw TranslationException("响应不是有效的模型列表")
        val data = root["data"] as? kotlinx.serialization.json.JsonArray
            ?: throw TranslationException("响应缺少 data 数组")
        return data.mapNotNull { item ->
            (item as? kotlinx.serialization.json.JsonObject)
                ?.get("id")?.let { it as? kotlinx.serialization.json.JsonPrimitive }
                ?.content?.trim()
        }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    internal fun buildChatBody(
        model: String, system: String, segments: List<Pair<Int, String>>,
        enableThinking: Boolean?, thinkingLength: ThinkingLength,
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
                enableThinking = enableThinking,
                thinkingBudget = if (enableThinking == true) thinkingLength.openAiBudgetTokens() else null,
            ),
        )
    }

    internal fun buildResponsesBody(
        model: String, system: String, segments: List<Pair<Int, String>>,
        enableThinking: Boolean?, thinkingLength: ThinkingLength,
    ): String {
        val payload = MangaTranslationPrompt.userPayload(segments)
        // OpenAI Responses: reasoning.effort "none" disables thinking; tiers map to an effort level.
        val reasoning = when {
            enableThinking == false -> ResponsesReasoning(effort = "none")
            enableThinking == true -> thinkingLength.openAiEffort()?.let { ResponsesReasoning(effort = it) }
            else -> null
        }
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
    ): String {
        val payload = MangaTranslationPrompt.userPayload(segments)
        // Gemini thinkingConfig.thinkingBudget: 0 disables thinking; AUTO maps to -1 (dynamic).
        val thinkingBudget = when {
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
        private val JSON_MEDIA = "application/json".toMediaType()
    }
}

@Serializable
private data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    @SerialName("enable_thinking") val enableThinking: Boolean? = null,
    @SerialName("thinking_budget") val thinkingBudget: Int? = null,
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
