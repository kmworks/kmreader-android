package com.kmworks.kmreader.core.mangatranslation.network

import android.content.Context
import com.kmworks.kmreader.core.mangatranslation.model.ModelThinkingCapability
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Public models.dev directory lookup, ported from jedzqer's ModelsDevDirectory. The directory is
 * cached for 24 hours; provider credentials and API keys are never sent to models.dev.
 */
@Singleton
class ModelsDevDirectory @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.cacheDir, "models-dev.json")
    private val client = OkHttpClient()
    private val lock = Mutex()

    suspend fun lookup(endpoint: String, model: String): ModelThinkingCapability? =
        withContext(Dispatchers.IO) {
            if (endpoint.isBlank() || model.isBlank()) return@withContext null
            lock.withLock {
                val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() <= MAX_AGE_MS
                if (fresh) return@withLock runCatching { parse(file.readText(), endpoint, model) }.getOrNull()

                val temp = File.createTempFile("models-dev-", ".tmp", file.parentFile)
                try {
                    client.newCall(Request.Builder().url(DIRECTORY_URL).build()).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("models.dev HTTP ${response.code}")
                        temp.outputStream().use { output -> response.body.byteStream().copyTo(output) }
                    }
                    val match = parse(temp.readText(), endpoint, model)
                    if (file.exists()) file.delete()
                    if (!temp.renameTo(file)) temp.copyTo(file, overwrite = true)
                    match
                } catch (_: Exception) {
                    // A stale directory is more useful than no metadata when the network is unavailable.
                    if (file.exists()) runCatching { parse(file.readText(), endpoint, model) }.getOrNull() else null
                } finally {
                    temp.delete()
                }
            }
        }

    companion object {
        private const val DIRECTORY_URL = "https://models.dev/api.json"
        private const val MAX_AGE_MS = 86_400_000L
        private val json = Json { ignoreUnknownKeys = true }
        private val officialHosts = mapOf(
            "openai" to "api.openai.com",
            "google" to "generativelanguage.googleapis.com",
            "anthropic" to "api.anthropic.com",
            "deepseek" to "api.deepseek.com",
            "openrouter" to "openrouter.ai",
        )

        /** Pure/JVM-testable parser: prefer exact API-host matches, then a unique model-id match. */
        internal fun parse(source: String, endpoint: String, model: String): ModelThinkingCapability? {
            val host = runCatching { URI(endpoint).host }.getOrNull() ?: return null
            val exact = mutableSetOf<ModelThinkingCapability>()
            val other = mutableSetOf<ModelThinkingCapability>()
            val providers = json.parseToJsonElement(source) as? JsonObject ?: return null
            for ((providerId, providerElement) in providers) {
                val provider = providerElement as? JsonObject ?: continue
                var apiHost = officialHosts[providerId]
                provider["api"]?.let { api ->
                    apiHost = runCatching { URI(api.jsonPrimitive.content).host }.getOrNull() ?: apiHost
                }
                val models = provider["models"] as? JsonObject ?: continue
                val modelObject = models[model] as? JsonObject ?: continue
                val capability = readModel(modelObject)
                if (host.equals(apiHost, ignoreCase = true)) exact += capability else other += capability
            }
            return (exact.ifEmpty { other }).singleOrNull()
        }

        private fun readModel(model: JsonObject): ModelThinkingCapability {
            val reasoning = model["reasoning"]?.jsonPrimitive?.booleanOrNull
            val options = model["reasoning_options"] as? kotlinx.serialization.json.JsonArray
            val efforts = options.orEmpty().mapNotNull { optionElement ->
                val option = optionElement as? JsonObject ?: return@mapNotNull null
                val type = option["type"]?.jsonPrimitive?.contentOrNull
                if (type != "effort") return@mapNotNull null
                option["values"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
            }.flatten().distinct()
            return ModelThinkingCapability(reasoning = reasoning, efforts = efforts)
        }
    }
}
