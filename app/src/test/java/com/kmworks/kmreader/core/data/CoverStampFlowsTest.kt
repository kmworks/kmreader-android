package com.kmworks.kmreader.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Regression guard for the cover-stamp fan-out: a stamp written for one cover must not re-key any
 * other cover. The whole-table StateFlow used to swap its map reference on every first sighting,
 * re-keying every visible cover — the recomposition/request storm behind scroll jank.
 */
class CoverStampFlowsTest {

    @Test
    fun flowIsSeededFromTheCurrentTable() {
        val flows = CoverStampFlows()
        val table = mapOf("A" to 100L, "B" to 200L)
        assertEquals(100L, flows.flow("A", table).value)
        assertEquals(200L, flows.flow("B", table).value)
    }

    @Test
    fun tableNotReadyIsNullAndUnknownIdentityIsZero() {
        val flows = CoverStampFlows()
        // Snapshot still loading: don't start a cover request.
        assertNull(flows.flow("A", null).value)
        // Snapshot loaded but this cover was never stamped: first sighting (zero).
        assertEquals(0L, flows.flow("B", emptyMap()).value)
    }

    @Test
    fun publishingOneIdentityLeavesEveryOtherUntouched() {
        val flows = CoverStampFlows()
        val table = mapOf("A" to 100L, "B" to 200L, "C" to 300L)
        val a = flows.flow("A", table)
        val b = flows.flow("B", table)
        val c = flows.flow("C", table)

        flows.published("B", 999L)

        assertEquals(100L, a.value)
        assertEquals(999L, b.value)
        assertEquals(300L, c.value)
    }

    @Test
    fun publishingBeforeSubscriptionIsPickedUpOnFirstFlow() {
        val flows = CoverStampFlows()
        // No card observes the identity yet; the write lives only in the shared table.
        flows.published("A", 42L) // no-op on the flow side
        // A card scrolls in and subscribes later: it seeds from the (updated) table.
        assertEquals(42L, flows.flow("A", mapOf("A" to 42L)).value)
    }

    @Test
    fun refreshBringsLiveFlowsToMergedTableValues() {
        val flows = CoverStampFlows()
        val a = flows.flow("A", mapOf("A" to 100L))
        val b = flows.flow("B", mapOf("B" to 200L))
        assertNull(flows.flow("C", null).value)

        flows.refresh(mapOf("A" to 111L, "B" to 222L, "C" to 333L))

        assertEquals(111L, a.value)
        assertEquals(222L, b.value)
        assertEquals(333L, flows.flow("C", mapOf("C" to 333L)).value)
    }

    @Test
    fun nullIdentityIsAConstantZeroFlow() {
        val flows = CoverStampFlows()
        assertEquals(0L, flows.flow(null, null).value)
        assertEquals(0L, flows.flow(null, mapOf("A" to 100L)).value)
    }
}
