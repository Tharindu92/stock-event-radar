package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StockChartTest {
    // 30 trading days ending Fri 27 Nov 2026 (weekdays only)
    private val closes = generateSequence(LocalDate.parse("2026-10-16")) { it.plusDays(1) }
        .filter { it.dayOfWeek.value <= 5 }.take(30).mapIndexed { i, d -> DailyClose(d, 100.0 + i) }.toList()

    @Test
    fun marksPastReportsBigMovesAndTheRunUp() {
        val next = EarningsEvent("RBRK", "Rubrik", LocalDate.parse("2026-11-30"), Timing.AFTER_CLOSE, null, null)
        val c = ChartData.forStock(
            closes, next,
            pastReportDates = listOf(LocalDate.parse("2026-10-20"), LocalDate.parse("2026-01-10")), // second: too old
            guesses = emptyList(),
            bigMoveDates = listOf(LocalDate.parse("2026-11-24")),
        )!!
        assertEquals(LocalDate.parse("2026-11-26"), closes.last().date)
        assertEquals(listOf(2), c.pastReports) // Tue 20 Oct
        assertEquals(listOf(closes.indexOfFirst { it.date == LocalDate.parse("2026-11-24") }), c.bigMoves)
        assertEquals(closes.lastIndex - MoveCalculator.RUN_UP_DAYS, c.runUpFrom) // report in 4 days: shade the run-up
        assertEquals(null, c.reportIndex) // not reported yet
    }

    @Test
    fun noRunUpWhenTheReportIsFarAway() {
        val far = EarningsEvent("AVAV", "AeroVironment", LocalDate.parse("2026-12-08"), Timing.AFTER_CLOSE, null, null)
        assertEquals(null, ChartData.forStock(closes, far, emptyList(), emptyList(), emptyList())!!.runUpFrom)
    }
}
