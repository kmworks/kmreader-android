package com.kmworks.kmreader.ui.detail

import com.kmworks.kmreader.core.api.model.SeriesMetadataUpdateDto
import com.kmworks.kmreader.core.data.toPatchJson
import kotlinx.serialization.json.JsonObject

/** The exact shared series field set exposed by kmweb and iOS SeriesBatchEditSheet (PR #1343). */
enum class SeriesBatchSharedField {
    STATUS,
    READING_DIRECTION,
    PUBLISHER,
    LANGUAGE,
    AGE_RATING,
    GENRES,
    TAGS,
    SHARING_LABELS,
}

/**
 * Shared series edit state. A null reading direction is the UI's Not Set choice and must be encoded
 * as JSON null, not omitted. Locks default to true when a field is enabled, matching iOS.
 */
data class SeriesBatchMetadata(
    val enabledFields: Set<SeriesBatchSharedField> = emptySet(),
    val locks: Map<SeriesBatchSharedField, Boolean> = emptyMap(),
    val status: String = "ONGOING",
    val readingDirection: String? = null,
    val publisher: String = "",
    val language: String = "",
    val ageRating: String = "",
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val sharingLabels: List<String> = emptyList(),
) {
    fun locked(field: SeriesBatchSharedField): Boolean = locks[field] ?: true

    fun withFieldEnabled(field: SeriesBatchSharedField, enabled: Boolean): SeriesBatchMetadata = copy(
        enabledFields = if (enabled) enabledFields + field else enabledFields - field,
        locks = if (enabled && field !in locks) locks + (field to true) else locks,
    )

    fun withLock(field: SeriesBatchSharedField, locked: Boolean): SeriesBatchMetadata =
        copy(locks = locks + (field to locked))
}

/** Returns null for no enabled fields so the caller cannot accidentally issue an empty PATCH. */
fun buildSeriesBatchMetadataBody(shared: SeriesBatchMetadata): JsonObject? {
    if (shared.enabledFields.isEmpty()) return null

    val status = SeriesMetadataUpdateDto.Status.entries.firstOrNull { it.value == shared.status }
    val direction = SeriesMetadataUpdateDto.ReadingDirection.entries
        .firstOrNull { it.value == shared.readingDirection }
    if (SeriesBatchSharedField.STATUS in shared.enabledFields) {
        require(status != null) { "Unknown series status" }
    }
    if (SeriesBatchSharedField.READING_DIRECTION in shared.enabledFields && shared.readingDirection != null) {
        require(direction != null) { "Unknown reading direction" }
    }

    val ageRatingText = shared.ageRating.trim()
    if (SeriesBatchSharedField.AGE_RATING in shared.enabledFields) {
        require(isValidAgeRatingOrEmpty(ageRatingText)) { "ageRating must be a non-negative integer or empty" }
    }
    val dto = SeriesMetadataUpdateDto(
        status = status.takeIf { SeriesBatchSharedField.STATUS in shared.enabledFields },
        statusLock = shared.locked(SeriesBatchSharedField.STATUS)
            .takeIf { SeriesBatchSharedField.STATUS in shared.enabledFields },
        readingDirection = direction.takeIf { SeriesBatchSharedField.READING_DIRECTION in shared.enabledFields },
        readingDirectionLock = shared.locked(SeriesBatchSharedField.READING_DIRECTION)
            .takeIf { SeriesBatchSharedField.READING_DIRECTION in shared.enabledFields },
        // iOS deliberately sends an empty publisher string; only language/age rating clear as null.
        publisher = shared.publisher.trim()
            .takeIf { SeriesBatchSharedField.PUBLISHER in shared.enabledFields },
        publisherLock = shared.locked(SeriesBatchSharedField.PUBLISHER)
            .takeIf { SeriesBatchSharedField.PUBLISHER in shared.enabledFields },
        language = shared.language.trim()
            .takeIf { SeriesBatchSharedField.LANGUAGE in shared.enabledFields && it.isNotEmpty() },
        languageLock = shared.locked(SeriesBatchSharedField.LANGUAGE)
            .takeIf { SeriesBatchSharedField.LANGUAGE in shared.enabledFields },
        ageRating = ageRatingText.toIntOrNull()
            .takeIf { SeriesBatchSharedField.AGE_RATING in shared.enabledFields && ageRatingText.isNotEmpty() },
        ageRatingLock = shared.locked(SeriesBatchSharedField.AGE_RATING)
            .takeIf { SeriesBatchSharedField.AGE_RATING in shared.enabledFields },
        genres = shared.genres.toSet().takeIf { SeriesBatchSharedField.GENRES in shared.enabledFields },
        genresLock = shared.locked(SeriesBatchSharedField.GENRES)
            .takeIf { SeriesBatchSharedField.GENRES in shared.enabledFields },
        tags = shared.tags.toSet().takeIf { SeriesBatchSharedField.TAGS in shared.enabledFields },
        tagsLock = shared.locked(SeriesBatchSharedField.TAGS)
            .takeIf { SeriesBatchSharedField.TAGS in shared.enabledFields },
        sharingLabels = shared.sharingLabels.toSet()
            .takeIf { SeriesBatchSharedField.SHARING_LABELS in shared.enabledFields },
        sharingLabelsLock = shared.locked(SeriesBatchSharedField.SHARING_LABELS)
            .takeIf { SeriesBatchSharedField.SHARING_LABELS in shared.enabledFields },
    )
    val cleared = buildSet {
        if (SeriesBatchSharedField.READING_DIRECTION in shared.enabledFields &&
            shared.readingDirection == null
        ) {
            add("readingDirection")
        }
        if (SeriesBatchSharedField.LANGUAGE in shared.enabledFields && shared.language.trim().isEmpty()) {
            add("language")
        }
        if (SeriesBatchSharedField.AGE_RATING in shared.enabledFields && ageRatingText.isEmpty()) {
            add("ageRating")
        }
    }
    return dto.toPatchJson(cleared)
}
