package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalEpub
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.content.pageCountOf
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.importer.ComicInfoParser
import com.kmworks.kmreader.core.local.importer.LOCAL_METADATA_PARSER_VERSION
import com.kmworks.kmreader.core.local.importer.LocalBookNumber
import com.kmworks.kmreader.core.local.importer.toLocalMetadata
import com.kmworks.kmreader.core.local.reconcile.LocalLibraryReconciler
import com.kmworks.kmreader.core.logging.AppLog
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One-time re-analysis of local books imported before the parser learned the fields they now
 * carry: a comic EPUB's page list (Android's counterpart of iOS
 * `LocalLibraryReconciler.backfillEpubDivinaAnalysisIfNeeded`) and the file's reading direction
 * (EPUB `page-progression-direction` / ComicInfo `<Manga>`, which iOS and Komga both store on the
 * series).
 *
 * The pass is self-terminating: `comicPagesJson == null` marks "not analysed", every parsed row
 * gets either its page list or the explicit `"[]"`, and every candidate is stamped with the
 * current [LOCAL_METADATA_PARSER_VERSION]. One run per process is enough, so [schedule] is
 * idempotent; a file that cannot be read is left alone and retried on the next start.
 */
@Singleton
class LocalBookBackfill @Inject constructor(
    private val dao: LocalCatalogDao,
    private val pages: LocalPageProvider,
    private val reconciler: LocalLibraryReconciler,
    private val contentChangeBus: ContentChangeBus,
    private val scope: CoroutineScope,
) {

    private val started = AtomicBoolean(false)

    /** Kick the pass once per process; safe to call on every shelf or library load. */
    fun schedule() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            runCatching { run() }.onFailure {
                AppLog.w(TAG, "local book backfill failed: ${it.message}")
            }
        }
    }

    private suspend fun run() = withContext(Dispatchers.IO) {
        val candidates = dao.booksNeedingBackfill(
            epubMediaType = LocalBookFormat.MEDIA_TYPE_EPUB,
            parserVersion = LOCAL_METADATA_PARSER_VERSION,
        )
        if (candidates.isEmpty()) return@withContext
        val touched = mutableListOf<String>()
        for (book in candidates) {
            val fileRow = dao.fileForBook(book.bookId)
            val file = runCatching { pages.source(book.bookId)?.randomAccessFile() }.getOrNull() ?: continue
            val isEpub = LocalBookFormat.isEpub(book.mediaType)
            val epub = if (isEpub) LocalEpub.parse(file) else null
            // A missing ComicInfo is not an error: the row keeps its metadata and only gains the
            // parser version, exactly like an import that had no ComicInfo to begin with.
            val parsed = epub?.toLocalMetadata() ?: ComicInfoParser.parse(file, book.mediaType)
            val seriesTitle = book.seriesId?.let { dao.series(it)?.title }?.takeIf { it.isNotBlank() }
                ?: parsed?.seriesTitle?.takeIf { it.isNotBlank() }
            val metadata = parsed?.copy(
                number = LocalBookNumber.resolve(
                    parsed.number,
                    fileRow?.displayName.orEmpty(),
                    seriesTitle,
                ),
            )
            val comic = if (epub != null) runCatching { LocalEpub.comicPages(file) }.getOrNull() else null
            val pageCount = epub?.pageCount ?: runCatching { pageCountOf(file, book.mediaType) }.getOrNull()
            if (reconciler.applyBackfill(book.bookId, metadata, pageCount, comic, LOCAL_METADATA_PARSER_VERSION)) {
                touched += book.bookId
            }
        }
        if (touched.isNotEmpty()) {
            // An open shelf re-reads the rows whose routing or series direction changed.
            contentChangeBus.notify(ContentChange.Books(touched.toSet(), ContentChangeKind.Touched))
        }
    }

    private companion object {
        const val TAG = "LocalBookBackfill"
    }
}
