package com.kmworks.kmreader.ui.detail

import com.kmworks.kmreader.core.api.model.AuthorUpdateDto
import com.kmworks.kmreader.core.api.model.BookMetadataUpdateDto
import com.kmworks.kmreader.core.api.model.NotableEntityUpdateDto
import com.kmworks.kmreader.core.api.model.WebLinkUpdateDto
import com.kmworks.kmreader.core.data.toPatchJson
import java.math.BigDecimal
import kotlinx.serialization.json.JsonObject

/** Shared book fields exposed by kmweb and iOS BookBatchEditSheet (PR #1343). */
enum class BookBatchSharedField {
    SUMMARY,
    RELEASE_DATE,
    ISBN,
    AUTHORS,
    NOTABLE_ENTITIES,
    TAGS,
    LINKS,
}

/** Fields that remain specific to each book in the batch editor. */
enum class PerBookMetadataField {
    TITLE,
    NUMBER,
    NUMBER_SORT,
    RELEASE_DATE,
    ISBN,
}

data class BatchAuthor(val name: String, val role: String)

data class BatchNotableEntity(val kind: String, val name: String)

data class BatchLink(val label: String, val url: String)

/**
 * Values and locks shared by every book in the selection.
 *
 * Disabled fields are deliberately left out of the PATCH. Enabling a field installs a locked value
 * by default, matching iOS BatchMetadataField; disabling and re-enabling retains an explicit unlock
 * choice. Empty text clears nullable metadata, while an empty list replaces the server's whole list.
 */
data class BookBatchSharedMetadata(
    val enabledFields: Set<BookBatchSharedField> = emptySet(),
    val locks: Map<BookBatchSharedField, Boolean> = emptyMap(),
    val summary: String = "",
    val releaseDate: String = "",
    val isbn: String = "",
    val authors: List<BatchAuthor> = emptyList(),
    val notableEntities: List<BatchNotableEntity> = emptyList(),
    val tags: List<String> = emptyList(),
    val links: List<BatchLink> = emptyList(),
) {
    fun locked(field: BookBatchSharedField): Boolean = locks[field] ?: true

    fun withFieldEnabled(field: BookBatchSharedField, enabled: Boolean): BookBatchSharedMetadata = copy(
        enabledFields = if (enabled) enabledFields + field else enabledFields - field,
        locks = if (enabled && field !in locks) locks + (field to true) else locks,
    )

    fun withLock(field: BookBatchSharedField, locked: Boolean): BookBatchSharedMetadata =
        copy(locks = locks + (field to locked))
}

/**
 * A loaded per-book baseline plus the user's edits. The parent owns loading these rows; the sheet
 * only owns dirty/touched state. Editing a value marks it dirty and auto-locks it, whereas touching
 * only its lock submits no value (the same distinction as iOS BookBatchMetadataRowEditor).
 */
data class BookBatchMetadataRow(
    val id: String,
    val title: String,
    val number: String = "",
    val numberSort: String = "",
    val releaseDate: String = "",
    val isbn: String = "",
    val titleLocked: Boolean = false,
    val numberLocked: Boolean = false,
    val numberSortLocked: Boolean = false,
    val releaseDateLocked: Boolean = false,
    val isbnLocked: Boolean = false,
    val dirtyFields: Set<PerBookMetadataField> = emptySet(),
    val touchedLocks: Set<PerBookMetadataField> = emptySet(),
) {
    fun withEditedValue(field: PerBookMetadataField, value: String): BookBatchMetadataRow {
        val edited = when (field) {
            PerBookMetadataField.TITLE -> copy(title = value, titleLocked = true)
            PerBookMetadataField.NUMBER -> copy(number = value, numberLocked = true)
            PerBookMetadataField.NUMBER_SORT -> copy(numberSort = value, numberSortLocked = true)
            PerBookMetadataField.RELEASE_DATE -> copy(releaseDate = value, releaseDateLocked = true)
            PerBookMetadataField.ISBN -> copy(isbn = value, isbnLocked = true)
        }
        return edited.copy(dirtyFields = dirtyFields + field)
    }

    fun withTouchedLock(field: PerBookMetadataField, locked: Boolean): BookBatchMetadataRow {
        val edited = when (field) {
            PerBookMetadataField.TITLE -> copy(titleLocked = locked)
            PerBookMetadataField.NUMBER -> copy(numberLocked = locked)
            PerBookMetadataField.NUMBER_SORT -> copy(numberSortLocked = locked)
            PerBookMetadataField.RELEASE_DATE -> copy(releaseDateLocked = locked)
            PerBookMetadataField.ISBN -> copy(isbnLocked = locked)
        }
        return edited.copy(touchedLocks = touchedLocks + field)
    }

    /** iOS's Copy Sort to Number command: a number edit, including its automatic lock. */
    fun copyNumberSortToNumber(): BookBatchMetadataRow = copy(
        number = numberSort,
        numberLocked = true,
        dirtyFields = dirtyFields + PerBookMetadataField.NUMBER,
    )

    /**
     * Returns null instead of replacing malformed input with zero. A blank baseline follows iOS and
     * starts at zero; the increment/decrement buttons therefore cannot silently corrupt a typed value.
     */
    fun shiftedNumberSort(delta: Double): BookBatchMetadataRow? {
        if (!delta.isFinite()) return null
        val trimmed = numberSort.trim()
        val current = if (trimmed.isEmpty()) 0.0 else trimmed.toDoubleOrNull() ?: return null
        if (!current.isFinite()) return null
        val shifted = current + delta
        if (!shifted.isFinite() || !shifted.toFloat().isFinite()) return null
        return copy(
            numberSort = BigDecimal.valueOf(shifted).stripTrailingZeros().toPlainString(),
            numberSortLocked = true,
            dirtyFields = dirtyFields + PerBookMetadataField.NUMBER_SORT,
        )
    }
}

/**
 * Builds one wire body for every selected id, including an empty body for an unchanged loaded row.
 * Callers must filter empty values before executing requests; [BookBatchEditSheet] does so before its callback.
 * Per-book values and locks are applied after shared fields, so per-book release date/ISBN wins.
 */
fun buildBookBatchMetadataBodies(
    shared: BookBatchSharedMetadata,
    rows: List<BookBatchMetadataRow>,
    selectedBookIds: List<String> = rows.map { it.id },
): Map<String, JsonObject> {
    val result = linkedMapOf<String, JsonObject>()
    val rowsById = rows.associateBy { it.id }
    selectedBookIds.forEach { id ->
        // A missing baseline disables only per-book fields. Shared fields still target this selected id,
        // matching BookBatchEditSheet.makeMetadataBodies on iOS.
        val row = rowsById[id] ?: BookBatchMetadataRow(id = id, title = "")
        var dto = shared.toBookUpdateDto()
        val cleared = shared.clearedBookFields().toMutableSet()

        (row.dirtyFields + row.touchedLocks).forEach { field ->
            when (field) {
                PerBookMetadataField.TITLE -> dto = dto.copy(
                    title = row.title.trim().takeIf { PerBookMetadataField.TITLE in row.dirtyFields }
                        ?: dto.title,
                    titleLock = row.titleLocked,
                )

                PerBookMetadataField.NUMBER -> dto = dto.copy(
                    number = row.number.trim().takeIf { PerBookMetadataField.NUMBER in row.dirtyFields }
                        ?: dto.number,
                    numberLock = row.numberLocked,
                )

                PerBookMetadataField.NUMBER_SORT -> dto = dto.copy(
                    numberSort = if (PerBookMetadataField.NUMBER_SORT in row.dirtyFields) {
                        requireFiniteNumberSort(row.numberSort)
                    } else {
                        dto.numberSort
                    },
                    numberSortLock = row.numberSortLocked,
                )

                PerBookMetadataField.RELEASE_DATE -> {
                    if (PerBookMetadataField.RELEASE_DATE in row.dirtyFields) {
                        val value = row.releaseDate.trim()
                        dto = dto.copy(releaseDate = value.ifEmpty { null })
                        if (value.isEmpty()) cleared += "releaseDate" else cleared -= "releaseDate"
                    }
                    dto = dto.copy(releaseDateLock = row.releaseDateLocked)
                }

                PerBookMetadataField.ISBN -> {
                    if (PerBookMetadataField.ISBN in row.dirtyFields) {
                        val value = row.isbn.trim()
                        dto = dto.copy(isbn = value.ifEmpty { null })
                        if (value.isEmpty()) cleared += "isbn" else cleared -= "isbn"
                    }
                    dto = dto.copy(isbnLock = row.isbnLocked)
                }
            }
        }
        result[id] = dto.toPatchJson(cleared)
    }
    return result
}

private fun BookBatchSharedMetadata.toBookUpdateDto(): BookMetadataUpdateDto = BookMetadataUpdateDto(
    summary = summary.trim().takeIf { BookBatchSharedField.SUMMARY in enabledFields && it.isNotEmpty() },
    summaryLock = locked(BookBatchSharedField.SUMMARY)
        .takeIf { BookBatchSharedField.SUMMARY in enabledFields },
    releaseDate = releaseDate.trim()
        .takeIf { BookBatchSharedField.RELEASE_DATE in enabledFields && it.isNotEmpty() },
    releaseDateLock = locked(BookBatchSharedField.RELEASE_DATE)
        .takeIf { BookBatchSharedField.RELEASE_DATE in enabledFields },
    isbn = isbn.trim().takeIf { BookBatchSharedField.ISBN in enabledFields && it.isNotEmpty() },
    isbnLock = locked(BookBatchSharedField.ISBN).takeIf { BookBatchSharedField.ISBN in enabledFields },
    authors = authors.map { AuthorUpdateDto(name = it.name, role = it.role) }
        .takeIf { BookBatchSharedField.AUTHORS in enabledFields },
    authorsLock = locked(BookBatchSharedField.AUTHORS).takeIf { BookBatchSharedField.AUTHORS in enabledFields },
    notableEntities = notableEntities.map { NotableEntityUpdateDto(kind = it.kind, name = it.name) }
        .takeIf { BookBatchSharedField.NOTABLE_ENTITIES in enabledFields },
    notableEntitiesLock = locked(BookBatchSharedField.NOTABLE_ENTITIES)
        .takeIf { BookBatchSharedField.NOTABLE_ENTITIES in enabledFields },
    tags = tags.toSet().takeIf { BookBatchSharedField.TAGS in enabledFields },
    tagsLock = locked(BookBatchSharedField.TAGS).takeIf { BookBatchSharedField.TAGS in enabledFields },
    links = links.map { WebLinkUpdateDto(label = it.label, url = it.url) }
        .takeIf { BookBatchSharedField.LINKS in enabledFields },
    linksLock = locked(BookBatchSharedField.LINKS).takeIf { BookBatchSharedField.LINKS in enabledFields },
)

private fun BookBatchSharedMetadata.clearedBookFields(): Set<String> = buildSet {
    if (BookBatchSharedField.SUMMARY in enabledFields && summary.trim().isEmpty()) add("summary")
    if (BookBatchSharedField.RELEASE_DATE in enabledFields && releaseDate.trim().isEmpty()) add("releaseDate")
    if (BookBatchSharedField.ISBN in enabledFields && isbn.trim().isEmpty()) add("isbn")
}

/** DTO numberSort is a Float, so both syntax and the finite wire value are checked here. */
internal fun requireFiniteNumberSort(value: String): Float {
    val parsed = value.trim().toFloatOrNull()
    require(parsed != null && parsed.isFinite()) { "numberSort must be finite" }
    return parsed
}
