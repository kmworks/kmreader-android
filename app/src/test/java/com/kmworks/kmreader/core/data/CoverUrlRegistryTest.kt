package com.kmworks.kmreader.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regression guard for the cover-registry fan-out. Registering one row used to bump a single global
 * version, re-resolving and re-requesting every cover on screen. Now each stable id has its own
 * version, so only the card whose ref changed is invalidated.
 *
 * Tests deliberately avoid registering the same id with two different DTOs: the collision path logs
 * through the app log, which calls `android.util.Log` and is not available on the JVM.
 */
class CoverUrlRegistryTest {

    @Test
    fun registeringOneIdOnlyBumpsThatId() {
        CoverUrlRegistry.clear()
        val a = CoverUrlRegistry.versionFor(101)
        val b = CoverUrlRegistry.versionFor(102)
        val aStart = a.value
        val bStart = b.value

        CoverUrlRegistry.registerBook(101, "book-101")

        assertEquals(aStart + 1, a.value)
        assertEquals(bStart, b.value)
    }

    @Test
    fun reRegisteringTheSameRefDoesNotBump() {
        CoverUrlRegistry.clear()
        CoverUrlRegistry.registerSeries(201, "series-201")
        val a = CoverUrlRegistry.versionFor(201)
        val start = a.value

        CoverUrlRegistry.registerSeries(201, "series-201")

        assertEquals(start, a.value)
    }

    @Test
    fun bumpForDtoOnlyWakesIdsPointingAtThatDto() {
        CoverUrlRegistry.clear()
        CoverUrlRegistry.registerBook(301, "dto-x")
        CoverUrlRegistry.registerSeries(302, "dto-y")
        val x = CoverUrlRegistry.versionFor(301)
        val y = CoverUrlRegistry.versionFor(302)
        val xStart = x.value
        val yStart = y.value

        CoverUrlRegistry.bumpVersionForDto("dto-x")

        assertEquals(xStart + 1, x.value)
        assertEquals(yStart, y.value)
    }

    @Test
    fun bumpForDtoWakesEveryIdSharingTheDto() {
        CoverUrlRegistry.clear()
        // A derived list and its member can both derive their cover from the same dto id.
        CoverUrlRegistry.registerBook(401, "shared-dto")
        CoverUrlRegistry.registerCollection(402, "shared-dto")
        val book = CoverUrlRegistry.versionFor(401)
        val list = CoverUrlRegistry.versionFor(402)
        val bookStart = book.value
        val listStart = list.value

        CoverUrlRegistry.bumpVersionForDto("shared-dto")

        assertEquals(bookStart + 1, book.value)
        assertEquals(listStart + 1, list.value)
    }

    @Test
    fun clearWakesEverySubscribedId() {
        CoverUrlRegistry.clear()
        val a = CoverUrlRegistry.versionFor(501)
        val b = CoverUrlRegistry.versionFor(502)
        CoverUrlRegistry.registerBook(501, "b1")
        CoverUrlRegistry.registerSeries(502, "s1")
        val aStart = a.value
        val bStart = b.value

        CoverUrlRegistry.clear()

        assertEquals(aStart + 1, a.value)
        assertEquals(bStart + 1, b.value)
    }

    @Test
    fun nullIdNeverBumps() {
        CoverUrlRegistry.clear()
        val none = CoverUrlRegistry.versionFor(null)
        val start = none.value

        CoverUrlRegistry.registerBook(601, "b1")
        CoverUrlRegistry.bumpVersionForDto("b1")
        CoverUrlRegistry.clear()

        assertEquals(start, none.value)
    }
}
