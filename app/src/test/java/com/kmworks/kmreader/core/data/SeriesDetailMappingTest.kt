package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.BookMetadataAggregationDto
import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.api.model.SeriesMetadataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesDetailMappingTest {

    @Test
    fun detailModelRetainsAggregatedDisplayMetadata() {
        val dto = SeriesDto(
            id = "series-detail-mapping-test",
            booksMetadata = BookMetadataAggregationDto(
                releaseDate = "2019-07-01",
                summary = "Aggregated summary",
                summaryNumber = "4",
                tags = setOf("Book-only", "Shared"),
            ),
            metadata = SeriesMetadataDto(summary = "", tags = setOf("Shared", "Series-only")),
        )

        val series = dto.toUiSeries()

        assertEquals("2019-07-01", series.releaseDate)
        assertEquals(2019, series.releaseYear)
        assertEquals("Aggregated summary", series.booksSummary)
        assertEquals("4", series.booksSummaryNumber)
        assertEquals(setOf("Book-only", "Shared"), series.bookTags.toSet())
        assertNull(series.summary)
    }
}
