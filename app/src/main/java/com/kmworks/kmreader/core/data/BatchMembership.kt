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
 * Read List and Collection member-management mode must never empty the list (kmweb/iOS guard).
 * Compare against full membership, not the loaded/filtered page: selecting every visible row is safe
 * when another member exists outside that window.
 */
internal fun canRemoveSelectedMembers(
    fullMemberIds: Collection<String>,
    selectedIds: Collection<String>,
): Boolean {
    if (fullMemberIds.isEmpty() || selectedIds.isEmpty()) return false
    val selected = selectedIds.toSet()
    return fullMemberIds.any { it !in selected }
}
