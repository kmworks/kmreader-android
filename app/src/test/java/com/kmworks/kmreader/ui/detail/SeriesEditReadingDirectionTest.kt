package com.kmworks.kmreader.ui.detail

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesEditReadingDirectionTest {

    @Test
    fun `an unchanged unset direction is not written by another edit`() {
        val body = patch(initial = values(""), direction = "", locked = false)

        assertFalse(body?.containsKey("readingDirection") == true)
        assertFalse(body?.containsKey("readingDirectionLock") == true)
    }

    @Test
    fun `not set clears an existing direction as explicit null`() {
        val body = patch(initial = values("LEFT_TO_RIGHT"), direction = "", locked = false)

        assertTrue(body?.get("readingDirection") is JsonNull)
        assertFalse(body?.containsKey("readingDirectionLock") == true)
    }

    @Test
    fun `an unset but locked server value can be unlocked`() {
        val body = patch(initial = values("", locked = true), direction = "", locked = false)

        assertFalse(body?.containsKey("readingDirection") == true)
        assertEquals(false, body?.get("readingDirectionLock")?.jsonPrimitive?.boolean)
    }

    @Test
    fun `locking not set is ignored`() {
        val body = patch(initial = values(""), direction = "", locked = true)

        assertFalse(body?.containsKey("readingDirection") == true)
        assertFalse(body?.containsKey("readingDirectionLock") == true)
    }

    @Test
    fun `choosing a direction sends its value and lock`() {
        val body = patch(initial = values(""), direction = "RIGHT_TO_LEFT", locked = true)

        assertEquals("RIGHT_TO_LEFT", body?.get("readingDirection")?.jsonPrimitive?.content)
        assertEquals(true, body?.get("readingDirectionLock")?.jsonPrimitive?.boolean)
    }

    private fun values(direction: String, locked: Boolean = false) = SeriesEditValues(
        title = "Title",
        titleSort = "Title",
        summary = "Summary",
        status = "ONGOING",
        readingDirection = direction,
        language = "",
        publisher = "",
        ageRating = "",
        totalBookCount = "",
        genres = emptyList(),
        tags = emptyList(),
        links = emptyList(),
        alternateTitles = emptyList(),
        sharingLabels = emptyList(),
        locks = SeriesEditLocks(readingDirectionLock = locked),
    )

    private fun patch(
        initial: SeriesEditValues,
        direction: String,
        locked: Boolean,
    ) = buildSeriesPatchBody(
        initial = initial,
        title = initial.title,
        titleLocked = false,
        titleSort = initial.titleSort,
        titleSortLocked = false,
        summary = "Changed",
        summaryLocked = false,
        publisher = initial.publisher,
        publisherLocked = false,
        language = initial.language,
        languageLocked = false,
        ageRating = initial.ageRating,
        ageRatingLocked = false,
        totalBookCount = initial.totalBookCount,
        totalBookCountLocked = false,
        status = initial.status,
        statusLocked = false,
        readingDirection = direction,
        readingDirectionLocked = locked,
        genres = initial.genres,
        genresLocked = false,
        tags = initial.tags,
        tagsLocked = false,
        links = initial.links,
        linksLocked = false,
        alternateTitles = initial.alternateTitles,
        alternateTitlesLocked = false,
        sharingLabels = initial.sharingLabels,
        sharingLabelsLocked = false,
    )
}
