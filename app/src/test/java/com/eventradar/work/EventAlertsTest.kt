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
        assertTrue(r.text.contains("1 of 1 reports right"))
        // a result from weeks ago is history, not news
        assertTrue(EventAlerts.due(emptyList(), listOf(scored), emptySet(), t("2026-12-20T16:40")).isEmpty())
    }

    @Test
    fun resultIsScoredFromTheGuess() {
        // DELL: guessed UP at $334.91 on 23 Nov; fell to $297.06 by the 25 Nov close, the report day itself +0.6%
        val scored = dellGuess.copy(actualPct = 0.6, priceAtGuess = 334.91, sinceGuessPct = -11.3, beforeReportPct = -11.8)
        assertEquals(false, scored.correct)
        val r = EventAlerts.due(emptyList(), listOf(scored), emptySet(), t("2026-11-25T16:40")).single()
        assertEquals("✗ DELL -11.3% since the AI guess: wrong", r.title)
        assertTrue(r.text, r.text.contains("Before the report -11.8%, report day +0.6%"))
    }

    @Test
    fun bigMoveAlertOnceTheReasonIsKnown() {
        val m = com.eventradar.data.BigMove(
            "BE", "Bloom Energy", d("2026-12-01"), 17.3, 227.22,
            reason = "SpaceX plans to use its fuel cells to power an AI data centre.",
            category = com.eventradar.data.MoveCategory.PARTNERSHIP,
        )
        val a = EventAlerts.due(emptyList(), emptyList(), emptySet(), t("2026-12-01T15:00"), bigMoves = listOf(m)).single()
        assertEquals("big|BE|2026-12-01", a.key)
        assertEquals("⚡ BE +17.3% today", a.title)
        assertTrue(a.text, a.text.startsWith("SpaceX plans") && a.text.contains("(partnership / contract)") && a.text.contains("55%"))
        // no reason yet -> wait
        assertTrue(EventAlerts.due(emptyList(), emptyList(), emptySet(), t("2026-12-01T15:00"), bigMoves = listOf(m.copy(reason = null))).isEmpty())
    }

    @Test
    fun oneAlertForAThemeAndAWarningForWeakReasons() {
        fun mv(s: String, pct: Double, theme: String?, strength: com.eventradar.data.ReasonStrength) =
            com.eventradar.data.BigMove(s, s, d("2026-12-03"), pct, 100.0, reason = "r $s", theme = theme, strength = strength)
        val moves = listOf(
            mv("PANW", 13.8, "Cybersecurity rally", com.eventradar.data.ReasonStrength.CLEAR),
            mv("FTNT", 12.1, "Cybersecurity rally", com.eventradar.data.ReasonStrength.LIKELY),
            mv("BAH", 11.0, null, com.eventradar.data.ReasonStrength.WEAK),
        )
        val theme = com.eventradar.data.MoveTheme(
            d("2026-12-03"), "Cybersecurity rally", "An NSA push for quantum-safe encryption.",
            listOf("PANW", "FTNT"), listOf("CSCO" to 0.8),
        )
        val alerts = EventAlerts.due(emptyList(), emptyList(), emptySet(), t("2026-12-03T15:00"), bigMoves = moves, themes = listOf(theme))
        assertEquals(listOf("theme|Cybersecurity rally|2026-12-03", "big|BAH|2026-12-03"), alerts.map { it.key })
        assertEquals("🔥 Cybersecurity rally: PANW +13.8%, FTNT +12.1%", alerts[0].title)
        assertTrue(alerts[0].text, alerts[0].text.contains("Your related stocks that moved less: CSCO +0.8%"))
        assertTrue(alerts[1].text, alerts[1].text.contains("Weak explanation"))
    }

    @Test
    fun rallyAlertOnlyWhenBigAndBeforeTheReport() {
        val history = com.eventradar.data.MoveStats(
            8.0, 12.0, 2,
            listOf(
                com.eventradar.data.PastMove(d("2026-08-28"), -5.0, runUpPct = 6.0),
                com.eventradar.data.PastMove(d("2026-05-29"), 3.0, runUpPct = 1.0),
            ),
        )
        val rally = dellItem.copy(
            stats = history,
            runUp = com.eventradar.data.RunUp(20.5, d("2026-11-16"), 334.91, t("2026-11-23T16:00"), live = false),
        )
        val a = EventAlerts.due(listOf(rally), emptyList(), emptySet(), t("2026-11-23T20:00")).single()
        assertEquals("rally|DELL|2026-11-24", a.key)
        assertEquals("📈 DELL +20.5% in the 5 trading days before its report", a.title)
        assertTrue(a.text, a.text.contains("Aug +6% → -5% (fell 1 of 1)"))

        // small run-up: no alert; after the release: no alert
        val small = rally.copy(runUp = rally.runUp!!.copy(pct = 3.0))
        assertTrue(EventAlerts.due(listOf(small), emptyList(), emptySet(), t("2026-11-23T20:00")).isEmpty())
        assertTrue(EventAlerts.due(listOf(rally), emptyList(), emptySet(), t("2026-11-24T16:30")).isEmpty())
    }

    @Test
    fun earlyAndUpdatedGuessAlertsAndOneResult() {
        val early = dellGuess.copy(up = false, early = true)
        val a = EventAlerts.due(listOf(dellItem), listOf(early), emptySet(), t("2026-11-18T10:00")).single()
        assertEquals("ai|DELL|2026-11-24|early", a.key)
        assertTrue(a.title, a.title.startsWith("🤖 Early AI guess for DELL: ▼ Down"))

        val final = dellGuess // ▲ 55%
        val b = EventAlerts.due(listOf(dellItem), listOf(early, final), setOf(a.key), t("2026-11-23T10:00")).single()
        assertEquals("ai|DELL|2026-11-24", b.key)
        assertEquals("🤖 Updated AI guess for DELL: ▲ Up · 55% (was ▼ 55%)", b.title)

        // both scored: one result notification about the final guess, mentioning the early one
        val scored = listOf(early.copy(actualPct = -8.0), final.copy(actualPct = -8.0))
        val r = EventAlerts.due(emptyList(), scored, emptySet(), t("2026-11-25T16:40")).single()
        assertEquals("result|DELL|2026-11-24", r.key)
        assertEquals("✗ DELL closed -8.0%: AI guess wrong", r.title)
        // counted once per report: the final guess was wrong
        assertTrue(r.text, r.text.contains("Early guess ▼ 55% ✓") && r.text.contains("0 of 1 reports right"))
    }

    @Test
    fun pruneDropsOldKeys() {
        val keys = setOf("ai|DELL|2026-11-24", "result|SYM|2026-10-01")
        assertEquals(setOf("ai|DELL|2026-11-24"), EventAlerts.prune(keys, d("2026-11-25")))
    }
}
