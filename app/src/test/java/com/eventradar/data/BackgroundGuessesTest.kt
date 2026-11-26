package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BackgroundGuessesTest {
    private fun ev(sym: String, date: String, timing: Timing, capBillions: Long?) = EarningsEvent(
        sym, sym, LocalDate.parse(date), timing, null,
        capBillions?.let { "$" + "%,d".format(it * 1_000_000_000L) },
    )

    private val now = LocalDateTime.parse("2026-11-24T10:00") // Tue 10:00 New York

    @Test
    fun picksTheLargestUnwatchedCompaniesAboutToReport() {
        val events = listOf(
            ev("DELL", "2026-11-24", Timing.AFTER_CLOSE, 212),   // watched
            ev("HPQ", "2026-11-24", Timing.AFTER_CLOSE, 30),
            ev("ADSK", "2026-11-24", Timing.AFTER_CLOSE, 60),
            ev("TINY", "2026-11-24", Timing.AFTER_CLOSE, 2),     // too small
            ev("NOTIME", "2026-11-24", Timing.UNKNOWN, 90),      // unknown reaction day
            ev("ADI", "2026-11-24", Timing.BEFORE_OPEN, 183),    // already published at 09:00
            ev("DE", "2026-11-25", Timing.BEFORE_OPEN, 130),     // tomorrow morning: still ahead
            ev("LATER", "2026-11-30", Timing.AFTER_CLOSE, 500),  // 6 days ahead: early guess
            ev("FAR", "2026-12-04", Timing.AFTER_CLOSE, 500),    // 10 days ahead: too far
        )
        val picked = BackgroundGuesses.pick(events, watched = setOf("DELL"), alreadyGuessed = emptySet(), nowNy = now)
        // ordered by guess deadline, then by size
        assertEquals(listOf("ADSK", "HPQ", "DE", "LATER"), picked.map { it.event.symbol })
        assertEquals(listOf(false, false, false, true), picked.map { it.early })

        // Wed 01:00: DE reports before the open and may already be in the news from 06:00 -> too late.
        val night = BackgroundGuesses.pick(events, setOf("DELL"), emptySet(), LocalDateTime.parse("2026-11-25T01:00"))
        assertEquals(listOf("LATER"), night.map { it.event.symbol })
    }

    @Test
    fun earlyThenFinalGuess() {
        val e = listOf(ev("MRVL", "2026-12-01", Timing.AFTER_CLOSE, 115))
        // Wed 25 Nov: 6 days ahead -> early guess
        assertEquals(listOf(true), BackgroundGuesses.pick(e, emptySet(), emptySet(), now.plusDays(1)).map { it.early })
        // early done -> nothing until the day before
        assertEquals(0, BackgroundGuesses.pick(e, emptySet(), setOf("MRVL|2026-12-01|early"), now.plusDays(2)).size)
        // Mon 30 Nov -> final guess
        val mon = LocalDateTime.parse("2026-11-30T12:00")
        assertEquals(listOf(false), BackgroundGuesses.pick(e, emptySet(), setOf("MRVL|2026-12-01|early"), mon).map { it.early })
        assertEquals(0, BackgroundGuesses.pick(e, emptySet(), setOf("MRVL|2026-12-01|early", "MRVL|2026-12-01"), mon).size)
    }

    @Test
    fun skipsGuessedAndKeepsTheDailyLimit() {
        val many = (1..12).map { ev("S$it", "2026-11-24", Timing.AFTER_CLOSE, 100L + it) }
        val picked = BackgroundGuesses.pick(many, emptySet(), setOf("S12|2026-11-24"), now)
        // top 8 by size are S12..S5; S12 is done; at most MAX_PER_REFRESH per refresh
        assertEquals(listOf("S11", "S10", "S9", "S8", "S7"), picked.map { it.event.symbol })
    }

    @Test
    fun exploreListsTheBiggestUnwatchedPerDay() {
        val events = listOf(
            ev("BHP", "2026-12-01", Timing.UNKNOWN, 175),       // unknown time is fine for Explore
            ev("MRVL", "2026-12-01", Timing.AFTER_CLOSE, 115),
            ev("OWN", "2026-12-01", Timing.AFTER_CLOSE, 300),   // owned
            ev("SMALL", "2026-12-01", Timing.AFTER_CLOSE, 3),
            ev("RBRK", "2026-11-30", Timing.AFTER_CLOSE, 23),
            ev("FAR", "2026-12-10", Timing.AFTER_CLOSE, 900),   // more than 7 days ahead
        )
        val list = BackgroundGuesses.explore(events, setOf("OWN"), LocalDate.parse("2026-11-25"))
        assertEquals(listOf("RBRK", "BHP", "MRVL"), list.map { it.symbol })

        // a report from yesterday evening stays on its reaction day, then drops off
        val dell = ev("DELL", "2026-11-24", Timing.AFTER_CLOSE, 212)
        val early = ev("ADI", "2026-11-24", Timing.BEFORE_OPEN, 183)
        val wed = BackgroundGuesses.explore(listOf(dell, early), emptySet(), LocalDate.parse("2026-11-25"))
        assertEquals(listOf("DELL"), wed.map { it.symbol })
        assertEquals(emptyList<String>(), BackgroundGuesses.explore(listOf(dell), emptySet(), LocalDate.parse("2026-11-26")).map { it.symbol })
    }

    @Test
    fun parsesMarketCap() {
        assertEquals(2.1294004600e11, BackgroundGuesses.marketCap(ev("X", "2026-11-24", Timing.AFTER_CLOSE, null).copy(marketCap = "$212,940,046,000"))!!, 1.0)
    }
}
