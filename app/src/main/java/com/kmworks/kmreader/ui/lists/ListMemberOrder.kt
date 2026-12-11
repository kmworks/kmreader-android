package com.kmworks.kmreader.ui.lists

/**
 * Put the loaded rows back into the list's own order.
 *
 * An ordered list is *defined* by its membership sequence, but the browse query applies its default
 * sort on top of it (title for series, series/volume for books). After a drag that snaps the rows back
 * to the old order even though the write succeeded, so when the list declares Ordered and the user has
 * not picked a sort, the DTO's sequence wins over the query's.
 *
 * Rows that are not in the membership (a stale page) keep their relative order at the end.
 */
internal fun <T> List<T>.inListOrder(
    memberIds: List<String>,
    idOf: (T) -> Int,
    stableIdOf: (String) -> Int,
): List<T> {
    val positions = memberIds.mapIndexed { index, id -> stableIdOf(id) to index }.toMap()
    return sortedBy { positions[idOf(it)] ?: Int.MAX_VALUE }
}
