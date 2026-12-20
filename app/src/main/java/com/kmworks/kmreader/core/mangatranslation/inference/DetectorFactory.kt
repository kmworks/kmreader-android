package com.kmworks.kmreader.core.mangatranslation.inference

import android.graphics.Bitmap
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.model.DetectedRegion
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelEngine
import javax.inject.Inject
import javax.inject.Singleton

/** One opened detector session; the caller closes it after a page. */
interface TextDetector : AutoCloseable {
    suspend fun detect(bitmap: Bitmap, baseThreshold: Float = 0.35f): List<DetectedRegion>
}

/** Resolves the selected downloaded detector and creates the matching runtime adapter. */
@Singleton
class DetectorFactory @Inject constructor(
    private val settings: TranslationSettingsStore,
    private val modelManager: ModelManager,
) {
    suspend fun forCurrentModel(): TextDetector {
        val selectedId = settings.currentPreferences().detectorModelId
        val model = MangaModelLibrary.selectedModel(selectedId, "detector", modelManager::isReady)
            ?: error("检测模型尚未下载")
        return when (model.engine) {
            MangaModelEngine.RtDetrV2 -> {
                val file = modelManager.verifiedFile(model, model.files.first())
                    ?: error("检测模型尚未下载")
                OnnxTextDetector(file.absolutePath)
            }
            MangaModelEngine.KoharuRfDetrSeg -> {
                val file = modelManager.verifiedFile(model, model.files.first())
                    ?: error("Koharu 检测模型尚未下载")
                OnnxKoharuDetector(file.absolutePath)
            }
            else -> error("不支持的检测引擎: ${model.engine}")
        }
    }
}
