package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class UsageTest {
    private val nov = YearMonth.of(2026, 11)

    @Test
    fun addsCallsToTheRightMonth() {
        var h = Usage.add(emptyList(), nov, background = false, inputTokens = 4_000, outputTokens = 300)
        h = Usage.add(h, nov, background = true, inputTokens = 6_000, outputTokens = 500)
        h = Usage.add(h, nov.plusMonths(1), background = true, inputTokens = 1_000, outputTokens = 100)
        assertEquals(listOf(nov.plusMonths(1), nov), h.map { it.month })
        val n = h[1]
        assertEquals(2, n.calls)
        assertEquals(1, n.backgroundCalls)
        assertEquals(10_000L, n.inputTokens)
        assertEquals(800L, n.outputTokens)
    }

    @Test
    fun costFromListPrices() {
        // 10,000 in x $0.10/M + 800 out x $0.50/M = $0.001 + $0.0004
        val u = MonthUsage(nov, calls = 2, inputTokens = 10_000, outputTokens = 800)
        assertEquals(0.0014, u.costUsd, 1e-12)
        // 0.0014 over 25 days -> 30 days
        assertEquals(0.00168, u.projectedUsd(LocalDate.parse("2026-11-25"))!!, 1e-12)
        assertNull(u.projectedUsd(LocalDate.parse("2026-12-01")))
    }

    @Test
    fun keepsTwelveMonths() {
        var h = emptyList<MonthUsage>()
        for (i in 0 until 15) h = Usage.add(h, nov.plusMonths(i.toLong()), false, 1, 1)
        assertEquals(12, h.size)
        assertEquals(nov.plusMonths(14), h.first().month)
    }
}
