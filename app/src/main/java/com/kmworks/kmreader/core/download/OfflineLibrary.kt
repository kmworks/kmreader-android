package com.kmworks.kmreader.core.download

import android.content.Context
import android.graphics.Bitmap
import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.epub.EpubManifestDto
import com.kmworks.kmreader.core.epub.EpubResource
import com.kmworks.kmreader.core.epub.EpubZip
import com.kmworks.kmreader.core.pdf.PdfDocumentHolder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Single place that knows where a downloaded book lives on disk.
 *
 * Readers used to talk to the server only; this layer maps a book id to its local page files,
 * archive entries, EPUB zip, or PDF file so the readers can try local content first and fall
 * back to the network. The on-disk layout is produced by [DownloadWorker]:
 *
 * ```
 * filesDir/downloads/<bookId>/
 *   meta.txt            title, pageCount, kind, format
 *   book.json           cached BookDto (detail metadata while the server is unreachable)
 *   cover.img           cover saved with the download
 *   001.jpg ...         DownloadKind.Pages page images
 *   book.epub           DownloadKind.Epub (WebPub) or DownloadKind.EpubDivina (page reader)
 *   divina-manifest.json, pages.json  DownloadKind.EpubDivina TOC and page metadata sidecars
 *   book.pdf            DownloadKind.Pdf
 *   book.cbz            DownloadKind.Archive (zip-based comics)
 * ```
 */
private const val PDF_PAGE_RENDER_WIDTH = 1600

@Singleton
class OfflineLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val downloadsRoot = File(context.filesDir, "downloads")
    private val pageCacheRoot = File(context.cacheDir, "offline-pages")
    private val archiveEntryCache = ConcurrentHashMap<String, List<String>>()
    private val pageEntryMapCache = ConcurrentHashMap<String, Map<Int, String>>()
    private val pageMetadataCache = ConcurrentHashMap<String, List<PageDto>>()
    private val pdfHolders = ConcurrentHashMap<String, PdfDocumentHolder>()
    private val pdfHolderStamps = ConcurrentHashMap<String, String>()
    private val extractLocks = Array(16) { Any() }

    fun bookDir(bookDtoId: String): File = File(downloadsRoot, bookDtoId)

    fun meta(bookDtoId: String): DownloadMeta? = DownloadMeta.read(bookDir(bookDtoId))

    fun kind(bookDtoId: String): DownloadKind? = meta(bookDtoId)?.kind

    /** Owning instance recorded at enqueue time, or blank for a legacy unowned download. */
    fun ownerNamespace(bookDtoId: String): String = meta(bookDtoId)?.cacheNamespace.orEmpty()

    /** Whether server requests for this download may use [cacheNamespace]'s client. */
    fun isUsableWith(bookDtoId: String, cacheNamespace: String): Boolean =
        meta(bookDtoId)?.isUsableWith(cacheNamespace) != false

    fun isDownloaded(bookDtoId: String): Boolean {
        val dir = bookDir(bookDtoId)
        return DownloadMeta.read(dir)?.isComplete(dir) == true
    }

    fun pageCount(bookDtoId: String): Int = meta(bookDtoId)?.pageCount ?: 0

    /** Page images for [DownloadKind.Pages] downloads, keyed by page number. */
    fun pageFiles(bookDtoId: String): Map<Int, File> {
        val dir = bookDir(bookDtoId)
        val meta = DownloadMeta.read(dir) ?: return emptyMap()
        return meta.pageFiles(dir)
            .mapNotNull { file -> pageNumberOf(file.name)?.let { it to file } }
            .toMap()
    }

    /** One-based page numbers available offline for this book. */
    suspend fun pageNumbers(bookDtoId: String): List<Int> = withContext(Dispatchers.IO) {
        val dir = bookDir(bookDtoId)
        val meta = DownloadMeta.read(dir) ?: return@withContext emptyList()
        when (meta.kind) {
            DownloadKind.Pages ->
                meta.pageFiles(dir).mapNotNull { pageNumberOf(it.name) }.sorted()
            DownloadKind.Archive ->
                archiveEntries(bookDtoId).indices.map { it + 1 }
            else ->
                (1..meta.pageCount).toList()
        }
    }

    /** Sorted image entry names inside the downloaded archive (empty when not an archive). */
    suspend fun archiveEntries(bookDtoId: String): List<String> = withContext(Dispatchers.IO) {
        val dir = bookDir(bookDtoId)
        val meta = DownloadMeta.read(dir) ?: return@withContext emptyList()
        val archive = meta.contentFile(dir) ?: return@withContext emptyList()
        val pathPrefix = "${archive.absolutePath}@"
        val cacheKey = "$pathPrefix${archive.length()}@${archive.lastModified()}"
        archiveEntryCache[cacheKey]?.let { return@withContext it }
        val entries = runCatching {
            ZipFile(archive).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && EpubZip.isImageEntry(it.name) }
                    .map { it.name }
                    .sortedWith(NaturalOrder)
                    .toList()
            }
        }.getOrDefault(emptyList())
        // Drop stale generations of this archive so re-downloads never accumulate map entries.
        archiveEntryCache.keys.filter { it.startsWith(pathPrefix) && it != cacheKey }
            .forEach { archiveEntryCache.remove(it) }
        archiveEntryCache[cacheKey] = entries
        entries
    }

    /**
     * One-based page number → zip entry name for container-backed page downloads
     * ([DownloadKind.Archive] and [DownloadKind.EpubDivina]).
     *
     * For comic EPUBs this uses only verified `/pages` metadata `fileName` matches — the same rule
     * iOS `BookContentStore.archivedPageData` follows — because filename natural order is not spine
     * order, so filling an unmatched page number with an alphabetical neighbor would show the wrong
     * picture. Page numbers with no local entry fall back to the server URL in the reader. Only when
     * no entry at all could be matched (legacy/missing `pages.json`) do we fall back to natural sort.
     */
    suspend fun downloadedPageEntries(bookDtoId: String): Map<Int, String> = withContext(Dispatchers.IO) {
        val dir = bookDir(bookDtoId)
        val meta = DownloadMeta.read(dir) ?: return@withContext emptyMap()
        val archive = meta.contentFile(dir) ?: return@withContext emptyMap()
        // The mapping also reads pages.json for EpubDivina: include its stamp so a rewritten sidecar
        // invalidates the cached map even when the container file stamp is unchanged.
        val pagesSidecar = File(dir, DownloadMeta.PAGES_FILE)
        val sidecarStamp = if (pagesSidecar.isFile) "${pagesSidecar.length()}:${pagesSidecar.lastModified()}" else "none"
        val pathPrefix = "page-map:${archive.absolutePath}@"
        val cacheKey = "$pathPrefix${archive.length()}@${archive.lastModified()}@$sidecarStamp"
        pageEntryMapCache[cacheKey]?.let { return@withContext it }
        val naturalEntries = archiveEntries(bookDtoId)
        val naturalByNumber = naturalEntries.mapIndexed { index, entry -> (index + 1) to entry }.toMap()
        val result: Map<Int, String> = when (meta.kind) {
            DownloadKind.Archive -> naturalByNumber
            DownloadKind.EpubDivina -> {
                val metadataPages = DownloadSidecars.readPages(dir)
                val fromMetadata = runCatching {
                    ZipFile(archive).use { zip ->
                        val zipNames = zip.entries().asSequence()
                            .filter { !it.isDirectory }
                            .map { it.name }
                            .toList()
                        resolveArchivePageEntries(metadataPages, zipNames)
                    }
                }.getOrDefault(emptyMap())
                fromMetadata.ifEmpty { naturalByNumber }
            }
            else -> emptyMap()
        }
        pageEntryMapCache.keys.filter { it.startsWith(pathPrefix) && it != cacheKey }
            .forEach { pageEntryMapCache.remove(it) }
        pageEntryMapCache[cacheKey] = result
        result
    }

    /** Saved `/pages` metadata for this download (empty when not stored yet). */
    suspend fun pageMetadata(bookDtoId: String): List<PageDto> = withContext(Dispatchers.IO) {
        DownloadSidecars.readPages(bookDir(bookDtoId))
    }

    /**
     * Page numbers and dimensions of a downloaded PDF read from the PDF file itself (`PdfRenderer`
     * page boxes), mirroring iOS `PdfOfflinePreparationService.loadMetadata` which builds pages from
     * `PDFDocument.pageCount` rather than trusting cached server page counts. Works offline; the
     * dimensions use PDF points which carry the exact width/height aspect ratio.
     */
    suspend fun pdfPageMetadata(bookDtoId: String): List<PageDto> = withContext(Dispatchers.IO) {
        val pdf = pdfFile(bookDtoId) ?: return@withContext emptyList()
        val cacheKey = "pdf-pages:${pdf.absolutePath}@${pdf.length()}@${pdf.lastModified()}"
        pageMetadataCache[cacheKey]?.let { return@withContext it }
        val holder = holderFor(bookDtoId, pdf) ?: return@withContext emptyList()
        val pageCount = runCatching { holder.pageCount }.getOrDefault(0)
        if (pageCount <= 0) return@withContext emptyList()
        val pages = (0 until pageCount).mapNotNull { index ->
            val size = runCatching { holder.pageSize(index) }.getOrNull()
            PageDto(
                number = index + 1,
                width = size?.first,
                height = size?.second,
            )
        }
        if (pages.isNotEmpty()) {
            val prefix = "pdf-pages:${pdf.absolutePath}@"
            pageMetadataCache.keys.filter { it.startsWith(prefix) && it != cacheKey }
                .forEach { pageMetadataCache.remove(it) }
            pageMetadataCache[cacheKey] = pages
        }
        pages
    }

    /**
     * Extracts one archive/EPUB container page into the cache directory on demand.
     *
     * Bulk extraction is intentionally avoided: a downloaded CBZ/EPUB may hold hundreds of pages,
     * which would duplicate the archive on disk. The extracted file is cached by page number
     * and reused until the archive changes.
     */
    suspend fun extractArchivePage(bookDtoId: String, pageNumber: Int): File? =
        withContext(Dispatchers.IO) {
            val entry = downloadedPageEntries(bookDtoId)[pageNumber] ?: return@withContext null
            val dir = bookDir(bookDtoId)
            val archive = DownloadMeta.read(dir)?.contentFile(dir) ?: return@withContext null
            val target = extractedPage(bookDtoId, pageNumber)
            if (target.isFile && target.length() > 0L && target.lastModified() >= archive.lastModified()) {
                return@withContext target
            }
            // Striped locks serialize writes to the shared `<target>.part` across ReaderViewModel
            // instances (single-instance `extractingPages` dedup only covers one ViewModel), without
            // blocking concurrent extractions of unrelated pages.
            val lock = extractLocks[(target.absolutePath.hashCode() and 0x7fffffff) % extractLocks.size]
            synchronized(lock) {
                // Another coroutine may have finished the same page while we waited for the lock.
                if (target.isFile && target.length() > 0L && target.lastModified() >= archive.lastModified()) {
                    return@synchronized target
                }
                val part = File(target.parentFile, "${target.name}.part")
                try {
                    target.parentFile?.mkdirs()
                    part.delete()
                    ZipFile(archive).use { zip ->
                        val zipEntry = zip.getEntry(entry) ?: return@synchronized null
                        zip.getInputStream(zipEntry).use { input ->
                            part.outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    target
                } catch (cancelled: CancellationException) {
                    runCatching { part.delete() }
                    throw cancelled
                } catch (error: Exception) {
                    runCatching { part.delete() }
                    null
                }
            }
        }

    fun extractedPage(bookDtoId: String, pageNumber: Int): File =
        File(File(pageCacheRoot, bookDtoId), "%04d.img".format(pageNumber))

    /**
     * Rasterizes one page of a downloaded PDF into the page cache, so the comic reader can show a
     * downloaded PDF offline (the iOS app renders offline PDFs through its DIVINA reader the same
     * way). The bitmap is rendered at a fixed width and cached until the PDF changes.
     */
    suspend fun pdfPage(bookDtoId: String, pageNumber: Int): File? = withContext(Dispatchers.IO) {
        val pdf = pdfFile(bookDtoId) ?: return@withContext null
        val target = extractedPage(bookDtoId, pageNumber)
        if (target.isFile && target.length() > 0L && target.lastModified() >= pdf.lastModified()) {
            return@withContext target
        }
        val holder = holderFor(bookDtoId, pdf) ?: return@withContext null
        val bitmap = runCatching { holder.renderPage(pageNumber - 1, PDF_PAGE_RENDER_WIDTH) }.getOrNull()
            ?: return@withContext null
        runCatching {
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, "${target.name}.part")
            part.outputStream().buffered().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target
        }.also { bitmap.recycle() }.getOrNull()
    }

    /** Releases the cached PDF renderer for a book (called when the reading session ends). */
    fun closePdf(bookDtoId: String): Unit = synchronized(pdfHolders) {
        pdfHolderStamps.remove(bookDtoId)
        pdfHolders.remove(bookDtoId)?.close()
    }

    /**
     * Cached holder for the *current* [pdf] file. A re-download renames a new file over `book.pdf`,
     * which leaves an existing `PdfRenderer` reading the old unlinked inode — re-open when the file
     * stamp changed so both page metadata and rendered pages come from the new file.
     */
    private fun holderFor(bookDtoId: String, pdf: File): PdfDocumentHolder? = synchronized(pdfHolders) {
        val stamp = "${pdf.absolutePath}@${pdf.length()}@${pdf.lastModified()}"
        if (pdfHolderStamps[bookDtoId] != stamp) {
            pdfHolders.remove(bookDtoId)?.close()
            val created = runCatching { PdfDocumentHolder(pdf) }.getOrNull() ?: run {
                pdfHolderStamps.remove(bookDtoId)
                return null
            }
            pdfHolders[bookDtoId] = created
            pdfHolderStamps[bookDtoId] = stamp
            created
        } else {
            pdfHolders[bookDtoId]
        }
    }

    fun epubFile(bookDtoId: String): File? = contentFile(bookDtoId, DownloadKind.Epub)

    fun pdfFile(bookDtoId: String): File? = contentFile(bookDtoId, DownloadKind.Pdf)

    /** Persisted `divina+json` manifest for a downloaded book (iOS `database.fetchTOC` source). */
    suspend fun divinaManifest(bookDtoId: String): EpubManifestDto? = withContext(Dispatchers.IO) {
        DownloadSidecars.readDivinaManifest(bookDir(bookDtoId))
    }

    /** Saves an online-fetched DIVINA manifest into an existing download directory (best effort, IO thread). */
    suspend fun saveDivinaManifest(bookDtoId: String, manifest: EpubManifestDto): Boolean =
        withContext(Dispatchers.IO) {
            val dir = bookDir(bookDtoId)
            if (DownloadMeta.read(dir) == null) return@withContext false
            DownloadSidecars.writeDivinaManifest(dir, manifest)
        }

    /** A single resource out of the downloaded EPUB, or null when it is not available locally. */
    suspend fun epubResource(bookDtoId: String, href: String): EpubResource? =
        withContext(Dispatchers.IO) {
            epubResourceBlocking(bookDtoId, href)
        }

    /**
     * Blocking variant for [android.webkit.WebViewClient.shouldInterceptRequest], which calls the
     * resolver synchronously on a background thread.
     */
    fun epubResourceBlocking(bookDtoId: String, href: String): EpubResource? {
        val epub = epubFile(bookDtoId) ?: return null
        return runCatching { EpubZip.resource(epub, href) }.getOrNull()
    }

    /** The WebPub manifest rebuilt from the downloaded EPUB (needed when the server is unreachable). */
    suspend fun epubManifest(bookDtoId: String): EpubManifestDto? = withContext(Dispatchers.IO) {
        val epub = epubFile(bookDtoId) ?: return@withContext null
        runCatching { EpubZip.manifest(epub) }.getOrNull()
    }

    private fun contentFile(bookDtoId: String, expectedKind: DownloadKind): File? {
        val dir = bookDir(bookDtoId)
        val meta = DownloadMeta.read(dir) ?: return null
        if (meta.kind != expectedKind) return null
        return meta.contentFile(dir)?.takeIf { it.isFile && it.length() > 0L }
    }

    private fun pageNumberOf(fileName: String): Int? =
        fileName.substringBefore('.').toIntOrNull()

    /** Natural order so `page2` sorts before `page10` (matches comic page naming). */
    private object NaturalOrder : Comparator<String> {
        override fun compare(first: String, second: String): Int {
            var i = 0
            var j = 0
            while (i < first.length && j < second.length) {
                val a = first[i]
                val b = second[j]
                if (a.isDigit() && b.isDigit()) {
                    val startA = i
                    val startB = j
                    while (i < first.length && first[i].isDigit()) i++
                    while (j < second.length && second[j].isDigit()) j++
                    val numberA = first.substring(startA, i).trimStart('0').ifEmpty { "0" }
                    val numberB = second.substring(startB, j).trimStart('0').ifEmpty { "0" }
                    val byLength = numberA.length.compareTo(numberB.length)
                    if (byLength != 0) return byLength
                    val byValue = numberA.compareTo(numberB)
                    if (byValue != 0) return byValue
                } else {
                    val byChar = a.lowercaseChar().compareTo(b.lowercaseChar())
                    if (byChar != 0) return byChar
                    i++
                    j++
                }
            }
            return (first.length - i).compareTo(second.length - j)
        }
    }
}
