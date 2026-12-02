package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ChartDataTest {
    private val ny = ZoneId.of("America/New_York")
    private val closes = listOf(
        "2026-11-20" to 106.73, "2026-11-23" to 113.67, "2026-11-24" to 110.63, "2026-11-25" to 107.97,
        "2026-11-27" to 112.89, "2026-11-30" to 116.73, "2026-12-01" to 100.85, "2026-12-02" to 101.50,
    ).map { (d, c) -> DailyClose(LocalDate.parse(d), c) }

    private fun guess(at: String, early: Boolean, price: Double) = Prediction(
        symbol = "RBRK", name = "Rubrik", reportDate = LocalDate.parse("2026-11-30"), timing = Timing.AFTER_CLOSE,
        reactionDay = LocalDate.parse("2026-12-01"), up = true, confidence = 52, reasoning = "", headlines = emptyList(),
        createdAtMillis = java.time.LocalDateTime.parse(at).atZone(ny).toInstant().toEpochMilli(),
        early = early, priceAtGuess = price,
    )

    @Test
    fun marksTheGuessesTheReportAndTheReaction() {
        // RBRK: early guess Wed 25 Nov 13:20, final guess Sun 29 Nov (-> Friday's close)
        val early = guess("2026-11-25T13:20", early = true, price = 107.97)
        val final = guess("2026-11-29T00:21", early = false, price = 112.89)
        val c = ChartData.build(closes, listOf(early, final), before = 2, after = 1)!!

        assertEquals(LocalDate.parse("2026-11-23"), c.closes.first().date) // 2 days before the early guess
        assertEquals(LocalDate.parse("2026-12-02"), c.closes.last().date)  // 1 day after the reaction
        assertEquals(listOf(2, 3), c.marks.map { it.index })               // Wed 25 Nov, Fri 27 Nov
        assertEquals(listOf(true, false), c.marks.map { it.early })
        assertEquals(4, c.reportIndex)   // Mon 30 Nov close, results after it
        assertEquals(5, c.reactionIndex) // Tue 1 Dec
    }

    @Test
    fun beforeTheReactionDayThereIsNoReactionPoint() {
        val c = ChartData.build(closes.take(5), listOf(guess("2026-11-25T13:20", true, 107.97)))!!
        assertEquals(null, c.reactionIndex)
        assertEquals(4, c.reportIndex)
    }
}
