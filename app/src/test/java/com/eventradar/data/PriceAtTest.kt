package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class PriceAtTest {
    private val closes = listOf(
        DailyClose(LocalDate.parse("2026-11-20"), 278.02),
        DailyClose(LocalDate.parse("2026-11-23"), 334.91),
        DailyClose(LocalDate.parse("2026-11-24"), 295.28),
        DailyClose(LocalDate.parse("2026-11-25"), 297.06),
    )
    private val open = LocalTime.of(9, 30)

    @Test
    fun priceWhenTheGuessWasMade() {
        // DELL's final guess: Mon 23 Nov 14:58 New York, during the session -> that day's close
        assertEquals(334.91, MoveCalculator.priceAt(closes, LocalDateTime.parse("2026-11-23T14:58"), open)!!, 0.0)
        // before the open -> the previous close (Friday)
        assertEquals(278.02, MoveCalculator.priceAt(closes, LocalDateTime.parse("2026-11-23T07:00"), open)!!, 0.0)
        // weekend -> Friday's close
        assertEquals(278.02, MoveCalculator.priceAt(closes, LocalDateTime.parse("2026-11-22T12:00"), open)!!, 0.0)
    }

    @Test
    fun changeFromTheGuessToTheReactionClose() {
        assertEquals(-11.30, MoveCalculator.changeSince(closes, 334.91, LocalDate.parse("2026-11-25"))!!, 0.01)
        assertEquals(null, MoveCalculator.changeSince(closes, 334.91, LocalDate.parse("2026-11-26")))
        // DELL: -11.8% before the report (to the 24 Nov close), then +0.6% on the reaction day
        assertEquals(-11.83, MoveCalculator.changeBefore(closes, 334.91, LocalDate.parse("2026-11-25"))!!, 0.01)
    }
}
