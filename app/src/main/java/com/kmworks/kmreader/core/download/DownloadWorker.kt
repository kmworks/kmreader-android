package com.kmworks.kmreader.core.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import com.kmworks.kmreader.core.data.awaitBody
import com.kmworks.kmreader.core.data.bookThumbnailUrl
import com.kmworks.kmreader.core.epub.EpubManifestDto
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.settings.AppSettingsStore
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Whole-book download Worker. The download kind decides what is fetched:
 * - [DownloadKind.Pages]: one page image per page into downloads/{bookDtoId}/ ({page:000}.{ext}),
 *   page-level concurrency = the download concurrency from the network settings page; existing
 *   pages are skipped (resumable).
 * - [DownloadKind.Pdf] / [DownloadKind.Epub] / [DownloadKind.Archive]: the single book file from
 *   `GET /api/v1/books/{id}/file` into `book.{format}` (streamed to a `.part` file, then renamed).
 * - [DownloadKind.EpubDivina] (iOS `.epubDivina`): first persists the `divina+json` manifest TOC and
 *   `/pages` metadata sidecars, then downloads the original `book.epub` into the same layout.
 *
 * On completion writes meta (title/page count/kind/format) for the downloaded list, integrity
 * checks and the offline readers.
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val bookId = inputData.getString(KEY_BOOK_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: bookId
        val pageCount = inputData.getInt(KEY_PAGE_COUNT, 0)
        val kind = DownloadKind.fromMeta(inputData.getString(KEY_KIND))
        val format = inputData.getString(KEY_FORMAT).orEmpty().ifBlank { defaultFormat(kind) }
        if (kind == DownloadKind.Pages && pageCount <= 0) return Result.failure()
        val concurrency = inputData
            .getInt(KEY_CONCURRENCY, AppSettingsStore.DEFAULT_DOWNLOAD_CONCURRENCY)
            .coerceIn(1, 8)
        val cacheNamespace = inputData.getString(KEY_CACHE_NAMESPACE).orEmpty()
        // WorkRequests enqueued by older versions have no owner: fail closed instead of guessing
        // that whichever account happens to be active now is the right one. Retry re-enqueues with one.
        if (cacheNamespace.isBlank()) return ownershipFailure()
        val sessionManager = EntryPointAccessors
            .fromApplication(applicationContext, ImageLoaderEntryPoint::class.java)
            .sessionManager()
        // No active client, or another instance currently active: keep the owned task pending.
        // Switching back makes the same WorkManager request eligible again (iOS #1442).
        val clients = sessionManager.clients.value ?: return Result.retry()
        if (clients.cacheNamespace != cacheNamespace) return Result.retry()
        val dir = File(applicationContext.filesDir, "downloads/$bookId")
        val diskOwner = DownloadMeta.read(dir)?.cacheNamespace.orEmpty()
        if (diskOwner.isNotBlank() && diskOwner != cacheNamespace) return ownershipFailure()
        dir.mkdirs()
        val isOwnerActive = { sessionManager.isCurrent(clients) }
        return try {
            var resolvedPageCount = pageCount
            when (kind) {
                DownloadKind.Pages -> downloadPages(
                    clients.okHttpClient, clients.baseUrl, bookId, title, pageCount, concurrency, dir, isOwnerActive,
                )
                DownloadKind.EpubDivina -> {
                    val sidecarPages = downloadDivinaEpubSidecars(
                        clients.okHttpClient, clients.baseUrl, bookId, dir, isOwnerActive,
                    )
                    if (sidecarPages > 0) resolvedPageCount = sidecarPages
                    downloadSingleFile(
                        clients.okHttpClient, clients.baseUrl, bookId, title, kind, format, dir, isOwnerActive,
                    )
                    validateEpubContainer(File(dir, DownloadMeta.fileName(format)))
                }
                else -> downloadSingleFile(
                    clients.okHttpClient, clients.baseUrl, bookId, title, kind, format, dir, isOwnerActive,
                )
            }
            if (!isOwnerActive()) throw DownloadSessionChangedException()
            // Best effort: the cover belongs to the download, so the offline list keeps it after a
            // server switch even though the new server has never seen this book id.
            DownloadCover.save(
                clients.okHttpClient,
                clients.bookThumbnailUrl(bookId),
                dir,
                overwrite = true,
            )
            if (!isOwnerActive()) throw DownloadSessionChangedException()
            DownloadMeta.write(
                dir = dir,
                title = title,
                pageCount = resolvedPageCount.coerceAtLeast(if (kind == DownloadKind.Pages) 1 else 0),
                kind = kind,
                format = format,
                cacheNamespace = cacheNamespace,
            )
            if (kind == DownloadKind.EpubDivina) {
                // Drop legacy Pages images only after meta.txt already names the container kind, so
                // a concurrent read never sees kind=pages with its page files deleted underneath it.
                cleanLegacyPageFiles(dir)
            }
            // The detail page paints this snapshot instead of an empty shell when the server is
            // unreachable. Best effort and after the content: a download that already has no network
            // for this call is still complete. Auto-downloaded books never pass through a detail page,
            // which is why this cannot be left to the UI.
            runCatching { clients.books.getBookById(bookId).awaitBody() }
                .getOrNull()
                ?.let { dto -> DownloadedBookSnapshot.write(dir, dto) }
            if (!isOwnerActive()) throw DownloadSessionChangedException()
            AppLog.i("Download", "done: $title ($kind, $pageCount pages, concurrency $concurrency)")
            Result.success()
        } catch (e: CancellationException) {
            // Stopped/cancelled by WorkManager: rethrow, do not retry
            throw e
        } catch (_: DownloadSessionChangedException) {
            AppLog.w("Download", "pending $title: the active server account changed")
            Result.retry()
        } catch (e: Exception) {
            val doneCount = if (kind == DownloadKind.Pages) {
                DownloadMeta.pageFileCount(dir)
            } else {
                0
            }
            setProgress(workDataOf(
                KEY_PAGE_DONE to doneCount,
                KEY_PAGE_TOTAL to totalUnits(kind, pageCount),
                KEY_TITLE to title,
            ))
            val code = (e as? DownloadHttpException)?.code
            val serverAnswers = runCatching {
                clients.currentUser.getCurrentUser().execute().isSuccessful
            }.getOrDefault(false)
            if (DownloadFailurePolicy.isPermanentBookFailure(code, serverAnswers)) {
                AppLog.e("Download", "failed: $title $kind", e)
                Result.failure(workDataOf(KEY_ERROR to (e.message ?: applicationContext.getString(R.string.download_failed))))
            } else {
                // A book-independent outage must not consume the whole queue one book at a time.
                AppLog.w("Download", "pending: $title $kind (${e.message ?: "server unavailable"})")
                Result.retry()
            }
        }
    }

    private fun ownershipFailure(): Result = Result.failure(
        workDataOf(KEY_ERROR to applicationContext.getString(R.string.download_wrong_instance)),
    )

    private class DownloadSessionChangedException : Exception()

    /**
     * Mirrors iOS `OfflineManager.downloadEpub` for `.epubDivina`: save the DIVINA manifest TOC and
     * the `/pages` metadata before fetching the EPUB file itself. Both requests must succeed — a
     * half-prepared download retries with backoff instead of completing without an offline TOC or
     * without page-to-entry mapping.
     */
    private suspend fun downloadDivinaEpubSidecars(
        client: OkHttpClient,
        baseUrl: String,
        bookId: String,
        dir: File,
        isOwnerActive: () -> Boolean,
    ): Int = withContext(Dispatchers.IO) {
        if (!isOwnerActive()) throw DownloadSessionChangedException()
        val manifestRequest = Request.Builder()
            .url("$baseUrl/api/v1/books/$bookId/manifest")
            .header("Accept", "application/divina+json")
            .build()
        val manifest: EpubManifestDto = client.newCall(manifestRequest).execute().use { response ->
            if (!response.isSuccessful) throw DownloadHttpException(response.code)
            json.decodeFromString(EpubManifestDto.serializer(), response.body.string())
        }
        if (!isOwnerActive()) throw DownloadSessionChangedException()
        DownloadSidecars.writeDivinaManifest(dir, manifest)

        val pagesRequest = Request.Builder()
            .url("$baseUrl/api/v1/books/$bookId/pages")
            .header("Accept", "application/json")
            .build()
        val pages: List<PageDto> = client.newCall(pagesRequest).execute().use { response ->
            if (!response.isSuccessful) throw DownloadHttpException(response.code)
            json.decodeFromString(ListSerializer(PageDto.serializer()), response.body.string())
        }
        if (!isOwnerActive()) throw DownloadSessionChangedException()
        DownloadSidecars.writePages(dir, pages)
        pages.size
    }

    /** Deletes numeric-named page image files (`001.jpg` …), leaving cover/meta/JSON/container files alone. */
    private fun cleanLegacyPageFiles(dir: File) {
        dir.listFiles().orEmpty()
            .filter { it.isFile && !it.name.endsWith(DownloadMeta.PART_SUFFIX) && it.name.substringBefore('.').toIntOrNull() != null }
            .forEach { it.delete() }
    }

    /** Lightweight counterpart of iOS `validateEpubArchiveFile`: the saved file must be a readable zip. */
    private fun validateEpubContainer(file: File) {
        val valid = runCatching {
            ZipFile(file).use { zip -> zip.entries().asSequence().any { !it.isDirectory } }
        }.getOrDefault(false)
        if (!valid) {
            file.delete()
            throw IOException("Downloaded EPUB archive is not readable")
        }
    }

    /** Page-image download (RAR/unknown media and legacy page downloads), resumable at page level. */
    private suspend fun downloadPages(
        client: OkHttpClient,
        baseUrl: String,
        bookId: String,
        title: String,
        pageCount: Int,
        concurrency: Int,
        dir: File,
        isOwnerActive: () -> Boolean,
    ) {
        val initialDone = DownloadMeta.pageFileCount(dir)
        val doneCounter = AtomicInteger(initialDone)
        val semaphore = Semaphore(concurrency)
        coroutineScope {
            for (page in 1..pageCount) {
                if (pageFile(dir, page) != null) continue
                launch {
                    semaphore.withPermit {
                        downloadPage(client, baseUrl, bookId, page, dir, isOwnerActive)
                        val done = doneCounter.incrementAndGet()
                        setProgress(workDataOf(
                            KEY_PAGE_DONE to done,
                            KEY_PAGE_TOTAL to pageCount,
                            KEY_TITLE to title,
                        ))
                    }
                }
            }
        }
    }

    /** Single-file download (PDF / EPUB / CBZ): streamed to a `.part` file, then renamed into place. */
    private suspend fun downloadSingleFile(
        client: OkHttpClient,
        baseUrl: String,
        bookId: String,
        title: String,
        kind: DownloadKind,
        format: String,
        dir: File,
        isOwnerActive: () -> Boolean,
    ) = withContext(Dispatchers.IO) {
        if (!isOwnerActive()) throw DownloadSessionChangedException()
        val target = File(dir, DownloadMeta.fileName(format))
        val part = File(dir, target.name + DownloadMeta.PART_SUFFIX)
        part.delete()
        setProgress(workDataOf(
            KEY_PAGE_DONE to 0,
            KEY_PAGE_TOTAL to totalUnits(kind, 0),
            KEY_TITLE to title,
        ))
        val request = Request.Builder()
            .url("$baseUrl/api/v1/books/$bookId/file")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw DownloadHttpException(response.code)
            val body = response.body
            streamToFile(body.byteStream(), part, isOwnerActive)
        }
        if (!part.renameTo(target)) {
            part.delete()
            throw IOException("cannot move ${part.name} into place")
        }
        setProgress(workDataOf(
            KEY_PAGE_DONE to 1,
            KEY_PAGE_TOTAL to totalUnits(kind, 0),
            KEY_TITLE to title,
        ))
    }

    /** Download a single page; the extension is derived from the response Content-Type. */
    private suspend fun downloadPage(
        client: OkHttpClient,
        baseUrl: String,
        bookId: String,
        page: Int,
        dir: File,
        isOwnerActive: () -> Boolean,
    ) = withContext(Dispatchers.IO) {
        if (!isOwnerActive()) throw DownloadSessionChangedException()
        val request = Request.Builder()
            .url("$baseUrl/api/v1/books/$bookId/pages/$page")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw DownloadHttpException(response.code)
            val ext = extensionFor(response.header("Content-Type"))
            val body = response.body
            val target = File(dir, "%03d.%s".format(page, ext))
            val part = File(dir, target.name + DownloadMeta.PART_SUFFIX)
            streamToFile(body.byteStream(), part, isOwnerActive)
            if (!part.renameTo(target)) {
                part.delete()
                throw IOException("cannot move ${part.name} into place")
            }
        }
    }

    private fun streamToFile(
        input: InputStream,
        part: File,
        isOwnerActive: () -> Boolean,
    ) {
        input.use { source ->
            part.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    if (!isOwnerActive()) throw DownloadSessionChangedException()
                    val count = source.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        const val TAG = "book_download"
        const val KEY_BOOK_ID = "bookId"
        const val KEY_TITLE = "title"
        const val KEY_PAGE_COUNT = "pageCount"
        const val KEY_CONCURRENCY = "concurrency"
        const val KEY_KIND = "kind"
        const val KEY_FORMAT = "format"
        const val KEY_CACHE_NAMESPACE = "cacheNamespace"
        const val KEY_PAGE_DONE = "pageDone"
        const val KEY_PAGE_TOTAL = "pageTotal"
        const val KEY_ERROR = "error"
        const val META_FILE = "meta.txt"

        /** Progress units: one per page for page downloads, one per file for single-file downloads. */
        private fun totalUnits(kind: DownloadKind, pageCount: Int): Int =
            if (kind == DownloadKind.Pages) pageCount else 1

        private fun defaultFormat(kind: DownloadKind): String = when (kind) {
            DownloadKind.Pages -> DownloadSpec.FORMAT_IMAGES
            DownloadKind.Pdf -> "pdf"
            DownloadKind.Epub, DownloadKind.EpubDivina -> "epub"
            DownloadKind.Archive -> "cbz"
        }

        fun extensionFor(contentType: String?): String = when {
            contentType?.startsWith("image/jpeg") == true -> "jpg"
            contentType?.startsWith("image/png") == true -> "png"
            contentType?.startsWith("image/webp") == true -> "webp"
            contentType?.startsWith("image/avif") == true -> "avif"
            contentType?.startsWith("image/heic") == true -> "heic"
            contentType?.startsWith("image/heif") == true -> "heif"
            contentType?.startsWith("image/jxl") == true -> "jxl"
            contentType?.startsWith("image/gif") == true -> "gif"
            else -> "img"
        }

        /** The persisted file of page N (any extension); null when not downloaded. */
        fun pageFile(dir: File, page: Int): File? {
            val prefix = "%03d.".format(page)
            return dir.listFiles()?.firstOrNull {
                it.name.startsWith(prefix) && !it.name.endsWith(DownloadMeta.PART_SUFFIX)
            }
        }
    }
}
