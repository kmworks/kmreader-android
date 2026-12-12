package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalEpub
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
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
 * One-time re-analysis of local EPUBs imported before the comic heuristic (and its page list)
 * existed — Android's counterpart of iOS
 * `LocalLibraryReconciler.backfillEpubDivinaAnalysisIfNeeded`.
 *
 * The pass is self-terminating: `comicPagesJson == null` marks "not analysed", and every candidate
 * written gets either its page list or the explicit `"[]"`. One run per process is enough, so
 * [schedule] is idempotent; a file that cannot be read stays `null` and is retried on the next
 * start rather than being retried on every shelf load.
 */
@Singleton
class LocalComicBackfill @Inject constructor(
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
                AppLog.w(TAG, "EPUB Divina backfill failed: ${it.message}")
            }
        }
    }

    private suspend fun run() = withContext(Dispatchers.IO) {
        val candidates = dao.booksNeedingComicPages(LocalBookFormat.MEDIA_TYPE_EPUB)
        if (candidates.isEmpty()) return@withContext
        val touched = mutableListOf<String>()
        for (book in candidates) {
            val file = runCatching { pages.source(book.bookId)?.randomAccessFile() }.getOrNull() ?: continue
            val comic = runCatching { LocalEpub.comicPages(file) }.getOrNull() ?: continue
            if (reconciler.updateComicAnalysis(book.bookId, comic)) touched += book.bookId
        }
        if (touched.isNotEmpty()) {
            // An open shelf re-reads the rows whose routing changed from EPUB to DIVINA.
            contentChangeBus.notify(ContentChange.Books(touched.toSet(), ContentChangeKind.Touched))
        }
    }

    private companion object {
        const val TAG = "LocalComicBackfill"
    }
}
