package com.kmworks.kmreader.core.mangatranslation.inference

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.ModelDownloadException
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Hilt entry point because this app's WorkManager factory is not Hilt-aware. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ModelDownloadEntryPoint {
    fun modelManager(): ModelManager
}

/** Resumes verified package downloads after UI closure or process recreation. */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: return Result.failure()
        val info = BuiltInModels.byId(modelId) ?: return Result.failure()
        val manager = EntryPointAccessors.fromApplication(
            applicationContext,
            ModelDownloadEntryPoint::class.java,
        ).modelManager()
        return try {
            manager.download(info)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (ModelDownloadRetryPolicy.shouldRetry(error, runAttemptCount)) {
                AppLog.w(ModelManager.APP_TAG, "model download retry ${runAttemptCount + 1}: ${error.message}")
                manager.markRetry(info)
                Result.retry()
            } else {
                AppLog.e(ModelManager.APP_TAG, "model download failed: ${error.message}", error)
                manager.markFailed(info, error)
                Result.failure()
            }
        }
    }

    companion object {
        const val KEY_MODEL_ID = "modelId"
        const val MAX_RETRIES = 3
        fun workName(modelId: String): String = "manga-model-$modelId"
    }
}

/** Pure retry decision so JVM tests can pin network vs deterministic failure behavior. */
internal object ModelDownloadRetryPolicy {
    fun shouldRetry(error: Throwable, runAttemptCount: Int): Boolean =
        runAttemptCount < ModelDownloadWorker.MAX_RETRIES && isRetryable(error)

    private fun isRetryable(error: Throwable): Boolean = when (error) {
        is ModelDownloadException -> {
            if (error.messageRes != R.string.manga_translation_error_download_http) {
                false
            } else {
                val code = error.messageArgs.firstOrNull() as? Int
                code == null || code >= 500
            }
        }
        is IOException -> true
        else -> false
    }
}
