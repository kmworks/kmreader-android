package com.kmworks.kmreader.ui.detail

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookBatchMetadataTest {

    @Test
    fun `unchanged rows produce one empty body per id`() {
        val bodies = buildBookBatchMetadataBodies(
            shared = BookBatchSharedMetadata(),
            rows = listOf(
                BookBatchMetadataRow(id = "b1", title = "One"),
                BookBatchMetadataRow(id = "b2", title = "Two"),
            ),
        )

        assertEquals(setOf("b1", "b2"), bodies.keys)
        assertTrue(bodies.getValue("b1").isEmpty())
        assertTrue(bodies.getValue("b2").isEmpty())
    }

    @Test
    fun `shared fields still target selected ids whose baseline failed to load`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(BookBatchSharedField.SUMMARY),
            summary = "Shared",
        )
        val loaded = BookBatchMetadataRow(id = "loaded", title = "Loaded")

        val bodies = buildBookBatchMetadataBodies(
            shared,
            rows = listOf(loaded),
            selectedBookIds = listOf("loaded", "failed"),
        )

        assertEquals(setOf("loaded", "failed"), bodies.keys)
        assertEquals(JsonPrimitive("Shared"), bodies.getValue("failed")["summary"])
        assertEquals(JsonPrimitive(true), bodies.getValue("failed")["summaryLock"])
        assertNull(bodies.getValue("failed")["title"])
    }

    @Test
    fun `shared text is trimmed and empty nullable values are explicit nulls`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(
                BookBatchSharedField.SUMMARY,
                BookBatchSharedField.RELEASE_DATE,
                BookBatchSharedField.ISBN,
            ),
            summary = "  Shared summary  ",
            releaseDate = " ",
            isbn = "",
        )

        val body = singleBody(shared)

        assertEquals(JsonPrimitive("Shared summary"), body["summary"])
        assertEquals(JsonNull, body["releaseDate"])
        assertEquals(JsonNull, body["isbn"])
        assertEquals(JsonPrimitive(true), body["summaryLock"])
        assertEquals(JsonPrimitive(true), body["releaseDateLock"])
        assertEquals(JsonPrimitive(true), body["isbnLock"])
        assertNull(body["title"])
        assertNull(body["number"])
    }

    @Test
    fun `shared pair lists use their wire names and explicit locks`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(
                BookBatchSharedField.AUTHORS,
                BookBatchSharedField.NOTABLE_ENTITIES,
                BookBatchSharedField.TAGS,
                BookBatchSharedField.LINKS,
            ),
            locks = mapOf(BookBatchSharedField.TAGS to false),
            authors = listOf(BatchAuthor("Author", "writer")),
            notableEntities = listOf(BatchNotableEntity("character", "Ada")),
            tags = listOf("one", "two", "one"),
            links = listOf(BatchLink("Source", "https://example.com")),
        )

        val body = singleBody(shared)

        assertEquals(
            JsonArray(listOf(jsonObject("name" to JsonPrimitive("Author"), "role" to JsonPrimitive("writer")))),
            body["authors"],
        )
        assertEquals(
            JsonArray(listOf(jsonObject("kind" to JsonPrimitive("character"), "name" to JsonPrimitive("Ada")))),
            body["notableEntities"],
        )
        assertEquals(JsonArray(listOf(JsonPrimitive("one"), JsonPrimitive("two"))), body["tags"])
        assertEquals(
            JsonArray(
                listOf(jsonObject("label" to JsonPrimitive("Source"), "url" to JsonPrimitive("https://example.com"))),
            ),
            body["links"],
        )
        assertEquals(JsonPrimitive(false), body["tagsLock"])
        assertEquals(JsonPrimitive(true), body["authorsLock"])
    }

    @Test
    fun `enabled empty lists replace every existing entry`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(
                BookBatchSharedField.AUTHORS,
                BookBatchSharedField.NOTABLE_ENTITIES,
                BookBatchSharedField.TAGS,
                BookBatchSharedField.LINKS,
            ),
        )

        val body = singleBody(shared)

        assertEquals(JsonArray(emptyList()), body["authors"])
        assertEquals(JsonArray(emptyList()), body["notableEntities"])
        assertEquals(JsonArray(emptyList()), body["tags"])
        assertEquals(JsonArray(emptyList()), body["links"])
    }

    @Test
    fun `disabled values and locks stay omitted`() {
        val shared = BookBatchSharedMetadata(
            locks = mapOf(BookBatchSharedField.SUMMARY to false),
            summary = "Not submitted",
            tags = listOf("Not submitted"),
        )

        assertTrue(singleBody(shared).isEmpty())
    }

    @Test
    fun `dirty values auto lock and touched locks omit values`() {
        val row = BookBatchMetadataRow(id = "b1", title = "Old", number = "7", numberSort = "1")
            .withEditedValue(PerBookMetadataField.TITLE, "  New title  ")
            .withTouchedLock(PerBookMetadataField.NUMBER, false)
            .withEditedValue(PerBookMetadataField.NUMBER_SORT, "2.5")

        val body = buildBookBatchMetadataBodies(BookBatchSharedMetadata(), listOf(row)).getValue("b1")

        assertEquals(JsonPrimitive("New title"), body["title"])
        assertEquals(JsonPrimitive(true), body["titleLock"])
        assertNull(body["number"])
        assertEquals(JsonPrimitive(false), body["numberLock"])
        assertEquals(JsonPrimitive(2.5f), body["numberSort"])
        assertEquals(JsonPrimitive(true), body["numberSortLock"])
        assertNull(body["releaseDate"])
        assertNull(body["isbn"])
    }

    @Test
    fun `lock-only edits do not expose baseline content`() {
        val row = BookBatchMetadataRow(id = "b1", title = "Secret")
            .withTouchedLock(PerBookMetadataField.TITLE, true)

        val body = buildBookBatchMetadataBodies(BookBatchSharedMetadata(), listOf(row)).getValue("b1")

        assertEquals(jsonObject("titleLock" to JsonPrimitive(true)), body)
    }

    @Test
    fun `perBookReleaseDateAndIsbnOverrideSharedValuesIncludingClears`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(BookBatchSharedField.RELEASE_DATE, BookBatchSharedField.ISBN),
            releaseDate = "2020-01-01",
            isbn = "9780306406157",
        )
        val overridden = BookBatchMetadataRow(id = "b1", title = "One")
            .withEditedValue(PerBookMetadataField.RELEASE_DATE, "")
            .withEditedValue(PerBookMetadataField.ISBN, "9791090636071")
        val sharedOnly = BookBatchMetadataRow(id = "b2", title = "Two")

        val bodies = buildBookBatchMetadataBodies(shared, listOf(overridden, sharedOnly))

        assertEquals(JsonNull, bodies.getValue("b1")["releaseDate"])
        assertEquals(JsonPrimitive("9791090636071"), bodies.getValue("b1")["isbn"])
        assertEquals(JsonPrimitive("2020-01-01"), bodies.getValue("b2")["releaseDate"])
        assertEquals(JsonPrimitive("9780306406157"), bodies.getValue("b2")["isbn"])
    }

    @Test
    fun `nonEmptyPerBookValueRemovesSharedClearMarker`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(BookBatchSharedField.RELEASE_DATE),
            releaseDate = "",
        )
        val row = BookBatchMetadataRow(id = "b1", title = "One")
            .withEditedValue(PerBookMetadataField.RELEASE_DATE, "2024-02-29")

        val body = buildBookBatchMetadataBodies(shared, listOf(row)).getValue("b1")

        assertEquals(JsonPrimitive("2024-02-29"), body["releaseDate"])
    }

    @Test
    fun `enablingDefaultsToLockedAndRetainsExplicitUnlock`() {
        val field = BookBatchSharedField.SUMMARY
        val initiallyEnabled = BookBatchSharedMetadata().withFieldEnabled(field, true)
        val unlocked = initiallyEnabled.withLock(field, false)
        val reenabled = unlocked.withFieldEnabled(field, false).withFieldEnabled(field, true)

        assertTrue(initiallyEnabled.locked(field))
        assertFalse(reenabled.locked(field))
        assertEquals(JsonPrimitive(false), singleBody(reenabled)["summaryLock"])
    }

    @Test
    fun `copyAndShiftHelpersMarkOnlyTheirTargetDirtyAndLocked`() {
        val row = BookBatchMetadataRow(id = "b1", title = "One", number = "1", numberSort = "2.50")
        val copied = row.copyNumberSortToNumber()
        val incremented = copied.shiftedNumberSort(1.0)!!
        val decremented = incremented.shiftedNumberSort(-2.0)!!

        assertEquals("2.50", copied.number)
        assertTrue(copied.numberLocked)
        assertEquals(setOf(PerBookMetadataField.NUMBER), copied.dirtyFields)
        assertEquals("3.5", incremented.numberSort)
        assertTrue(incremented.numberSortLocked)
        assertEquals("1.5", decremented.numberSort)
    }

    @Test
    fun `shiftUsesZeroForBlankAndRejectsMalformedOrNonFiniteInput`() {
        val blank = BookBatchMetadataRow(id = "b1", title = "One", numberSort = "")
        val malformed = blank.copy(numberSort = "not-a-number")
        val nonFinite = blank.copy(numberSort = "NaN")

        assertEquals("1", blank.shiftedNumberSort(1.0)?.numberSort)
        assertNull(malformed.shiftedNumberSort(1.0))
        assertNull(nonFinite.shiftedNumberSort(1.0))
        assertNull(blank.shiftedNumberSort(Double.NaN))
        assertNull(blank.copy(numberSort = "3.4e38").shiftedNumberSort(3.4e38))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `builderRejectsNonFiniteDirtySortInsteadOfSendingZero`() {
        val row = BookBatchMetadataRow(id = "b1", title = "One")
            .withEditedValue(PerBookMetadataField.NUMBER_SORT, "NaN")
        buildBookBatchMetadataBodies(BookBatchSharedMetadata(), listOf(row))
    }

    @Test
    fun `validationChecksOnlyEnabledAndDirtyFields`() {
        val shared = BookBatchSharedMetadata(
            releaseDate = "bad-shared-value",
            isbn = "bad-isbn",
            links = listOf(BatchLink("Bad", "relative")),
        )
        val untouched = BookBatchMetadataRow(id = "b1", title = "", numberSort = "NaN", releaseDate = "bad")

        assertTrue(validateBookBatchMetadata(shared, listOf(untouched)).isEmpty())
    }

    @Test
    fun `validationReportsSharedAndPerBookFailuresWithRowId`() {
        val shared = BookBatchSharedMetadata(
            enabledFields = setOf(
                BookBatchSharedField.RELEASE_DATE,
                BookBatchSharedField.ISBN,
                BookBatchSharedField.LINKS,
            ),
            releaseDate = "2024-02-30",
            isbn = "9780306406158",
            links = listOf(BatchLink("Bad", "relative")),
        )
        val row = BookBatchMetadataRow(id = "b1", title = "One")
            .withEditedValue(PerBookMetadataField.TITLE, " ")
            .withEditedValue(PerBookMetadataField.NUMBER, "")
            .withEditedValue(PerBookMetadataField.NUMBER_SORT, "Infinity")
            .withEditedValue(PerBookMetadataField.RELEASE_DATE, "2024-2-01")
            .withEditedValue(PerBookMetadataField.ISBN, "bad")

        val issues = validateBookBatchMetadata(shared, listOf(row))

        assertEquals(8, issues.size)
        assertEquals(3, issues.count { it.bookId == null })
        assertEquals(setOf(null, "b1"), issues.map { it.bookId }.toSet())
        assertEquals(
            setOf(
                MetadataValidationCode.RELEASE_DATE,
                MetadataValidationCode.ISBN,
                MetadataValidationCode.LINK,
                MetadataValidationCode.TITLE,
                MetadataValidationCode.NUMBER,
                MetadataValidationCode.NUMBER_SORT,
            ),
            issues.map { it.code }.toSet(),
        )
        assertTrue(issues.filter { it.bookId == "b1" }.all { it.code != MetadataValidationCode.LINK })
    }

    private fun singleBody(shared: BookBatchSharedMetadata): JsonObject =
        buildBookBatchMetadataBodies(
            shared,
            listOf(BookBatchMetadataRow(id = "b1", title = "One")),
        ).getValue("b1")

    private fun jsonObject(vararg values: Pair<String, JsonElement>): JsonObject = JsonObject(mapOf(*values))
}
