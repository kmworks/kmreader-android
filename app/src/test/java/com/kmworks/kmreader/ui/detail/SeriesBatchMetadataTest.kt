package com.kmworks.kmreader.ui.detail

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesBatchMetadataTest {

    @Test
    fun `no enabled fields means no request body`() {
        assertNull(buildSeriesBatchMetadataBody(SeriesBatchMetadata()))
    }

    @Test
    fun `nullableFieldsAndNotSetDirectionAreExplicitNulls`() {
        val body = buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(
                    SeriesBatchSharedField.STATUS,
                    SeriesBatchSharedField.READING_DIRECTION,
                    SeriesBatchSharedField.PUBLISHER,
                    SeriesBatchSharedField.LANGUAGE,
                    SeriesBatchSharedField.AGE_RATING,
                ),
                status = "HIATUS",
                readingDirection = null,
                publisher = "  Publisher  ",
                language = " ",
                ageRating = "",
            ),
        )!!

        assertEquals(JsonPrimitive("HIATUS"), body["status"])
        assertEquals(JsonNull, body["readingDirection"])
        assertEquals(JsonPrimitive("Publisher"), body["publisher"])
        assertEquals(JsonNull, body["language"])
        assertEquals(JsonNull, body["ageRating"])
        assertEquals(JsonPrimitive(true), body["statusLock"])
        assertEquals(JsonPrimitive(true), body["readingDirectionLock"])
        assertEquals(JsonPrimitive(true), body["publisherLock"])
        assertEquals(JsonPrimitive(true), body["languageLock"])
        assertEquals(JsonPrimitive(true), body["ageRatingLock"])
        assertNull(body["title"])
        assertNull(body["summary"])
        assertNull(body["links"])
    }

    @Test
    fun `directionAgeRatingAndUnlocksUseConcreteValues`() {
        val body = buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(
                    SeriesBatchSharedField.READING_DIRECTION,
                    SeriesBatchSharedField.AGE_RATING,
                    SeriesBatchSharedField.PUBLISHER,
                ),
                locks = mapOf(SeriesBatchSharedField.AGE_RATING to false),
                readingDirection = "RIGHT_TO_LEFT",
                publisher = "",
                ageRating = " 16 ",
            ),
        )!!

        assertEquals(JsonPrimitive("RIGHT_TO_LEFT"), body["readingDirection"])
        assertEquals(JsonPrimitive(16), body["ageRating"])
        assertEquals(JsonPrimitive(false), body["ageRatingLock"])
        // iOS/kmweb preserve an empty publisher as a string, unlike nullable language/age rating.
        assertEquals(JsonPrimitive(""), body["publisher"])
    }

    @Test
    fun `emptyListsReplaceAllAndPopulatedListsAreUnique`() {
        val emptyBody = buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(
                    SeriesBatchSharedField.GENRES,
                    SeriesBatchSharedField.TAGS,
                    SeriesBatchSharedField.SHARING_LABELS,
                ),
            ),
        )!!
        assertEquals(JsonArray(emptyList()), emptyBody["genres"])
        assertEquals(JsonArray(emptyList()), emptyBody["tags"])
        assertEquals(JsonArray(emptyList()), emptyBody["sharingLabels"])

        val populatedBody = buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(
                    SeriesBatchSharedField.GENRES,
                    SeriesBatchSharedField.TAGS,
                    SeriesBatchSharedField.SHARING_LABELS,
                ),
                genres = listOf("Drama", "Drama", "Fantasy"),
                tags = listOf("favorite"),
                sharingLabels = listOf("family"),
            ),
        )!!
        assertEquals(JsonArray(listOf(JsonPrimitive("Drama"), JsonPrimitive("Fantasy"))), populatedBody["genres"])
        assertEquals(JsonArray(listOf(JsonPrimitive("favorite"))), populatedBody["tags"])
        assertEquals(JsonArray(listOf(JsonPrimitive("family"))), populatedBody["sharingLabels"])
    }

    @Test
    fun `disabledValuesAreOmittedEvenWhenLocksArePresent`() {
        val body = buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(SeriesBatchSharedField.STATUS),
                locks = mapOf(SeriesBatchSharedField.PUBLISHER to false),
                publisher = "Not submitted",
                genres = listOf("Not submitted"),
            ),
        )!!

        assertEquals(setOf("status", "statusLock"), body.keys)
    }

    @Test
    fun `ageRatingValidationOnlyRunsWhenFieldIsEnabled`() {
        val disabled = SeriesBatchMetadata(ageRating = "-1")
        val enabled = disabled.copy(enabledFields = setOf(SeriesBatchSharedField.AGE_RATING))

        assertTrue(validateSeriesBatchMetadata(disabled).isEmpty())
        assertEquals(MetadataValidationCode.AGE_RATING, validateSeriesBatchMetadata(enabled).single().code)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `builderRejectsInvalidEnabledAgeRating`() {
        buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(SeriesBatchSharedField.AGE_RATING),
                ageRating = "1.5",
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `builderRejectsUnknownStatus`() {
        buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(SeriesBatchSharedField.STATUS),
                status = "UNKNOWN",
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `builderRejectsUnknownDirectionButAllowsNull`() {
        buildSeriesBatchMetadataBody(
            SeriesBatchMetadata(
                enabledFields = setOf(SeriesBatchSharedField.READING_DIRECTION),
                readingDirection = "DIAGONAL",
            ),
        )
    }
}
