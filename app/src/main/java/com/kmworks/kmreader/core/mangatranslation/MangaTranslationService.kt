package com.kmworks.kmreader.core.mangatranslation

import android.graphics.Bitmap
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.data.TranslationStore
import com.kmworks.kmreader.core.mangatranslation.inference.ModelManager
import com.kmworks.kmreader.core.mangatranslation.inference.OnnxTextDetector
import com.kmworks.kmreader.core.mangatranslation.inference.ReadingOrder
import com.kmworks.kmreader.core.mangatranslation.inference.MangaModelLibrary
import com.kmworks.kmreader.core.mangatranslation.inference.RecognizerFactory
import com.kmworks.kmreader.core.mangatranslation.model.PageTranslation
import com.kmworks.kmreader.core.mangatranslation.model.PageTranslationKey
import com.kmworks.kmreader.core.mangatranslation.model.TranslationPreferences
import com.kmworks.kmreader.core.mangatranslation.network.MangaTranslationPrompt
import com.kmworks.kmreader.core.mangatranslation.network.TranslationProviderClient
import dagger.Lazy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Status of one page's translation, surfaced to the reader overlay. */
sealed interface TranslationState {
    data object Idle : TranslationState
    data object Loading : TranslationState
    data class Ready(val translation: PageTranslation) : TranslationState
    data class Error(val reason: String) : TranslationState
}

/**
 * Coordinates the full pipeline for one page: cache lookup -> detect -> recognize -> translate -> cache.
 *
 * Mirrors iOS `MangaTranslationService`: a per-key generation counter makes a stale in-flight job a
 * no-op once the page (or its settings) changes, so flipping pages fast cannot paint another page's
 * boxes. Detection inference is further serialized by [OnnxTextDetector]'s own mutex to bound memory.
 */
@Singleton
class MangaTranslationService @Inject constructor(
    private val cache: TranslationStore,
    private val settings: TranslationSettingsStore,
    private val modelManager: ModelManager,
    private val providerClient: TranslationProviderClient,
    private val recognizerFactory: RecognizerFactory,
) {
    private val generations = ConcurrentHashMap<String, Long>()
    private val stateFlows = ConcurrentHashMap<String, MutableStateFlow<TranslationState>>()

    private fun mutableStateFlow(key: PageTranslationKey): MutableStateFlow<TranslationState> =
        stateFlows.getOrPut(key.cacheKey()) { MutableStateFlow(TranslationState.Idle) }

    /** State flow for a page key; the reader overlay collects this. */
    fun stateFlow(key: PageTranslationKey): StateFlow<TranslationState> = mutableStateFlow(key)

    /**
     * Ensure a page is translated. Cached pages return instantly; a newer call for the same key
     * cancels the effect of an older one via the generation counter (iOS `ensureTranslationCurrent`).
     */
    suspend fun ensure(
        key: PageTranslationKey,
        sourceLanguage: String? = null,
        targetLanguage: String? = null,
        loadBitmap: suspend () -> Bitmap,
    ): TranslationState = withContext(Dispatchers.IO) {
        val cacheKey = key.cacheKey()
        val flow = mutableStateFlow(key)
        val generation = (generations[cacheKey] ?: 0L) + 1
        generations[cacheKey] = generation

        cache.get(key)?.let { cached ->
            AppLog.i(APP_TAG, "translate page ${key.pageNumber}: cache hit (${cached.blocks.size} blocks)")
            flow.value = TranslationState.Ready(cached)
            return@withContext flow.value
        }

        flow.value = TranslationState.Loading
        try {
            val prefs: TranslationPreferences = settings.currentPreferences()
            val provider = settings.currentProvider()
                ?: error("未配置翻译服务")
            val detectorModel = MangaModelLibrary.selectedModel(
                prefs.detectorModelId, "detector", modelManager::isReady,
            ) ?: error("检测模型尚未下载")
            val detectorFile = modelManager.verifiedFile(detectorModel, detectorModel.files.first())
                ?: error("检测模型尚未下载")

            val bitmap = loadBitmap()
            AppLog.i(APP_TAG, "translate page ${key.pageNumber}: bitmap ${bitmap.width}x${bitmap.height}, detecting…")
            val regions = OnnxTextDetector(detectorFile.absolutePath).use { detector ->
                detector.detect(bitmap)
            }
            val ordered = ReadingOrder.order(regions, rightToLeft = true)
            AppLog.i(APP_TAG, "page ${key.pageNumber}: ${ordered.size} regions, recognizing…")
            val recognizer = recognizerFactory.forCurrentModel()
            val blocks = recognizer.recognizePage(bitmap, ordered)
            AppLog.i(APP_TAG, "page ${key.pageNumber}: recognized ${blocks.size} blocks, translating with ${provider.model}")
            val segments = blocks.map { it.id to it.text }
            // Resolved languages (series metadata included) drive both the prompt and the cache entry.
            val source = sourceLanguage ?: prefs.sourceLanguage
            val target = targetLanguage ?: prefs.targetLanguage
            val prompt = MangaTranslationPrompt.systemPrompt(
                sourceLanguage = source,
                targetLanguage = target,
            )
            val translated = providerClient.translate(
                provider, segments, prompt,
                // Thinking is a per-provider/model setting (support differs per model).
                enableThinking = provider.enableThinking,
                thinkingLength = com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength.fromPref(provider.thinkingLength),
            )
            val result = PageTranslation(
                blocks = blocks,
                translations = translated,
                sourceLanguage = source,
                targetLanguage = target,
                modelSignature = key.modelSignature,
                providerSignature = key.providerSignature,
                createdAtMs = System.currentTimeMillis(),
            )
            cache.put(key, result)
            if (generations[cacheKey] == generation) {
                flow.value = TranslationState.Ready(result)
            }
            flow.value
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(APP_TAG, "translate page ${key.pageNumber} failed: ${e.message}", e)
            if (generations[cacheKey] == generation) {
                flow.value = TranslationState.Error(e.message ?: "翻译失败")
            }
            flow.value
        }
    }

    /** Drop one page's cached translation so the next ensure() re-runs detect/OCR/translate (retranslate). */
    suspend fun invalidate(key: PageTranslationKey) = cache.delete(key)

    companion object {
        private const val APP_TAG = "MTService"
    }
}
