package com.kmworks.kmreader.ui.detail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure validation gates shared by the single and batch metadata editors. */
class MetadataValidationTest {

    @Test
    fun acceptsFullIsoDate() {
        assertTrue(isIsoLocalDate("2024-01-05"))
        assertTrue(isIsoLocalDate("1999-12-31"))
        assertTrue(isIsoLocalDate(" 2024-06-30 "))
        assertTrue(isIsoLocalDate("2024-02-29"))
    }

    @Test
    fun rejectsLocalizedOrLooseFormats() {
        assertFalse(isIsoLocalDate("2024/1/5"))
        assertFalse(isIsoLocalDate("05.01.2024"))
        assertFalse(isIsoLocalDate("2024-1-5"))
        assertFalse(isIsoLocalDate("Jan 5, 2024"))
        assertFalse(isIsoLocalDate("20240105"))
        assertFalse(isIsoLocalDate("+2024-01-05"))
        assertFalse(isIsoLocalDate("２０２４-01-05"))
    }

    @Test
    fun rejectsImpossibleCalendarDates() {
        assertFalse(isIsoLocalDate("2023-02-30"))
        assertFalse(isIsoLocalDate("2023-02-29"))
        assertFalse(isIsoLocalDate("2024-13-01"))
        assertFalse(isIsoLocalDate("2024-00-10"))
    }

    @Test
    fun rejectsDateWithTimeSuffix() {
        assertFalse(isIsoLocalDate("2024-01-05T10:00:00"))
    }

    @Test
    fun batchDateAllowsOnlyEmptyOrStrictDate() {
        assertTrue(isValidIsoDateOrEmpty(""))
        assertTrue(isValidIsoDateOrEmpty("   "))
        assertTrue(isValidIsoDateOrEmpty("2024-02-29"))
        assertFalse(isValidIsoDateOrEmpty("2023-02-29"))
        assertFalse(isValidIsoDateOrEmpty("2024-2-09"))
    }

    @Test
    fun acceptsIsbn13WithPrefixesSeparatorsAndChecksum() {
        assertTrue(isValidIsbn13OrEmpty("9780306406157"))
        assertTrue(isValidIsbn13OrEmpty("978-0-306-40615-7"))
        assertTrue(isValidIsbn13OrEmpty("978 0 306 40615 7"))
        assertTrue(isValidIsbn13OrEmpty("9791090636071"))
        assertTrue(isValidIsbn13OrEmpty(" 979-10-90636-07-1 "))
    }

    @Test
    fun isbnAllowsEmptyAsExplicitClear() {
        assertTrue(isValidIsbn13OrEmpty(""))
        assertTrue(isValidIsbn13OrEmpty("  \t "))
    }

    @Test
    fun rejectsMalformedIsbnInsteadOfDiscardingNonDigits() {
        assertFalse(isValidIsbn13OrEmpty("9780306406158"))
        assertFalse(isValidIsbn13OrEmpty("9770306406157"))
        assertFalse(isValidIsbn13OrEmpty("0306406157"))
        assertFalse(isValidIsbn13OrEmpty("978030640615"))
        assertFalse(isValidIsbn13OrEmpty("97803064061571"))
        assertFalse(isValidIsbn13OrEmpty("978030640615X"))
        assertFalse(isValidIsbn13OrEmpty("ISBN 9780306406157"))
        assertFalse(isValidIsbn13OrEmpty("978abc0306406157"))
        assertFalse(isValidIsbn13OrEmpty("---"))
    }

    @Test
    fun linksRequireSchemeAndTarget() {
        assertTrue(isValidMetadataLink("https://example.com/book"))
        assertTrue(isValidMetadataLink("http://localhost:8080"))
        assertTrue(isValidMetadataLink("mailto:reader@example.com"))
        assertTrue(isValidMetadataLink("komga://book/abc"))
        assertFalse(isValidMetadataLink("example.com/book"))
        assertFalse(isValidMetadataLink(""))
        assertFalse(isValidMetadataLink("mailto:"))
        assertFalse(isValidMetadataLink("https://"))
        assertFalse(isValidMetadataLink("https://exa mple.com"))
        assertFalse(isValidMetadataLink("://example.com"))
    }

    @Test
    fun numberSortMustBeFinite() {
        assertTrue(isValidFiniteNumberSort("0"))
        assertTrue(isValidFiniteNumberSort(" -12.50 "))
        assertTrue(isValidFiniteNumberSort("1e3"))
        assertFalse(isValidFiniteNumberSort(""))
        assertFalse(isValidFiniteNumberSort("abc"))
        assertFalse(isValidFiniteNumberSort("NaN"))
        assertFalse(isValidFiniteNumberSort("Infinity"))
        assertFalse(isValidFiniteNumberSort("-Infinity"))
        assertFalse(isValidFiniteNumberSort("1e100"))
    }

    @Test
    fun ageRatingIsNonNegativeIntegerOrEmpty() {
        assertTrue(isValidAgeRatingOrEmpty(""))
        assertTrue(isValidAgeRatingOrEmpty("   "))
        assertTrue(isValidAgeRatingOrEmpty("0"))
        assertTrue(isValidAgeRatingOrEmpty(" 18 "))
        assertTrue(isValidAgeRatingOrEmpty("+12"))
        assertFalse(isValidAgeRatingOrEmpty("-1"))
        assertFalse(isValidAgeRatingOrEmpty("1.5"))
        assertFalse(isValidAgeRatingOrEmpty("teen"))
        assertFalse(isValidAgeRatingOrEmpty("2147483648"))
    }
}
