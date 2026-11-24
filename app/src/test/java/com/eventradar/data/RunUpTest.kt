package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RunUpTest {
    private fun d(s: String) = LocalDate.parse(s)

    // DELL in Nov 2026: Mon 16 Nov … Mon 23 Nov (+20.5% on the Monday), reports Tue 24 Nov after the close.
    private val closes = listOf(
        DailyClose(d("2026-11-13"), 270.0),
        DailyClose(d("2026-11-16"), 275.0), // 5 trading days before Mon 23 Nov
        DailyClose(d("2026-11-17"), 276.0),
        DailyClose(d("2026-11-18"), 274.0),
        DailyClose(d("2026-11-19"), 279.0),
        DailyClose(d("2026-11-20"), 278.02),
        DailyClose(d("2026-11-23"), 334.91),
    )
    private val dell = EarningsEvent("DELL", "Dell", d("2026-11-24"), Timing.AFTER_CLOSE, null, null)

    @Test
    fun liveRunUpDuringTheReportDay() {
        // Tue 12:21 ET, Tuesday's close not in the data yet: Tue is the 5th day, from Mon 17's close.
        val r = MoveCalculator.runUp(dell, closes, LiveQuote(295.34, LocalDateTime.parse("2026-11-24T12:21")))!!
        assertTrue(r.live)
        assertEquals(d("2026-11-17"), r.fromDate)
        assertEquals((295.34 / 276.0 - 1) * 100, r.pct, 0.001)
    }

    @Test
    fun closeRunUpWhenMarketIsClosed() {
        // Evening before: last close Mon 23 Nov, 5 trading days earlier = Mon 16 Nov.
        val r = MoveCalculator.runUp(dell, closes, live = null)!!
        assertFalse(r.live)
        assertEquals(d("2026-11-16"), r.fromDate)
        assertEquals((334.91 / 275.0 - 1) * 100, r.pct, 0.001)
    }

    @Test
    fun ignoresPricesFromTheReactionDay() {
        // Before-open report on Tue: the run-up ends at Monday's close, Tuesday's live price is the reaction.
        val beforeOpen = dell.copy(timing = Timing.BEFORE_OPEN)
        val r = MoveCalculator.runUp(beforeOpen, closes, LiveQuote(295.34, LocalDateTime.parse("2026-11-24T12:21")))!!
        assertFalse(r.live)
        assertEquals(334.91, r.price, 0.0)
    }

    @Test
    fun notEnoughHistory() {
        assertNull(MoveCalculator.runUp(dell, closes.takeLast(3), live = null))
    }

    @Test
    fun pastReactionsCarryTheirRunUp() {
        val history = MoveCalculator.reactions(closes + DailyClose(d("2026-11-25"), 300.0), listOf(d("2026-11-24")))
        // No close for Tue 24 here, so the reaction is Wed vs Mon and the run-up ends at Monday's close.
        val m = history.single()
        assertEquals((334.91 / 275.0 - 1) * 100, m.runUpPct!!, 0.001)
    }

    @Test
    fun parsesLiveQuoteOnlyWhileOpen() {
        val open = """{"data":{"marketStatus":"Open","primaryData":{"lastSalePrice":"${'$'}295.34",
            "lastTradeTimestamp":"Nov 24, 2026 12:21 PM ET"}}}"""
        val q = NasdaqApi.parseLive(open)!!
        assertEquals(295.34, q.price, 0.0)
        assertEquals(LocalDateTime.parse("2026-11-24T12:21"), q.asOf)
        assertNull(NasdaqApi.parseLive(open.replace("\"Open\"", "\"After-Hours\"")))
    }
}
