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
    /** A run-up of this size (either way) before a report triggers a notification. */
    const val RALLY_ALERT_PCT = 8.0

    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    private fun dir(up: Boolean) = if (up) "▲ Up" else "▼ Down"

    /** [nowNy] is the current US Eastern time. */
    fun due(
        items: List<RadarItem>,
        predictions: List<Prediction>,
        already: Set<String>,
        nowNy: LocalDateTime,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        bigMoves: List<com.eventradar.data.BigMove> = emptyList(),
        themes: List<com.eventradar.data.MoveTheme> = emptyList(),
    ): List<Alert> {
        val alerts = mutableListOf<Alert>()
        val byKey = items.associateBy { "${it.event.symbol}|${it.event.date}" }

        // 1. New AI guess, only while it is still a forecast (before the numbers are out).
        for (p in predictions) {
            if (p.background || p.resolved || !nowNy.isBefore(publishTimeNy(p.reportDate, p.timing, p.exchange))) continue
            val typical = byKey[p.eventKey]?.stats?.let { " Typical move ±%.1f%%.".format(it.avgMovePct) } ?: ""
            val earlier = if (p.early) null else predictions.firstOrNull { it.early && it.eventKey == p.eventKey }
            val title = when {
                p.early -> "🤖 Early AI guess for ${p.symbol}: ${dir(p.up)} · ${p.confidence}%"
                earlier != null -> "🤖 Updated AI guess for ${p.symbol}: ${dir(p.up)} · ${p.confidence}%" +
                    " (was ${if (earlier.up) "▲" else "▼"} ${earlier.confidence}%)"
                else -> "🤖 AI guess for ${p.symbol}: ${dir(p.up)} · ${p.confidence}%"
            }
            alerts += Alert(
                key = "ai|${p.key}",
                title = title,
                text = "Reports ${p.reportDate.format(day)} ${timingText(p.timing)}" +
                    (MarketTime.releaseText(p.reportDate, p.timing, zone, p.exchange)?.let { " ($it your time)" } ?: "") +
                    ".$typical" + (if (p.early) " An updated guess follows the day before." else "") +
                    " Experimental guess, not advice.",
            )
        }

        // 2. Big run-up (or slide) in the days before the report, while the report is still ahead.
        for (item in items) {
            val r = item.runUp ?: continue
            val e = item.event
            if (kotlin.math.abs(r.pct) < RALLY_ALERT_PCT || !nowNy.isBefore(publishTimeNy(e.date, e.timing, e.exchange))) continue
            alerts += Alert(
                key = "rally|${e.symbol}|${e.date}",
                title = "${if (r.pct > 0) "📈" else "📉"} ${e.symbol} %+.1f%% in the %d trading days before its report"
                    .format(r.pct, com.eventradar.data.MoveCalculator.RUN_UP_DAYS),
                text = "Reports ${e.date.format(day)} ${timingText(e.timing)}" +
                    (MarketTime.releaseText(e.date, e.timing, zone, e.exchange)?.let { " ($it your time)" } ?: "") + ". " +
                    (if (r.pct > 0) "Good news may already be in the price, so even good results can drop it."
                    else "Bad news may already be in the price, so the reaction can bounce back up.") +
                    pastRunUps(item, r.pct) + " Not advice.",
            )
        }

        // 3. First after-hours / pre-market move after the report.
        for (item in items) {
            val m = item.earlyMove ?: continue
            val e = item.event
            val session = m.sessionName
            val guess = predictions.filter { it.eventKey == "${e.symbol}|${e.date}" }.minByOrNull { it.early }
                ?.let { " AI guessed ${dir(it.up)}." } ?: ""
            alerts += Alert(
                key = "early|${e.symbol}|${e.date}|$session",
                title = "⚡ ${e.symbol} $session %+.1f%%".format(m.pct),
                text = "\$%.2f at %s your time.%s Few trades so far; the real move is the close at %s your time."
                    .format(m.price, MarketTime.local(m.asOf, zone), guess, MarketTime.local(e.reactionDay.atTime(16, 0), zone)),
            )
        }

        // 4. Result, for guesses scored in the last few days (not old history).
        // One notification per report, even when it had an early and a final guess.
        val scored = com.eventradar.data.Calibration.perReport(predictions)
        val right = scored.count { it.correct == true }
        for ((eventKey, guesses) in predictions.filter { it.resolved && !it.background }.groupBy { it.eventKey }) {
            val p = guesses.minBy { it.early } // the final guess if there is one
            if (p.reactionDay.isBefore(nowNy.toLocalDate().minusDays(3))) continue
            val early = guesses.firstOrNull { it.early && it !== p }
                ?.let { " Early guess ${if (it.up) "▲" else "▼"} ${it.confidence}% ${if (it.correct == true) "✓" else "✗"}." } ?: ""
            val mark = if (p.correct == true) "✓" else "✗"
            val verdict = if (p.correct == true) "right" else "wrong"
            alerts += if (p.sinceGuessPct != null) Alert(
                key = "result|$eventKey",
                title = "$mark ${p.symbol} " + "%+.1f%%".format(p.sinceGuessPct) + " since the AI guess: $verdict",
                text = "AI guessed ${dir(p.up)} · ${p.confidence}%." +
                    (p.beforeReportPct?.let { " Before the report " + "%+.1f%%".format(it) + ", report day " }
                        ?: " Report day alone: ") + "%+.1f%%".format(p.actualPct) +
                    ".$early Track record: $right of ${scored.size} reports right.",
            ) else Alert(
                key = "result|$eventKey",
                title = "$mark ${p.symbol} closed " + "%+.1f%%".format(p.actualPct) + ": AI guess $verdict",
                text = "AI guessed ${dir(p.up)} · ${p.confidence}%.$early Track record: $right of ${scored.size} reports right.",
            )
        }
        // 5. Several of your stocks moving on one cause: one notification for the theme.
        val recent = { d: LocalDate -> !d.isBefore(nowNy.toLocalDate().minusDays(2)) }
        val inTheme = mutableSetOf<String>()
        for (t in themes) {
            val members = bigMoves.filter { it.date == t.date && it.symbol in t.symbols && it.reason != null }
            if (members.size < 2 || !recent(t.date)) continue
            inTheme += members.map { it.key }
            val peers = t.peers.joinToString { (s, pct) -> s + (pct?.let { " " + "%+.1f%%".format(it) } ?: "") }
            alerts += Alert(
                key = "theme|${t.name}|${t.date}",
                title = "🔥 ${t.name}: " + members.sortedByDescending { kotlin.math.abs(it.movePct) }
                    .joinToString { it.symbol + " " + "%+.1f%%".format(it.movePct) },
                text = t.summary + (if (peers.isNotEmpty()) " Your related stocks that moved less: $peers." else "") +
                    " " + com.eventradar.data.BigMoves.historyText(members.maxBy { kotlin.math.abs(it.movePct) }.movePct),
            )
        }

        // 6. Big moves of your stocks that aren't earnings reactions, once the reason is known.
        for (m in bigMoves) {
            if (m.reason == null || !recent(m.date) || m.key in inTheme) continue
            val whenText = if (m.date == nowNy.toLocalDate()) "today" else "on ${m.date.format(day)}"
            val weak = if (m.strength == com.eventradar.data.ReasonStrength.WEAK)
                " Weak explanation: the news found may not be the real reason." else ""
            alerts += Alert(
                key = "big|${m.symbol}|${m.date}",
                title = (if (m.up) "⚡ " else "🔻 ") + m.symbol + " " + "%+.1f%%".format(m.movePct) + " $whenText",
                text = m.reason + (m.category?.let { " (${it.label})" } ?: "") + weak + " " +
                    com.eventradar.data.BigMoves.historyText(m.movePct),
            )
        }
        return alerts.filter { it.key !in already }
    }

    /** Drops keys older than ~2 weeks so the stored set stays small. */
    fun prune(keys: Set<String>, today: LocalDate): Set<String> = keys.filter { key ->
        val date = key.split("|").getOrNull(2)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        date == null || !date.isBefore(today.minusDays(14))
    }.toSet()

    /** " Past reports after a similar rise: Aug +6% → −5%, …" from the stock's own history. */
    private fun pastRunUps(item: RadarItem, pct: Double): String {
        val similar = item.stats?.history.orEmpty().filter { m ->
            val r = m.runUpPct ?: return@filter false
            (r > 0) == (pct > 0) && kotlin.math.abs(r) >= 5
        }
        if (similar.isEmpty()) return ""
        val month = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
        val fell = similar.count { it.changePct < 0 }
        return " Past reports after a ${if (pct > 0) "rise" else "drop"} of 5%+: " +
            similar.joinToString { "%s %+.0f%% → %+.0f%%".format(it.reportDate.format(month), it.runUpPct, it.changePct) } +
            " (fell ${fell} of ${similar.size})."
    }

    private fun timingText(t: Timing) = when (t) {
        Timing.BEFORE_OPEN -> "before the open"
        Timing.AFTER_CLOSE -> "after the close"
        Timing.UNKNOWN -> "(time not announced)"
    }
}
