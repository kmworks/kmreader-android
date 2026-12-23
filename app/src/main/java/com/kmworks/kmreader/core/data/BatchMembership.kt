package com.kmworks.kmreader.core.data

/**
 * Members to append in selection/display order. Existing server order stays untouched and duplicate
 * ids are collapsed before the single full-list PATCH, matching ReadListService/CollectionService on iOS.
 */
internal fun memberIdsToAppend(
    existingIds: Collection<String>,
    selectedIds: Collection<String>,
): List<String> {
    val existing = existingIds.toSet()
    return selectedIds.distinct().filterNot { it in existing }
}

/**
 * IDs Select All may offer, in display order. A filtered page deliberately offers only its loaded
 * rows: acting on a match the user has never seen is especially dangerous for Delete Files. Without
 * a filter, stored membership covers unloaded rows and loaded rows cover a member added after the
 * detail snapshot (iOS `BatchSelectionModel.candidateIds(members:loaded:isFiltered:)`).
 */
internal fun batchCandidateIds(
    fullMemberIds: List<Int>,
    loadedIds: List<Int>,
    isFiltered: Boolean,
): List<Int> = if (isFiltered) loadedIds.distinct() else (fullMemberIds + loadedIds).distinct()

/** Selection restricted to the rows the current query still offers, preserving their display order. */
internal fun selectedIdsInDisplayOrder(
    candidateIds: List<Int>,
    selectedIds: Set<Int>,
): List<Int> = candidateIds.filter { it in selectedIds }

/**
 * Read List and Collection member-management mode must never empty the list (kmweb/iOS guard).
 * Compare against full membership, not the loaded/filtered page: selecting every visible row is safe
 * when another member exists outside that window.
 */
internal fun <T> canRemoveSelectedMembers(
    fullMemberIds: Collection<T>,
    selectedIds: Collection<T>,
): Boolean {
    if (fullMemberIds.isEmpty() || selectedIds.isEmpty()) return false
    val selected = selectedIds.toSet()
    return fullMemberIds.any { it !in selected }
}
