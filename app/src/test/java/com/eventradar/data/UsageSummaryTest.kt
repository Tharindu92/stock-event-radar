package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class UsageSummaryTest {
    private val utc = ZoneId.of("UTC")
    private val nov = YearMonth.of(2026, 11)
    private val today = LocalDate.parse("2026-11-25")

    private fun guess(day: String, background: Boolean = false) = Prediction(
        symbol = "X", name = "X", reportDate = LocalDate.parse(day), timing = Timing.AFTER_CLOSE,
        reactionDay = LocalDate.parse(day), up = true, confidence = 55, reasoning = "", headlines = emptyList(),
        createdAtMillis = LocalDate.parse(day).atStartOfDay(utc).toInstant().toEpochMilli(), background = background,
    )

    @Test
    fun countsSavedGuessesAndEstimatesOldOnes() {
        val predictions = listOf(guess("2026-11-22"), guess("2026-11-23"), guess("2026-11-24", background = true), guess("2026-10-30"))
        // one guess was measured: 10,000 in + 800 out = $0.0014
        val usage = listOf(MonthUsage(nov, calls = 1, backgroundCalls = 1, inputTokens = 10_000, outputTokens = 800))
        val s = Usage.summary(nov, predictions, usage, today, utc)
        assertEquals(3, s.guesses)
        assertEquals(1, s.backgroundGuesses)
        assertEquals(2, s.untracked)
        assertEquals(3 * 0.0014, s.costUsd, 1e-12) // 2 older ones at the measured average
        assertEquals(3 * 0.0014 / 25 * 30, s.projectedUsd!!, 1e-12)

        val oct = Usage.summary(nov.minusMonths(1), predictions, usage, today, utc)
        assertEquals(1, oct.guesses)
        assertEquals(0.0014, oct.costUsd, 1e-12)
        assertEquals(null, oct.projectedUsd)
    }

    @Test
    fun defaultEstimateBeforeAnyMeasurement() {
        val s = Usage.summary(nov, listOf(guess("2026-11-22")), emptyList(), today, utc)
        assertEquals(Usage.DEFAULT_COST_PER_GUESS_USD, s.costUsd, 1e-12)
    }
}
