package com.kmworks.kmreader.ui.detail

import java.net.URI
import java.time.LocalDate

private val isoDateShape = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

/**
 * Komga parses the release date as a `LocalDate`: a value that is not `yyyy-MM-dd` fails the whole
 * PATCH with a 400. Checking the shape separately keeps LocalDate's useful calendar validation while
 * rejecting loose one-digit month/day input.
 */
internal fun isIsoLocalDate(text: String): Boolean {
    val trimmed = text.trim()
    return isoDateShape.matches(trimmed) && runCatching { LocalDate.parse(trimmed) }.isSuccess
}

/** Batch editors use an empty release date to clear the value. */
internal fun isValidIsoDateOrEmpty(text: String): Boolean = text.trim().isEmpty() || isIsoLocalDate(text)

/**
 * ISBN-13 validation after removing the customary hyphen/whitespace separators. Unlike simply
 * filtering digits (which would silently ignore an X or arbitrary letters), every remaining input
 * character must be a digit. Empty input is the explicit clear operation.
 */
internal fun isValidIsbn13OrEmpty(value: String): Boolean {
    if (value.trim().isEmpty()) return true
    if (value.any { it !in '0'..'9' && it != '-' && !it.isWhitespace() }) return false
    val digits = value.filter { it in '0'..'9' }
    if (digits.length != 13 || (!digits.startsWith("978") && !digits.startsWith("979"))) return false
    val checksum = digits.mapIndexed { index, character ->
        character.digitToInt() * if (index % 2 == 0) 1 else 3
    }.sum()
    return checksum % 10 == 0
}

/**
 * A metadata link needs a real scheme and something after it. HTTP(S) additionally needs a host so
 * `https://` cannot pass merely because its scheme-specific slashes are non-empty.
 */
internal fun isValidMetadataLink(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return false
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.takeIf { it.isNotBlank() } ?: return false
    val target = uri.rawSchemeSpecificPart?.takeIf { it.isNotBlank() } ?: return false
    if (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)) {
        return !uri.host.isNullOrBlank()
    }
    return if (target.startsWith("//")) {
        target.substring(2).any { it != '/' && it != '?' && it != '#' }
    } else {
        target.isNotBlank()
    }
}

internal fun isValidFiniteNumberSort(value: String): Boolean =
    value.trim().toFloatOrNull()?.isFinite() == true

internal fun isValidAgeRatingOrEmpty(value: String): Boolean {
    val trimmed = value.trim()
    return trimmed.isEmpty() || trimmed.toIntOrNull()?.let { it >= 0 } == true
}

internal enum class MetadataValidationCode {
    RELEASE_DATE,
    ISBN,
    LINK,
    TITLE,
    NUMBER,
    NUMBER_SORT,
    AGE_RATING,
}

internal data class MetadataValidationIssue(
    val code: MetadataValidationCode,
    val bookId: String? = null,
)

/** Validation gate mirroring iOS BookBatchEditSheet.validate: only submitted fields are checked. */
internal fun validateBookBatchMetadata(
    shared: BookBatchSharedMetadata,
    rows: List<BookBatchMetadataRow>,
): List<MetadataValidationIssue> = buildList {
    if (BookBatchSharedField.RELEASE_DATE in shared.enabledFields &&
        !isValidIsoDateOrEmpty(shared.releaseDate)
    ) {
        add(MetadataValidationIssue(MetadataValidationCode.RELEASE_DATE))
    }
    if (BookBatchSharedField.ISBN in shared.enabledFields && !isValidIsbn13OrEmpty(shared.isbn)) {
        add(MetadataValidationIssue(MetadataValidationCode.ISBN))
    }
    if (BookBatchSharedField.LINKS in shared.enabledFields) {
        shared.links.forEach { link ->
            if (!isValidMetadataLink(link.url)) add(MetadataValidationIssue(MetadataValidationCode.LINK))
        }
    }
    rows.forEach { row ->
        row.dirtyFields.forEach { field ->
            val valid = when (field) {
                PerBookMetadataField.TITLE -> row.title.isNotBlank()
                PerBookMetadataField.NUMBER -> row.number.isNotBlank()
                PerBookMetadataField.NUMBER_SORT -> isValidFiniteNumberSort(row.numberSort)
                PerBookMetadataField.RELEASE_DATE -> isValidIsoDateOrEmpty(row.releaseDate)
                PerBookMetadataField.ISBN -> isValidIsbn13OrEmpty(row.isbn)
            }
            if (!valid) {
                val code = when (field) {
                    PerBookMetadataField.TITLE -> MetadataValidationCode.TITLE
                    PerBookMetadataField.NUMBER -> MetadataValidationCode.NUMBER
                    PerBookMetadataField.NUMBER_SORT -> MetadataValidationCode.NUMBER_SORT
                    PerBookMetadataField.RELEASE_DATE -> MetadataValidationCode.RELEASE_DATE
                    PerBookMetadataField.ISBN -> MetadataValidationCode.ISBN
                }
                add(MetadataValidationIssue(code, row.id))
            }
        }
    }
}

internal fun validateSeriesBatchMetadata(shared: SeriesBatchMetadata): List<MetadataValidationIssue> =
    if (SeriesBatchSharedField.AGE_RATING in shared.enabledFields &&
        !isValidAgeRatingOrEmpty(shared.ageRating)
    ) {
        listOf(MetadataValidationIssue(MetadataValidationCode.AGE_RATING))
    } else {
        emptyList()
    }
