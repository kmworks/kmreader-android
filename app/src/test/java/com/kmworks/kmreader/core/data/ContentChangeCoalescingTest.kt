package com.kmworks.kmreader.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The batching rules that let a local scan actually reach every screen's reload path. */
@OptIn(ExperimentalCoroutinesApi::class)
class ContentChangeCoalescingTest {

    @Test
    fun `Libraries touch alone needs a full reload`() {
        assertTrue(ContentChange.Libraries(setOf("local-linked-1"), ContentChangeKind.Touched).needsFullReload())
    }

    @Test
    fun `book and series touches can be patched by id`() {
        assertFalse(ContentChange.Books(setOf("book-1"), ContentChangeKind.Touched).needsFullReload())
        assertFalse(ContentChange.Series(setOf("series-1"), ContentChangeKind.Touched).needsFullReload())
    }

    @Test
    fun `created and deleted rows need a full reload`() {
        assertTrue(ContentChange.Books(setOf("book-1"), ContentChangeKind.Created).needsFullReload())
        assertTrue(ContentChange.Books(setOf("book-1"), ContentChangeKind.Deleted).needsFullReload())
        assertTrue(ContentChange.Unknown.needsFullReload())
    }

    /**
     * Reproduces the reported bug: a scan broadcasts a Books event followed by a Libraries touch. A
     * CONFLATED channel kept only the latter, which a library screen treats as a patch of zero ids.
     * The batch now has to surface as one full-reload signal.
     */
    @Test
    fun `a batch with an unpatchable change surfaces as Unknown`() = runTest {
        val bus = ContentChangeBus()
        val reloaded = mutableListOf<ContentChange>()
        val job = launch {
            bus.observeChanges(
                patch = { PatchOutcome.Declined },
                reload = { reloaded += it },
                reloadDebounceMillis = 100,
            )
        }
        runCurrent()

        bus.notify(ContentChange.Books(setOf("book-1"), ContentChangeKind.Created, libraryId = "lib-1"))
        bus.notify(ContentChange.Libraries(setOf("lib-1"), ContentChangeKind.Touched))
        runCurrent()
        advanceTimeBy(150)
        runCurrent()

        assertEquals(listOf(ContentChange.Unknown), reloaded)
        job.cancel()
    }

    @Test
    fun `two id-only touches keep both id sets`() = runTest {
        val bus = ContentChangeBus()
        val reloaded = mutableListOf<ContentChange>()
        val job = launch {
            bus.observeChanges(
                patch = { PatchOutcome.Declined },
                reload = { reloaded += it },
                reloadDebounceMillis = 100,
            )
        }
        runCurrent()

        bus.notify(ContentChange.Books(setOf("book-1"), ContentChangeKind.Touched, libraryId = "lib-1"))
        bus.notify(ContentChange.Books(setOf("book-2"), ContentChangeKind.Touched, libraryId = "lib-1"))
        runCurrent()
        advanceTimeBy(150)
        runCurrent()

        assertEquals(1, reloaded.size)
        val change = reloaded.single()
        assertTrue(change is ContentChange.Books)
        assertEquals(setOf("book-1", "book-2"), change.dtoIds)
        assertFalse(change.needsFullReload())
        job.cancel()
    }

    @Test
    fun `a single patchable touch is not upgraded to a full reload`() = runTest {
        val bus = ContentChangeBus()
        val reloaded = mutableListOf<ContentChange>()
        val job = launch {
            bus.observeChanges(
                patch = { PatchOutcome.Declined },
                reload = { reloaded += it },
                reloadDebounceMillis = 100,
            )
        }
        runCurrent()

        bus.notify(ContentChange.Series(setOf("series-1"), ContentChangeKind.Touched, libraryId = "lib-1"))
        runCurrent()
        advanceTimeBy(150)
        runCurrent()

        assertEquals(
            listOf(ContentChange.Series(setOf("series-1"), ContentChangeKind.Touched, libraryId = "lib-1")),
            reloaded,
        )
        job.cancel()
    }
}
