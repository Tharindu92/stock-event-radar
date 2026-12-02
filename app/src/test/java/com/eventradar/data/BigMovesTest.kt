package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BigMovesTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun series(vararg v: Pair<String, Double>) = v.map { DailyClose(d(it.first), it.second) }

    // Bloom Energy: +18% on 1 Dec (SpaceX news), then a few days after
    private val be = series(
        "2026-11-27" to 163.02, "2026-11-30" to 192.42, "2026-12-01" to 227.22, "2026-12-02" to 220.0,
        "2026-12-03" to 215.0, "2026-12-04" to 218.0, "2026-12-07" to 212.0, "2026-12-08" to 210.0,
    )
    private val spy = series(
        "2026-11-27" to 600.0, "2026-11-30" to 601.0, "2026-12-01" to 603.0, "2026-12-02" to 603.0,
        "2026-12-03" to 606.0, "2026-12-04" to 606.0, "2026-12-07" to 609.0, "2026-12-08" to 609.03,
    )

    @Test
    fun findsBigMovesButNotEarningsReactions() {
        val moves = BigMoves.detect("BE", "Bloom Energy", be, reportDays = emptySet(), lookback = 7, market = spy)
        assertEquals(listOf(d("2026-11-30"), d("2026-12-01")), moves.map { it.date }) // +18.0% and +18.1%
        assertEquals(18.08, moves[1].movePct, 0.01)
        assertEquals(0.33, moves[1].marketPct!!, 0.01)
        // 30 Nov was a report reaction -> skipped
        val noReport = BigMoves.detect("BE", "Bloom Energy", be, reportDays = setOf(d("2026-11-30")), lookback = 7)
        assertEquals(listOf(d("2026-12-01")), noReport.map { it.date })
    }

    @Test
    fun followThroughAgainstTheMarket() {
        val m = BigMove("BE", "Bloom Energy", d("2026-12-01"), 18.08, 227.22)
        val f = BigMoves.followThrough(m, be, spy)
        assertEquals((220.0 / 227.22 - 1) * 100 - 0.0, f.after1!!, 0.01)              // market flat that day
        assertEquals((210.0 / 227.22 - 1) * 100 - (609.03 / 603 - 1) * 100, f.after5!!, 0.01)
        assertEquals(null, f.after20)
    }

    @Test
    fun mergeKeepsTheReasonAndUpdatesThePrice() {
        val old = listOf(BigMove("BE", "Bloom Energy", d("2026-12-01"), 15.0, 220.0, reason = "SpaceX deal", category = MoveCategory.PARTNERSHIP))
        val found = listOf(BigMove("BE", "Bloom Energy", d("2026-12-01"), 18.08, 227.22))
        val merged = BigMoves.merge(old, found, d("2026-12-02")).single()
        assertEquals(18.08, merged.movePct, 0.0)
        assertEquals("SpaceX deal", merged.reason)
        assertTrue(BigMoves.merge(old, emptyList(), d("2027-03-01")).isEmpty()) // older than 60 days
    }

    @Test
    fun historyMatchesTheResearch() {
        assertTrue(BigMoves.historyText(17.3).contains("55% of stocks lagged the market"))
        assertTrue(BigMoves.historyText(-9.0).contains("close to a coin flip"))
    }
}
