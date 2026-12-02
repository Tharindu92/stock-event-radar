package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class FillMissingDaysTest {
    private fun c(d: String, v: Double) = DailyClose(LocalDate.parse(d), v)

    @Test
    fun addsTheDaysNasdaqIsMissing() {
        // RBRK on Sun 29 Nov: Nasdaq stopped at Wed 25 Nov, Yahoo has Fri 27 Nov
        val nasdaq = listOf(c("2026-11-24", 110.63), c("2026-11-25", 107.97))
        val yahoo = listOf(c("2026-11-25", 107.95), c("2026-11-27", 112.89))
        val filled = MoveCalculator.fillMissingDays(nasdaq, yahoo, LocalDate.parse("2026-11-27"))
        assertEquals(listOf(110.63, 107.97, 112.89), filled.map { it.close }) // Nasdaq wins where both have a day
        // a day still trading is not added
        val partial = MoveCalculator.fillMissingDays(nasdaq, yahoo, LocalDate.parse("2026-11-26"))
        assertEquals(2, partial.size)
    }

    @Test
    fun recognisesGuessesMadeOutsideTradingHours() {
        val open = LocalTime.of(9, 30)
        val close = LocalTime.of(16, 0)
        assertTrue(MoveCalculator.outsideSession(LocalDateTime.parse("2026-11-29T00:21"), open, close)) // Sunday
        assertTrue(MoveCalculator.outsideSession(LocalDateTime.parse("2026-11-30T00:17"), open, close)) // Monday night
        assertFalse(MoveCalculator.outsideSession(LocalDateTime.parse("2026-11-25T13:20"), open, close)) // Wednesday 13:20
    }
}
