package com.kmworks.kmreader.core.mangatranslation.inference

import android.content.Context
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.mangatranslation.ModelDownloadException
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.model.ModelFile
import com.kmworks.kmreader.core.mangatranslation.model.ModelStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads, verifies and locates local OCR models.
 *
 * Mirrors iOS `MangaModelManager` + `MangaModelDownloader`: files live under noBackupFilesDir (rebuildable
 * derived data, excluded from backup), each is verified by sha256 + size before it is marked ready,
 * and a failed/partial download is written to a `.tmp` file that is discarded on the next attempt.
 */
@Singleton
class ModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val _status = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())
    val status: StateFlow<Map<String, ModelStatus>> = _status.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val root: File
        get() = File(context.noBackupFilesDir, "manga-models").apply { mkdirs() }

    /** Directory holding the model's files, or null when not downloaded. */
    fun modelDir(info: MangaModelInfo): File = File(root, info.id)

    /**
     * Returns the model file if present with the exact expected size.
     *
     * The full sha256 is verified once at download time ([download]); re-hashing a ~170 MB file on
     * every status refresh would blow the heap, so subsequent checks use the (equally tamper-evident
     * for our purposes) exact byte length. A corrupted same-size file is vanishingly unlikely and would
     * fail at session creation anyway, where we surface an error rather than crash.
     */
    fun verifiedFile(info: MangaModelInfo, file: ModelFile): File? {
        val target = File(modelDir(info), file.fileName)
        // Not downloaded is a normal state, not a warning. Only an existing file with the wrong size
        // indicates a partial/corrupt installation worth surfacing in the field log.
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

    fun isReady(info: MangaModelInfo): Boolean = info.files.all { verifiedFile(info, it) != null }

    /**
     * Locate a verified file of [info] by name, keeping the declared size/sha256 from the catalog.
     * Used by runtimes that need concrete file paths (LiteRT / ORT) without inventing placeholder
     * [ModelFile] values.
     */
    fun verifiedFileNamed(info: MangaModelInfo, fileName: String): File? {
        val declared = info.files.firstOrNull { it.fileName == fileName } ?: return null
        return verifiedFile(info, declared)
    }

    /** Refresh the Ready/NotDownloaded status of every built-in model (fast: exact-size check). */
    fun refreshStatus() {
        _status.value = BuiltInModels.all.associate { info ->
            info.id to if (isReady(info)) ModelStatus.Ready else ModelStatus.NotDownloaded
        }
    }

    /**
     * Download and verify every file of [info]. Safe to re-call: verified files are skipped.
     * Returns the directory on success; throws [IOException] with a readable reason on failure.
     */
    suspend fun download(info: MangaModelInfo): File = withContext(Dispatchers.IO) {
        _status.value = _status.value + (info.id to ModelStatus.Downloading)
        val dir = modelDir(info).apply { mkdirs() }
        try {
            info.files.forEach { file ->
                val target = File(dir, file.fileName)
                val existing = if (target.exists()) target.readBytes() else null
                if (existing != null && ModelIntegrity.verify(existing, file.sha256, file.bytes) == null) {
                    return@forEach // already downloaded and valid
                }

                val tmp = File(dir, "${file.fileName}.tmp")
                val request = Request.Builder().url(file.url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw ModelDownloadException(
                            R.string.manga_translation_error_download_http,
                            listOf(response.code, file.fileName),
                        )
                    }
                    val body = response.body
                    val total = body.contentLength()
                    val buffer = ByteArray(64 * 1024)
                    val output = tmp.outputStream()
                    var downloaded = 0L
                    body.byteStream().use { input ->
                        output.use { out ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    _progress.value = _progress.value + (file.fileName to (downloaded.toFloat() / total))
                                }
                            }
                        }
                    }
                }
                val bytes = tmp.readBytes()
                val error = ModelIntegrity.verify(bytes, file.sha256, file.bytes)
                if (error != null) {
                    AppLog.e(APP_TAG, "integrity failed for ${file.fileName}: $error (downloaded=${bytes.size})")
                    tmp.delete()
                    throw when (error) {
                        ModelIntegrityError.SIZE_MISMATCH -> ModelDownloadException(
                            R.string.manga_translation_error_model_size_mismatch,
                            listOf(file.fileName, file.bytes, bytes.size.toLong()),
                        )
                        ModelIntegrityError.CHECKSUM_MISMATCH -> ModelDownloadException(
                            R.string.manga_translation_error_model_checksum_mismatch,
                            listOf(file.fileName),
                        )
                    }
                }
                // renameTo onto an existing file fails on some devices/filesystems; remove the stale
                // target first so a re-download after a previous attempt always lands.
                if (target.exists() && !target.delete()) {
                    AppLog.w(APP_TAG, "could not delete stale target before rename: ${target.absolutePath}")
                }
                if (!tmp.renameTo(target)) {
                    AppLog.e(APP_TAG, "renameTo failed: ${tmp.absolutePath} -> ${target.absolutePath}")
                    tmp.delete()
                    throw ModelDownloadException(
                        R.string.manga_translation_error_write_model_file,
                        listOf(file.fileName),
                    )
                }
                AppLog.i(APP_TAG, "downloaded ${info.id}/${file.fileName} (${bytes.size} bytes)")
            }
            AppLog.i(APP_TAG, "model ready: ${info.id}")
            _status.value = _status.value + (info.id to ModelStatus.Ready)
            dir
        } catch (e: IOException) {
            _status.value = _status.value + (info.id to ModelStatus.Failed)
            throw e
        }
    }

    fun delete(info: MangaModelInfo) {
        modelDir(info).deleteRecursively()
        _status.value = _status.value + (info.id to ModelStatus.NotDownloaded)
    }

    companion object {
        const val APP_TAG = "MTModelManager"
    }
}
