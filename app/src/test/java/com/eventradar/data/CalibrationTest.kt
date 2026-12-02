package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalibrationTest {
    private fun p(up: Boolean, confidence: Int, actual: Double?, runUp: Double? = null) = Prediction(
        symbol = "X", name = "X", reportDate = LocalDate.parse("2026-11-24"), timing = Timing.AFTER_CLOSE,
        reactionDay = LocalDate.parse("2026-11-25"), up = up, confidence = confidence, reasoning = "",
        headlines = emptyList(), createdAtMillis = 0, actualPct = actual, runUpPct = runUp,
    )

    // one report each (different stocks), so each counts once
    private val guesses = listOf(
        p(up = true, confidence = 52, actual = 3.0),               // right
        p(up = true, confidence = 54, actual = -1.0),              // wrong
        p(up = false, confidence = 58, actual = -4.0, runUp = 12.0), // right
        p(up = true, confidence = 70, actual = -8.0),              // wrong, and confident
        p(up = true, confidence = 55, actual = null),              // not scored yet
    ).mapIndexed { i, g -> g.copy(symbol = "S$i") }

    @Test
    fun groupsByConfidence() {
        val bands = Calibration.bands(guesses)
        assertEquals(listOf("50–54%", "55–59%", "65%+"), bands.map { it.label })
        assertEquals(listOf(2, 1, 1), bands.map { it.total })
        assertEquals(50.0, bands[0].hitRate, 0.0)
        assertEquals(53.0, bands[0].avgConfidence, 0.0)
    }

    @Test
    fun comparesWithSimpleRules() {
        val b = Calibration.benchmarks(guesses).associateBy { it.label }
        assertEquals(2, b.getValue("AI").right)
        assertEquals(1, b.getValue("Always up").right)
        // base rates: up, up, DOWN (after a 10%+ run-up), up -> right on reports 1 and 3
        assertEquals(2, b.getValue("Base rates").right)
        assertEquals(4, b.getValue("AI").total)
        assertTrue(Calibration.baseRateSaysUp(null))
        assertFalse(Calibration.baseRateSaysUp(15.0))
    }

    @Test
    fun brierPunishesConfidentMistakes() {
        // (0.52-1)^2, (0.54-0)^2, (0.42-0)^2, (0.70-0)^2
        val expected = (0.2304 + 0.2916 + 0.1764 + 0.49) / 4
        assertEquals(expected, Calibration.brier(guesses)!!, 1e-9)
        assertEquals(0.25, Calibration.brier(listOf(p(true, 50, 1.0), p(true, 50, -1.0)))!!, 1e-9)
    }

    @Test
    fun earlyAndFinalOnOneReportCountOnce() {
        val early = p(up = true, confidence = 52, actual = -6.6).copy(early = true)
        val final = p(up = true, confidence = 51, actual = -6.6)
        val other = p(up = false, confidence = 55, actual = 3.0).copy(symbol = "Y")
        val reports = Calibration.perReport(listOf(early, final, other))
        assertEquals(2, reports.size)
        assertFalse(reports.any { it.early })
        assertEquals(2, Calibration.benchmarks(listOf(early, final, other)).first().total)
    }

    @Test
    fun marginShrinksWithMoreResults() {
        assertEquals(31.0, Calibration.marginPct(10), 0.1)
        assertEquals(9.8, Calibration.marginPct(100), 0.1)
    }
}
