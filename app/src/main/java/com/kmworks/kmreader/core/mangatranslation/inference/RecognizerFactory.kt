package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Selects the on-device OCR engine for the currently chosen recognition model (multi-engine support).
 * manga-ocr (TFLite) is the default; Kemolate (ONNX) covers ja/ko/zh/en. Kept behind the shared
 * [TextRecognizer] interface so the pipeline is engine-agnostic.
 */
@Singleton
class RecognizerFactory @Inject constructor(
    private val tflite: Provider<TfliteTextRecognizer>,
    private val kemolate: Provider<OnnxKemolateRecognizer>,
    private val settings: TranslationSettingsStore,
    private val modelManager: ModelManager,
) {
    /** Resolve only a downloaded, explicitly selected (or legacy fallback) recognizer package. */
    suspend fun forCurrentModel(): TextRecognizer {
        val selectedId = settings.currentPreferences().recognizerModelId
        val model = MangaModelLibrary.selectedModel(selectedId, "recognizer", modelManager::isReady)
            ?: error("识别模型尚未下载")
        return if (model.id == BuiltInModels.KEMOLATE_ID) kemolate.get() else tflite.get()
    }
}
