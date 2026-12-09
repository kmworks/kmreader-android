package com.kmworks.kmreader.ui.components

import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailFormattingTest {

    @Test
    fun offsetTimestampUsesDeviceLocalMediumDate() {
        assertEquals(
            "Jan 2, 2024",
            formatDetailDate("2024-01-01T23:30:00-05:00", Locale.US, ZoneId.of("UTC")),
        )
    }

    @Test
    fun plainLocalDateDoesNotShiftAcrossTimeZones() {
        assertEquals(
            "Mar 5, 2024",
            formatDetailDate("2024-03-05", Locale.US, ZoneId.of("UTC")),
        )
    }

    @Test
    fun malformedServerValueRemainsVerbatim() {
        assertEquals(
            "not-a-date",
            formatDetailDate("not-a-date", Locale.US, ZoneId.of("UTC")),
        )
    }
}
