package com.kmworks.kmreader.core.mangatranslation.inference

import android.graphics.Bitmap
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.MangaTranslationException
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One detector runtime backed by a native session. The [DetectorFactory] owns its lifecycle;
 * callers must not close it themselves.
 */
interface TextDetector : AutoCloseable {
    suspend fun detect(bitmap: Bitmap, baseThreshold: Float = 0.35f): List<DetectedRegion>
}

/**
 * Selects and owns the single active detector runtime, releasing the previous large native
 * session on a model switch.
 *
 * Pages are translated concurrently, so handing out a new [OnnxTextDetector] per page used to
 * open one OrtSession per in-flight page (two sessions for a double-page spread). Reusing one
 * detector keeps native memory bounded and lets the detector's own lock serialize inference.
 */
@Singleton
class DetectorFactory @Inject constructor(
    private val settings: TranslationSettingsStore,
    private val modelManager: ModelManager,
) {
    private val lifecycleMutex = Mutex()
    private var activeSignature: String? = null
    private var activeDetector: TextDetector? = null

    suspend fun forCurrentModel(): TextDetector = lifecycleMutex.withLock {
        val selectedId = settings.currentPreferences().detectorModelId
        val model = MangaModelLibrary.selectedModel(selectedId, "detector", modelManager::isReady)
        if (model == null) {
            closeActive()
            throw MangaTranslationException(R.string.manga_translation_error_detector_not_downloaded)
        }
        val signature = model.id + ":" + model.engine +
            ":" + model.files.joinToString(",") { it.sha256 }
        activeDetector?.takeIf { activeSignature == signature }?.let { return@withLock it }

        closeActive()
        val created = when (model.engine) {
            MangaModelEngine.RtDetrV2 -> {
                val file = modelManager.verifiedFile(model, model.files.first())
                    ?: throw MangaTranslationException(R.string.manga_translation_error_detector_not_downloaded)
                OnnxTextDetector(file.absolutePath)
            }
            MangaModelEngine.KoharuRfDetrSeg -> {
                val file = modelManager.verifiedFile(model, model.files.first())
                    ?: throw MangaTranslationException(R.string.manga_translation_error_detector_not_downloaded)
                OnnxKoharuDetector(file.absolutePath)
            }
            else -> throw MangaTranslationException(
                R.string.manga_translation_error_unsupported_detector_engine,
                listOf(model.engine),
            )
        }
        activeDetector = created
        activeSignature = signature
        created
    }

    private fun closeActive() {
        runCatching { activeDetector?.close() }
        activeDetector = null
        activeSignature = null
    }
}
