package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OvernightTest {
    private fun t(s: String) = LocalDateTime.parse(s)

    // SYM reported Mon 23 Nov after the close; Mon close $34.97, last after-hours trade $34.89 at 19:59.
    private val sym = EarningsEvent("SYM", "Symbotic", LocalDate.parse("2026-11-23"), Timing.AFTER_CLOSE, null, null)
    private val closes = listOf(DailyClose(LocalDate.parse("2026-11-20"), 31.10), DailyClose(LocalDate.parse("2026-11-23"), 34.97))
    private val afterHours = ExtendedQuote(34.89, preMarket = false, asOf = t("2026-11-23T19:59"))

    @Test
    fun trading212PriceShowsTheOvernightMove() {
        // 21:51 New York: Trading 212 says $31.42, Nasdaq still shows the 19:59 after-hours trade.
        val q = MoveCalculator.overnightQuote(31.42, t("2026-11-23T21:51:30"), 34.97, afterHours)!!
        assertTrue(q.overnight)
        val m = MoveCalculator.earlyMove(sym, listOf(afterHours, q), closes)!!
        assertTrue(m.overnight)
        assertEquals("overnight", m.sessionName)
        assertEquals((31.42 / 34.97 - 1) * 100, m.pct, 0.001)
    }

    @Test
    fun onlyDuringTheOvernightSessionAndWhenPlausible() {
        assertNull(MoveCalculator.overnightQuote(31.42, t("2026-11-23T18:00"), 34.97, afterHours)) // after-hours: Nasdaq has it
        assertNull(MoveCalculator.overnightQuote(29.0 * 3, t("2026-11-23T22:00"), 34.97, afterHours)) // not USD / nonsense
        assertNull(MoveCalculator.overnightQuote(34.89, t("2026-11-23T22:00"), 34.97, afterHours)) // no overnight trades
        assertNull(MoveCalculator.overnightQuote(null, t("2026-11-23T22:00"), 34.97, afterHours))
    }
}
