package com.eventradar.work

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MoveWatchWorkerTest {
    private fun ny(s: String) = LocalDateTime.parse(s).atZone(ZoneId.of("America/New_York"))

    @Test
    fun onlyWhileEuropeOrTheUsTrades() {
        assertTrue(MoveWatchWorker.marketsOpen(ny("2026-12-03T03:30")))  // Xetra open (09:30 Berlin)
        assertTrue(MoveWatchWorker.marketsOpen(ny("2026-12-03T15:50")))  // US session
        assertFalse(MoveWatchWorker.marketsOpen(ny("2026-12-03T02:00"))) // night
        assertFalse(MoveWatchWorker.marketsOpen(ny("2026-12-03T18:00"))) // after the US close
        assertFalse(MoveWatchWorker.marketsOpen(ny("2026-12-05T12:00"))) // Saturday
    }
}
