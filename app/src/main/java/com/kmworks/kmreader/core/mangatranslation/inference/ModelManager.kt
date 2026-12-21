package com.kmworks.kmreader.core.mangatranslation.inference

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.ModelDownloadException
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.localizedFailureMessage
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.model.ModelFile
import com.kmworks.kmreader.core.mangatranslation.model.ModelStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Verified, rebuildable model storage with process-death-safe WorkManager downloads. */
@Singleton
class ModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: TranslationSettingsStore,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()
    private val workManager get() = WorkManager.getInstance(context)
    private val downloadMutex = Mutex()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    private val _status = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())
    val status: StateFlow<Map<String, ModelStatus>> = _status.asStateFlow()
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val root: File
        get() = File(context.noBackupFilesDir, "manga-models").apply { mkdirs() }

    fun modelDir(info: MangaModelInfo): File = File(root, info.id)
    private fun downloadMarker(info: MangaModelInfo): File = File(modelDir(info), ".download")

    /** Normal runtime checks use exact size; download/retry performs the full streaming SHA-256. */
    fun verifiedFile(info: MangaModelInfo, file: ModelFile): File? {
        val target = File(modelDir(info), file.fileName)
        if (!target.exists()) return null
        if (target.length() != file.bytes) {
            AppLog.w(
                APP_TAG,
                "model size mismatch: ${info.id}/${file.fileName} " +
                    "length=${target.length()} expected=${file.bytes}",
            )
            return null
        }
        return target
    }

    fun verifiedFileNamed(info: MangaModelInfo, fileName: String): File? {
        val declared = info.files.firstOrNull { it.fileName == fileName } ?: return null
        return verifiedFile(info, declared)
    }

    fun isReady(info: MangaModelInfo): Boolean = info.files.all { verifiedFile(info, it) != null }

    /** The marker preserves Downloading across process death while WorkManager owns the retry. */
    fun refreshStatus() {
        val previous = _status.value
        _status.value = BuiltInModels.all.associate { info ->
            info.id to when {
                isReady(info) -> ModelStatus.Ready
                downloadMarker(info).exists() || previous[info.id] == ModelStatus.Downloading ->
                    ModelStatus.Downloading
                previous[info.id] == ModelStatus.Failed -> ModelStatus.Failed
                else -> ModelStatus.NotDownloaded
            }
        }
    }

    /** Enqueue one unique job per package; KEEP deduplicates repeated taps and process restarts. */
    fun enqueueDownload(info: MangaModelInfo) {
        cancelledIds.remove(info.id)
        clearError()
        if (isReady(info)) {
            _status.value += info.id to ModelStatus.Ready
            return
        }
        downloadMarker(info).apply { parentFile?.mkdirs() }.createNewFile()
        _status.value += info.id to ModelStatus.Downloading
        _progress.value += info.id to 0f
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_MODEL_ID to info.id))
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            ModelDownloadWorker.workName(info.id),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Called by the worker. Existing files are hash-verified once, then skipped on later retries. */
    suspend fun download(info: MangaModelInfo): File = downloadMutex.withLock {
        withContext(Dispatchers.IO) {
            checkNotCancelled(info)
            val directory = modelDir(info).apply { mkdirs() }
            downloadMarker(info).createNewFile()
            _status.value += info.id to ModelStatus.Downloading
            _progress.value += info.id to 0f
            val totalBytes = info.files.sumOf { it.bytes }.coerceAtLeast(1L)
            var completedBytes = 0L

            checkNotCancelled(info)
            info.files.forEach { file ->
                val target = File(directory, file.fileName)
                if (target.isFile && ModelIntegrity.verify(target, file.sha256, file.bytes) == null) {
                    completedBytes += file.bytes
                    updateProgress(info.id, completedBytes, totalBytes)
                    return@forEach
                }

                val temporary = File(directory, "${file.fileName}.tmp")
                if (temporary.exists()) temporary.delete()
                val request = Request.Builder().url(file.url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw ModelDownloadException(
                            R.string.manga_translation_error_download_http,
                            listOf(response.code, file.fileName),
                        )
                    }
                    val body = response.body
                    var downloaded = 0L
                    body.byteStream().use { input ->
                        temporary.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                updateProgress(info.id, completedBytes + downloaded, totalBytes)
                            }
                        }
                    }
                }
                checkNotCancelled(info)
                val integrityError = ModelIntegrity.verify(temporary, file.sha256, file.bytes)
                if (integrityError != null) {
                    val actualBytes = temporary.length()
                    AppLog.e(
                        APP_TAG,
                        "integrity failed for ${file.fileName}: $integrityError ($actualBytes bytes)",
                    )
                    temporary.delete()
                    throw when (integrityError) {
                        ModelIntegrityError.SIZE_MISMATCH -> ModelDownloadException(
                            R.string.manga_translation_error_model_size_mismatch,
                            listOf(file.fileName, file.bytes, actualBytes),
                        )
                        ModelIntegrityError.CHECKSUM_MISMATCH -> ModelDownloadException(
                            R.string.manga_translation_error_model_checksum_mismatch,
                            listOf(file.fileName),
                        )
                    }
                }
                if (target.exists() && !target.delete()) {
                    throw ModelDownloadException(
                        R.string.manga_translation_error_write_model_file,
                        listOf(file.fileName),
                    )
                }
                if (!temporary.renameTo(target)) {
                    temporary.delete()
                    throw ModelDownloadException(
                        R.string.manga_translation_error_write_model_file,
                        listOf(file.fileName),
                    )
                }
                AppLog.i(APP_TAG, "downloaded ${info.id}/${file.fileName} (${target.length()} bytes)")
                completedBytes += file.bytes
                updateProgress(info.id, completedBytes, totalBytes)
            }
            checkNotCancelled(info)
            downloadMarker(info).delete()
            _status.value += info.id to ModelStatus.Ready
            _progress.value += info.id to 1f
            clearError()
            AppLog.i(APP_TAG, "model ready: ${info.id}")
            // Preserve the existing Download & Use behavior even when the UI process was recreated.
            runCatching { selectDownloaded(info) }.onFailure {
                AppLog.w(APP_TAG, "downloaded model could not be auto-selected: ${it.message}")
            }
            directory
        }
    }

    fun markRetry(info: MangaModelInfo) {
        _status.value += info.id to ModelStatus.Downloading
        clearError()
    }

    fun markFailed(info: MangaModelInfo, error: Throwable) {
        downloadMarker(info).delete()
        _status.value += info.id to ModelStatus.Failed
        _error.value = context.localizedFailureMessage(error, R.string.manga_translation_model_failed)
    }

    fun clearError() {
        _error.value = null
    }

    fun delete(info: MangaModelInfo) {
        cancelledIds += info.id
        workManager.cancelUniqueWork(ModelDownloadWorker.workName(info.id))
        modelDir(info).deleteRecursively()
        _status.value += info.id to ModelStatus.NotDownloaded
        _progress.value -= info.id
        clearError()
    }

    private suspend fun selectDownloaded(info: MangaModelInfo) {
        val current = settings.currentPreferences()
        if (info.role == "detector") {
            settings.setModels(info.id, current.recognizerModelId)
        } else {
            settings.setModels(current.detectorModelId, info.id)
        }
    }

    private fun updateProgress(modelId: String, completedBytes: Long, totalBytes: Long) {
        _progress.value += modelId to (completedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    }

    private fun checkNotCancelled(info: MangaModelInfo) {
        if (info.id in cancelledIds) {
            modelDir(info).deleteRecursively()
            throw CancellationException("Model download cancelled")
        }
    }

    companion object {
        const val APP_TAG = "MTModelManager"
    }
}
