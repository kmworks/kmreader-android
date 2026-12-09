package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.TriState
import com.kmworks.kmreader.data.defaultBrowseOptions
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the wire contract shared by detail overlays and SmartList's page-level filter body. */
class BrowseConditionContractTest {

    @Test
    fun ageRatingUsesNumericValue() {
        assertEquals(
            """{"ageRating":{"operator":"is","value":16}}""",
            ageRatingCondition("16").toString(),
        )
    }

    @Test
    fun releaseYearUsesClosedCalendarInterval() {
        assertEquals(
            """{"allOf":[{"releaseDate":{"operator":"after","dateTime":"1964-12-31T12:00:00Z"}},{"releaseDate":{"operator":"before","dateTime":"1966-01-01T12:00:00Z"}}]}""",
            releaseYearCondition(1965).toString(),
        )
    }

    @Test
    fun scopedConditionIsAlwaysAndedWithOverlay() {
        val overlay = SmartListFilterMapper.searchDocument(
            contentType = BrowseContentType.Books,
            options = defaultBrowseOptions(BrowseContentType.Books).copy(oneshot = TriState.Include),
            libraryIds = emptyList(),
            fullTextSearch = "",
        )["condition"]!!.jsonObject

        assertEquals(
            """{"allOf":[{"seriesId":{"operator":"is","value":"series-1"}},{"oneShot":{"operator":"isTrue"}}]}""",
            combinedCondition(listOf(leafCondition("seriesId", "is", "series-1"), overlay)).toString(),
        )
    }

    @Test
    fun defaultSmartListOverlayDoesNotReplaceStoredFullText() {
        val overlay = SmartListFilterMapper.searchDocument(
            contentType = BrowseContentType.Series,
            options = defaultBrowseOptions(BrowseContentType.Series),
            libraryIds = emptyList(),
            fullTextSearch = "",
        )

        assertTrue(overlay.isEmpty())
        assertFalse("fullTextSearch" in overlay)
    }
}
