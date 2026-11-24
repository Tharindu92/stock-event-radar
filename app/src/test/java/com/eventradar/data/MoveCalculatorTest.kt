package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class MoveCalculatorTest {
    private fun d(s: String) = LocalDate.parse(s)

    private val closes = listOf(
        DailyClose(d("2026-10-26"), 100.0),
        DailyClose(d("2026-10-27"), 100.0),
        DailyClose(d("2026-10-28"), 101.0), // report day (after close)
        DailyClose(d("2026-10-29"), 90.9),  // -10% reaction next day
        DailyClose(d("2026-10-30"), 91.0),
    )

    @Test
    fun picksNextDayReactionForAfterCloseReport() {
        val moves = MoveCalculator.reactionMovesPct(closes, listOf(d("2026-10-28")))
        assertEquals(10.0, moves.single(), 0.01)
    }

    @Test
    fun picksSameDayReactionForBeforeOpenReport() {
        val moves = MoveCalculator.reactionMovesPct(closes, listOf(d("2026-10-29")))
        assertEquals(10.0, moves.single(), 0.01) // 101 -> 90.9
    }

    @Test
    fun weekendReportMapsToNextTradingDay() {
        val c = listOf(
            DailyClose(d("2026-10-30"), 50.0), // Fri
            DailyClose(d("2026-11-02"), 55.0), // Mon
            DailyClose(d("2026-11-03"), 55.0),
        )
        val moves = MoveCalculator.reactionMovesPct(c, listOf(d("2026-11-01"))) // Sunday
        assertEquals(10.0, moves.single(), 0.01)
    }

    @Test
    fun keepsSignAndNewestFirst() {
        val history = MoveCalculator.reactions(closes, listOf(d("2026-10-27"), d("2026-10-28")))
        assertEquals(d("2026-10-28"), history[0].reportDate)
        assertEquals(-10.0, history[0].changePct, 0.01) // drop
        assertEquals(1.0, history[1].changePct, 0.01)   // rise
        val stats = MoveCalculator.stats(closes, listOf(d("2026-10-27"), d("2026-10-28")))!!
        assertEquals(1, stats.ups)
        assertEquals(1, stats.downs)
    }

    @Test
    fun statsAverageAndMax() {
        val stats = MoveCalculator.stats(closes, listOf(d("2026-10-28"), d("2026-10-27")))!!
        assertEquals(2, stats.samples)
        assertEquals(10.0, stats.maxMovePct, 0.01)
        assertEquals((10.0 + 1.0) / 2, stats.avgMovePct, 0.01)
    }

    @Test
    fun reportOutsideHistoryIsIgnored() {
        assertNull(MoveCalculator.stats(closes, listOf(d("2020-01-01"))))
    }

    @Test
    fun t212TickerMapping() {
        assertEquals("AAPL", Trading212Api.usSymbolFromT212("AAPL_US_EQ"))
        assertNull(Trading212Api.usSymbolFromT212("VODl_EQ"))
    }

    @Test
    fun holdingClassification() {
        val fund = Holding("SXR8d_EQ", null, "iShares Core S&P 500 (Acc)", "IE00B5BMR087")
        val usOnXetra = Holding("NTHd_EQ", null, "Northrop Grumman", "US6668071029")
        val french = Holding("HOp_EQ", null, "Thales", "FR0000121329")
        org.junit.Assert.assertTrue(fund.isFund)
        org.junit.Assert.assertTrue(usOnXetra.isUsCompany && !usOnXetra.isFund)
        org.junit.Assert.assertTrue(!french.isUsCompany && !french.isFund)
    }
}
