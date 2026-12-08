package com.kmworks.kmreader.ui.detail

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.data.DetailRepository
import java.math.BigDecimal

/**
 * Real edit baseline, not BookDetailMeta's display projection (which falls back to created date when
 * releaseDate is absent). Shared and per-book patches must diff against what is actually on the server.
 */
fun BookDto.toBookBatchMetadataRow(): BookBatchMetadataRow = BookBatchMetadataRow(
    id = id,
    title = metadata.title,
    number = metadata.number,
    numberSort = BigDecimal(metadata.numberSort.toString()).stripTrailingZeros().toPlainString(),
    releaseDate = metadata.releaseDate?.take(10).orEmpty(),
    isbn = metadata.isbn,
    titleLocked = metadata.titleLock,
    numberLocked = metadata.numberLock,
    numberSortLocked = metadata.numberSortLock,
    releaseDateLocked = metadata.releaseDateLock,
    isbnLocked = metadata.isbnLock,
)

data class BookBatchMetadataLoadResult(
    val rows: List<BookBatchMetadataRow> = emptyList(),
    val failedIds: List<String> = emptyList(),
) {
    val isComplete: Boolean get() = failedIds.isEmpty()
}

/**
 * Sequential loading mirrors the editor on iOS and avoids a request burst for a large selection.
 * Failed ids are reported separately: shared fields still apply to them, while only their per-book
 * editor row is unavailable.
 */
suspend fun DetailRepository.loadBookBatchMetadata(
    dtoIds: List<String>,
): BookBatchMetadataLoadResult {
    val rows = mutableListOf<BookBatchMetadataRow>()
    val failedIds = mutableListOf<String>()
    dtoIds.forEach { dtoId ->
        val row = bookDetail(dtoId)?.toBookBatchMetadataRow()
        if (row == null) failedIds += dtoId else rows += row
    }
    return BookBatchMetadataLoadResult(rows, failedIds)
}

suspend fun DetailRepository.loadBookBatchMetadataRows(
    dtoIds: List<String>,
): List<BookBatchMetadataRow> = loadBookBatchMetadata(dtoIds).rows
