package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TimingUpdateTest {
    private val dec8 = LocalDate.parse("2026-12-08")
    private val guess = Prediction(
        symbol = "AVAV", name = "AeroVironment", reportDate = dec8, timing = Timing.UNKNOWN, reactionDay = dec8,
        up = true, confidence = 52, reasoning = "", headlines = emptyList(), createdAtMillis = 0, early = true,
    )

    @Test
    fun guessFollowsTheAnnouncedTime() {
        val event = EarningsEvent("AVAV", "AeroVironment", dec8, Timing.AFTER_CLOSE, null, null)
        val p = updateTimings(listOf(guess), listOf(event)).single()
        assertEquals(Timing.AFTER_CLOSE, p.timing)
        assertEquals(LocalDate.parse("2026-12-09"), p.reactionDay) // scored on Wednesday now
    }

    @Test
    fun leavesScoredAndUnknownAlone() {
        val unknown = EarningsEvent("AVAV", "AeroVironment", dec8, Timing.UNKNOWN, null, null)
        assertEquals(guess, updateTimings(listOf(guess), listOf(unknown)).single())
        val scored = guess.copy(actualPct = 2.0)
        val event = EarningsEvent("AVAV", "AeroVironment", dec8, Timing.AFTER_CLOSE, null, null)
        assertEquals(scored, updateTimings(listOf(scored), listOf(event)).single())
    }
}
