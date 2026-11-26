package com.eventradar.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkGateTest {
    private var now = 0L
    private val sleep: (Long) -> Unit = { now += it }
    private val clock: () -> Long = { now }

    @After
    fun tearDown() = NetworkGate.reset()

    @Test
    fun waitsUntilTheConnectionIsBack() {
        NetworkGate.isOnline = { now >= 12_000 } // back after 12 s
        assertTrue(NetworkGate.await(sleep = sleep, clock = clock))
        assertEquals(12_000L, now)
    }

    @Test
    fun givesUpAfterAMinuteAndThenFailsFast() {
        NetworkGate.isOnline = { false }
        assertFalse(NetworkGate.await(sleep = sleep, clock = clock))
        assertEquals(NetworkGate.MAX_WAIT_MS, now)
        // the next call doesn't wait another minute
        assertFalse(NetworkGate.await(sleep = sleep, clock = clock))
        assertEquals(NetworkGate.MAX_WAIT_MS, now)
        // once the connection works again, calls go through
        NetworkGate.isOnline = { true }
        assertTrue(NetworkGate.await(sleep = sleep, clock = clock))
    }
}
