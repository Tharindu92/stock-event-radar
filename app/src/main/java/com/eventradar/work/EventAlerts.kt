package com.eventradar.work

import com.eventradar.data.MarketTime
import com.eventradar.data.Prediction
import com.eventradar.data.RadarItem
import com.eventradar.data.Timing
import com.eventradar.data.publishTimeNy
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One push notification. [key] makes sure it is sent only once. */
data class Alert(val key: String, val title: String, val text: String)

/**
 * Decides which "something happened" notifications are due: a new AI guess, the first
 * after-hours / pre-market move, and the final result. Pure logic, so it can be unit-tested.
 */
object EventAlerts {
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    private fun dir(up: Boolean) = if (up) "▲ Up" else "▼ Down"

    /** [nowNy] is the current US Eastern time. */
    fun due(
        items: List<RadarItem>,
        predictions: List<Prediction>,
        already: Set<String>,
        nowNy: LocalDateTime,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): List<Alert> {
        val alerts = mutableListOf<Alert>()
        val byKey = items.associateBy { "${it.event.symbol}|${it.event.date}" }

        // 1. New AI guess, only while it is still a forecast (before the numbers are out).
        for (p in predictions) {
            if (p.resolved || !nowNy.isBefore(publishTimeNy(p.reportDate, p.timing))) continue
            val typical = byKey[p.key]?.stats?.let { " Typical move ±%.1f%%.".format(it.avgMovePct) } ?: ""
            alerts += Alert(
                key = "ai|${p.key}",
                title = "🤖 AI guess for ${p.symbol}: ${dir(p.up)} · ${p.confidence}%",
                text = "Reports ${p.reportDate.format(day)} ${timingText(p.timing)}" +
                    (MarketTime.releaseText(p.reportDate, p.timing, zone)?.let { " ($it your time)" } ?: "") +
                    ".$typical Experimental guess, not advice.",
            )
        }

        // 2. First after-hours / pre-market move after the report.
        for (item in items) {
            val m = item.earlyMove ?: continue
            val e = item.event
            val session = if (m.preMarket) "pre-market" else "after-hours"
            val guess = predictions.firstOrNull { it.key == "${e.symbol}|${e.date}" }
                ?.let { " AI guessed ${dir(it.up)}." } ?: ""
            alerts += Alert(
                key = "early|${e.symbol}|${e.date}|$session",
                title = "⚡ ${e.symbol} $session %+.1f%%".format(m.pct),
                text = "\$%.2f at %s your time.%s Few trades so far; the real move is the close at %s your time."
                    .format(m.price, MarketTime.local(m.asOf, zone), guess, MarketTime.local(e.reactionDay.atTime(16, 0), zone)),
            )
        }

        // 3. Result, for guesses scored in the last few days (not old history).
        val scored = predictions.filter { it.resolved }
        for (p in scored) {
            if (p.reactionDay.isBefore(nowNy.toLocalDate().minusDays(3))) continue
            val right = scored.count { it.correct == true }
            alerts += Alert(
                key = "result|${p.key}",
                title = "${if (p.correct == true) "✓" else "✗"} ${p.symbol} closed %+.1f%%: AI guess %s"
                    .format(p.actualPct, if (p.correct == true) "right" else "wrong"),
                text = "AI guessed ${dir(p.up)} · ${p.confidence}%. Track record: $right of ${scored.size} right.",
            )
        }
        return alerts.filter { it.key !in already }
    }

    /** Drops keys older than ~2 weeks so the stored set stays small. */
    fun prune(keys: Set<String>, today: LocalDate): Set<String> = keys.filter { key ->
        val date = key.split("|").getOrNull(2)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        date == null || !date.isBefore(today.minusDays(14))
    }.toSet()

    private fun timingText(t: Timing) = when (t) {
        Timing.BEFORE_OPEN -> "before the open"
        Timing.AFTER_CLOSE -> "after the close"
        Timing.UNKNOWN -> "(time not announced)"
    }
}
