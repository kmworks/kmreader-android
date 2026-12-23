package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.api.model.BookDto

/** First unread, not already complete or in flight, in the series' numberSort order. */
internal fun firstUnreadBookToDownload(
    books: List<BookDto>,
    isUnavailable: (bookDtoId: String) -> Boolean,
): BookDto? = books.firstOrNull { book ->
    book.readProgress?.completed != true && !isUnavailable(book.id)
}
