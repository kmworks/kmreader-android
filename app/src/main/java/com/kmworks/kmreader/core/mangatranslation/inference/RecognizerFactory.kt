package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Selects the on-device OCR engine for the currently chosen recognition model (multi-engine support).
 * manga-ocr (TFLite) is the default; Kemolate (ONNX) covers ja/ko/zh. Kept behind the shared
 * [TextRecognizer] interface so the pipeline is engine-agnostic.
 */
@Singleton
class RecognizerFactory @Inject constructor(
    private val tflite: Provider<TfliteTextRecognizer>,
    private val kemolate: Provider<OnnxKemolateRecognizer>,
    private val settings: TranslationSettingsStore,
) {
    /** The recognizer for the currently selected recognition model id (suspending; reads current prefs). */
    suspend fun forCurrentModel(): TextRecognizer =
        if (settings.currentPreferences().recognizerModelId == BuiltInModels.KEMOLATE_ID) {
            kemolate.get()
        } else {
            tflite.get()
        }
}
