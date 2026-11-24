package com.eventradar.work

import com.eventradar.data.EarlyMove
import com.eventradar.data.EarningsEvent
import com.eventradar.data.Prediction
import com.eventradar.data.RadarItem
import com.eventradar.data.Timing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class EventAlertsTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun t(s: String) = LocalDateTime.parse(s)

    private val dellGuess = Prediction(
        "DELL", "Dell", d("2026-11-24"), Timing.AFTER_CLOSE, d("2026-11-25"),
        up = true, confidence = 55, reasoning = "", headlines = emptyList(), createdAtMillis = 0,
    )
    private val dellItem = RadarItem(
        EarningsEvent("DELL", "Dell", d("2026-11-24"), Timing.AFTER_CLOSE, null, null),
        stats = null, daysUntil = 0, inPortfolio = true,
    )

    @Test
    fun guessAlertOnlyBeforeTheReportAndOnce() {
        val before = EventAlerts.due(listOf(dellItem), listOf(dellGuess), emptySet(), t("2026-11-24T10:00"))
        assertEquals(listOf("ai|DELL|2026-11-24"), before.map { it.key })
        assertTrue(before[0].title.contains("▲ Up · 55%"))

        // already sent → nothing new
        assertTrue(EventAlerts.due(listOf(dellItem), listOf(dellGuess), setOf("ai|DELL|2026-11-24"), t("2026-11-24T10:00")).isEmpty())
        // after the numbers are out the guess is no longer news
        assertTrue(EventAlerts.due(listOf(dellItem), listOf(dellGuess), emptySet(), t("2026-11-24T16:05")).isEmpty())
    }

    @Test
    fun earlyMoveAlertPerSession() {
        val ah = dellItem.copy(earlyMove = EarlyMove(8.34, 545.1, false, t("2026-11-24T17:30")))
        val a = EventAlerts.due(listOf(ah), listOf(dellGuess), emptySet(), t("2026-11-24T17:45")).single()
        assertEquals("early|DELL|2026-11-24|after-hours", a.key)
        assertEquals("⚡ DELL after-hours +8.3%", a.title)
        assertTrue(a.text.contains("AI guessed ▲ Up"))

        // next morning's pre-market is a new alert
        val pre = dellItem.copy(earlyMove = EarlyMove(6.0, 534.0, true, t("2026-11-25T08:00")))
        val b = EventAlerts.due(listOf(pre), listOf(dellGuess), setOf(a.key), t("2026-11-25T08:10")).single()
        assertEquals("early|DELL|2026-11-24|pre-market", b.key)
    }

    @Test
    fun resultAlertOnlyForRecentResults() {
        val scored = dellGuess.copy(actualPct = 6.1)
        val r = EventAlerts.due(emptyList(), listOf(scored), emptySet(), t("2026-11-25T16:40")).single()
        assertEquals("✓ DELL closed +6.1%: AI guess right", r.title)
        assertTrue(r.text.contains("1 of 1 right"))
        // a result from weeks ago is history, not news
        assertTrue(EventAlerts.due(emptyList(), listOf(scored), emptySet(), t("2026-12-20T16:40")).isEmpty())
    }

    @Test
    fun pruneDropsOldKeys() {
        val keys = setOf("ai|DELL|2026-11-24", "result|SYM|2026-10-01")
        assertEquals(setOf("ai|DELL|2026-11-24"), EventAlerts.prune(keys, d("2026-11-25")))
    }
}
