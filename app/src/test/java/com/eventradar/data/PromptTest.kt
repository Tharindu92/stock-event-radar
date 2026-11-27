package com.eventradar.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Builds a full prompt offline (no API call), so a broken format string fails here, not on the phone. */
class PromptTest {
    private val event = EarningsEvent("RBRK", "Rubrik", LocalDate.parse("2026-11-30"), Timing.AFTER_CLOSE, "$-0.32", "$22,934,089,700")
    private val stats = MoveStats(
        avgMovePct = 9.0, maxMovePct = 14.0, samples = 2,
        history = listOf(
            PastMove(LocalDate.parse("2026-09-08"), -7.2, runUpPct = 3.2),
            PastMove(LocalDate.parse("2026-06-09"), 14.0, runUpPct = null),
        ),
    )
    private val runUp = RunUp(9.9, LocalDate.parse("2026-11-18"), 70.1, LocalDateTime.parse("2026-11-25T16:00"), live = false)

    @Test
    fun promptWithRunUpsInTheHistory() {
        val text = ClaudePredictor("test-key").userPrompt(event, stats, emptyList(), emptyList(), runUp, 5, null)
        assertTrue(text, text.contains("- Sep 2026: -7.2% (the 5 trading days before: +3.2%)"))
        assertTrue(text, text.contains("- Jun 2026: +14.0%"))
        assertTrue(text, text.contains("This is an EARLY guess"))
    }

    @Test
    fun promptWithScoredGuessesInTheTrackRecord() {
        val scored = Prediction(
            symbol = "SYM", name = "Symbotic", reportDate = LocalDate.parse("2026-11-23"), timing = Timing.AFTER_CLOSE,
            reactionDay = LocalDate.parse("2026-11-24"), up = false, confidence = 55, reasoning = "", headlines = emptyList(),
            createdAtMillis = 0, actualPct = 6.9, runUpPct = 14.8,
        )
        val text = ClaudePredictor("test-key").userPrompt(event, stats, emptyList(), listOf(scored), runUp, 1, null)
        assertTrue(text, text.contains("guessed DOWN (55%) -> reaction day +6.9% (wrong)"))
        assertTrue(text, text.contains("QUESTION: will the close on Tue 1 Dec 2026 be above \$70.10 (last close)?"))

        // scored from the guess: right about the report day, wrong overall (DELL)
        val dell = scored.copy(symbol = "DELL", up = true, actualPct = 0.6, priceAtGuess = 334.91, sinceGuessPct = -11.3)
        val t2 = ClaudePredictor("test-key").userPrompt(event, stats, emptyList(), listOf(dell), runUp, 1, null)
        assertTrue(t2, t2.contains("guessed UP (55%) -> -11.3% from your guess to the reaction close (wrong); the report day alone +0.6%"))

        // with the split: before the report, then the reaction day
        val split = dell.copy(beforeReportPct = -11.8)
        val t3 = ClaudePredictor("test-key").userPrompt(event, stats, emptyList(), listOf(split), runUp, 1, null)
        assertTrue(t3, t3.contains("guessed UP (55%) -> -11.8% before the report, then +0.6% on the reaction day = -11.3% overall (wrong)"))

        // early UP, final DOWN on the same report, final right
        val early = split.copy(early = true)
        val final = split.copy(up = false, sinceGuessPct = -2.0)
        val t4 = ClaudePredictor("test-key").userPrompt(event, stats, emptyList(), listOf(early, final), runUp, 1, null)
        assertTrue(t4, t4.contains("1 report(s) had both; you changed direction on 1, and the change was right 1 time(s)."))
        assertTrue(t2, t2.contains("1 of these were right about the report day but wrong overall"))
    }

    @Test
    fun promptForAEuropeanStock() {
        val e = EarningsEvent("RHM.DE", "Rheinmetall", LocalDate.parse("2026-11-05"), Timing.UNKNOWN, "16.14", null)
        val text = ClaudePredictor("test-key").userPrompt(e, stats, emptyList(), emptyList(), null, 1, null)
        assertTrue(text, text.contains("listed on Xetra"))
    }
}
