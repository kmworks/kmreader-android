package com.kmworks.kmreader.core.pdf

import android.content.Context
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.reader.PdfOutlineNode
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Parsed outline plus document page count (needed to validate page indexes). */
data class PdfOutlineDocument(
    val nodes: List<PdfOutlineNode>,
    val pageCount: Int,
)

/**
 * Reads PDF bookmarks (Outline) from a local or downloaded PDF file with PDFBox, mirroring the
 * `PDFDocument.outlineRoot` walk of iOS `PdfReaderViewModel.buildTableOfContents` (Android's own
 * `PdfRenderer` cannot read outlines).
 *
 * Callers convert the pure [PdfOutlineNode] tree with `buildReaderTocFromPdfOutline` and never see
 * a PDFBox type here.
 */
@Singleton
class PdfOutlineReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    suspend fun read(file: File): PdfOutlineDocument? = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L) return@withContext null
        ensurePdfBoxReady()
        try {
            PDDocument.load(file, MemoryUsageSetting.setupMainMemoryOnly(MAIN_MEMORY_LIMIT_BYTES)).use { doc ->
                val pageCount = doc.numberOfPages
                val root = doc.documentCatalog?.documentOutline ?: return@withContext PdfOutlineDocument(emptyList(), pageCount)
                val nodes = readChildren(root, doc, depth = 0)
                PdfOutlineDocument(nodes, pageCount)
            }
        } catch (error: Exception) {
            AppLog.w(TAG, "PDF outline parse failed for ${file.name}: ${error.message}")
            null
        }
    }

    private fun ensurePdfBoxReady() {
        if (PDFBoxResourceLoader.isReady()) return
        synchronized(initLock) {
            if (!PDFBoxResourceLoader.isReady()) PDFBoxResourceLoader.init(context)
        }
    }

    private fun readChildren(
        parent: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode,
        doc: PDDocument,
        depth: Int,
    ): List<PdfOutlineNode> {
        if (depth >= MAX_DEPTH) return emptyList()
        val nodes = mutableListOf<PdfOutlineNode>()
        var child = runCatching { parent.firstChild }.getOrNull()
        var count = 0
        while (child != null && count < MAX_SIBLINGS) {
            count++
            val item = child
            val itemChildren = readChildren(item, doc, depth + 1)
            val pageIndex = resolvePageIndex(item, doc)
            nodes.add(
                PdfOutlineNode(
                    label = runCatching { item.title }.getOrNull(),
                    pageIndex = pageIndex,
                    children = itemChildren,
                ),
            )
            child = runCatching { item.nextSibling }.getOrNull()
        }
        return nodes
    }

    private fun resolvePageIndex(item: PDOutlineItem, doc: PDDocument): Int? {
        val fromDestination = resolveDestinationPageIndex(
            runCatching { item.destination }.getOrNull(),
            doc,
        )
        if (fromDestination != null) return fromDestination
        val action = runCatching { item.action as? PDActionGoTo }.getOrNull()
        return resolveDestinationPageIndex(runCatching { action?.destination }.getOrNull(), doc)
    }

    private fun resolveDestinationPageIndex(
        destination: PDDestination?,
        doc: PDDocument,
        depth: Int = 0,
    ): Int? {
        // Named destinations can reference other names in malformed PDFs; bound the chain so a cycle
        // cannot overflow the stack with a StackOverflowError (which `catch (Exception)` never sees).
        if (destination == null || depth > MAX_DESTINATION_DEPTH) return null
        val pageCount = doc.numberOfPages
        if (destination is PDNamedDestination) {
            val resolved = runCatching {
                doc.documentCatalog?.findNamedDestinationPage(destination)
            }.getOrNull() ?: return null
            return resolveDestinationPageIndex(resolved, doc, depth + 1)
        }
        if (destination is PDPageDestination) {
            // retrievePageNumber() handles both an integer page index and a page dictionary reference
            // and consistently returns a 0-based index (findPageNumber() mixes 1-based and 0-based).
            val byNumber = runCatching { destination.retrievePageNumber() }.getOrDefault(-1)
            if (byNumber in 0 until pageCount) return byNumber
            val page = runCatching { destination.page }.getOrNull()
            if (page != null) {
                val index = runCatching { doc.pages.indexOf(page) }.getOrDefault(-1)
                if (index in 0 until pageCount) return index
            }
        }
        return null
    }

    private companion object {
        const val TAG = "PdfOutlineReader"
        const val MAX_DEPTH = 64
        const val MAX_DESTINATION_DEPTH = 16
        const val MAX_SIBLINGS = 20_000
        const val MAIN_MEMORY_LIMIT_BYTES = 64L * 1024L * 1024L
        val initLock = Any()
    }
}
