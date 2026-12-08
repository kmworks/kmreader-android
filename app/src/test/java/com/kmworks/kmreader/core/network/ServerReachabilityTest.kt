package com.kmworks.kmreader.core.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerReachabilityTest {

    @Test
    fun `three consecutive failures are required before going offline`() {
        val reachability = ServerReachability()
        val session = reachability.activate()

        reachability.recordFailure(session)
        reachability.recordFailure(session)
        assertFalse(reachability.offline.value)

        reachability.recordFailure(session)
        assertTrue(reachability.offline.value)
    }

    @Test
    fun `a response resets the consecutive failure count`() {
        val reachability = ServerReachability()
        val session = reachability.activate()

        repeat(2) { reachability.recordFailure(session) }
        reachability.recordSuccess(session)
        repeat(2) { reachability.recordFailure(session) }
        assertFalse(reachability.offline.value)

        reachability.recordFailure(session)
        assertTrue(reachability.offline.value)
    }

    @Test
    fun `retired session failures do not affect the active session`() {
        val reachability = ServerReachability()
        val retired = reachability.activate()
        val active = reachability.activate()

        repeat(3) { reachability.recordFailure(retired) }
        assertFalse(reachability.offline.value)

        repeat(3) { reachability.recordFailure(active) }
        assertTrue(reachability.offline.value)
    }

    @Test
    fun `retired session success cannot clear the active offline verdict`() {
        val reachability = ServerReachability()
        val retired = reachability.activate()
        val active = reachability.activate()

        repeat(3) { reachability.recordFailure(active) }
        assertTrue(reachability.offline.value)

        reachability.recordSuccess(retired)
        assertTrue(reachability.offline.value)

        // A deliberate recovery action reports against whichever session is active now.
        reachability.recordSuccess()
        assertFalse(reachability.offline.value)
    }
}
