package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.MangaTranslationException
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.inference.hayai.OnnxHayaiRecognizer
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** Selects and owns the single active OCR engine, releasing the previous large runtime on a switch. */
@Singleton
class RecognizerFactory @Inject constructor(
    private val tflite: Provider<TfliteTextRecognizer>,
    private val kemolate: Provider<OnnxKemolateRecognizer>,
    private val hayai: Provider<OnnxHayaiRecognizer>,
    private val settings: TranslationSettingsStore,
    private val modelManager: ModelManager,
) {
    private val lifecycleMutex = Mutex()
    private var activeSignature: String? = null
    private var activeRecognizer: TextRecognizer? = null

    suspend fun forCurrentModel(): TextRecognizer = lifecycleMutex.withLock {
        val selectedId = settings.currentPreferences().recognizerModelId
        val model = MangaModelLibrary.selectedModel(selectedId, "recognizer", modelManager::isReady)
        if (model == null) {
            activeRecognizer?.close()
            activeRecognizer = null
            activeSignature = null
            throw MangaTranslationException(R.string.manga_translation_error_recognizer_not_downloaded)
        }
        val signature = model.id + ":" + model.files.joinToString(",") { it.sha256 }
        activeRecognizer?.takeIf { activeSignature == signature }?.let { return@withLock it }

        activeRecognizer?.close()
        val created = when (model.engine) {
            MangaModelEngine.MangaOcrTransformer -> tflite.get()
            MangaModelEngine.KemolateOcr -> kemolate.get()
            MangaModelEngine.HayaiOcr -> hayai.get()
            else -> throw MangaTranslationException(
                R.string.manga_translation_error_unsupported_recognizer_engine,
                listOf(model.engine),
            )
        }
        activeRecognizer = created
        activeSignature = signature
        created
    }
}
