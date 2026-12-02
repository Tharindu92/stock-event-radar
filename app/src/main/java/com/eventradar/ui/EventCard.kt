package com.eventradar.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eventradar.data.MarketTime
import com.eventradar.data.Prediction
import com.eventradar.data.RadarItem

// The card for one upcoming report, used on Upcoming and Explore.

@Composable
internal fun EventCard(
    item: RadarItem,
    predictions: List<Prediction>,
    onClick: () -> Unit,
    onWatch: (() -> Unit)? = null,
) {
    val e = item.event
    val urgent = item.daysUntil <= 2
    Card(
        onClick = onClick,
        colors = if (urgent) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.symbol, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (item.inPortfolio) AssistChip(onClick = {}, label = { Text("Owned") })
                onWatch?.let { AssistChip(onClick = it, label = { Text("＋ Watch") }) }
            }
            Text(
                "Reports ${dayText(e.date)} (${relativeDay(item.daysUntil)}), ${e.timing.label}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Your time: " + listOfNotNull(
                    MarketTime.releaseText(e.date, e.timing, exchange = e.exchange)?.let { "results $it" },
                    "market reacts ${MarketTime.sessionText(e.reactionDay, exchange = e.exchange)}" +
                        if (e.exchange.isUs) "" else " (${e.exchange.label})",
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            item.runUp?.let { RunUpLine(it, e.exchange) }
            item.earlyMove?.let { EarlyMoveLine(it, e.reactionDay) }
            item.reactionPct?.let { pct ->
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Reacted: ", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "%+.1f%%".format(pct),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (pct >= 0) UP_COLOR else DOWN_COLOR,
                    )
                    Text(
                        " on ${e.reactionDay.format(dayMonth)} (close vs. the day before)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.padding(top = 6.dp))
            val s = item.stats
            if (s != null) {
                Text(
                    "Typical earnings move ±%.1f%%".format(s.avgMovePct),
                    style = MaterialTheme.typography.titleMedium,
                    color = moveColor(s.avgMovePct),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Biggest ±%.1f%% · last %d reports".format(s.maxMovePct, s.samples),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s.history.isNotEmpty()) {
                    Text(
                        "Past reports: ${s.ups} up · ${s.downs} down  ·  Tap for history ›",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else {
                Text("No move history available", style = MaterialTheme.typography.bodySmall)
            }
            e.epsForecast?.let {
                Text(
                    "Analysts expect EPS $it" + (e.marketCap?.let { cap -> " · cap $cap" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            predictions.forEach { AiGuessLine(it) }
            if (predictions.isEmpty() && tooLateToGuess(e)) {
                Text(
                    "🤖 No AI guess: too late for a fair one. Guesses are only made before the results " +
                        "could be known (by midnight before a morning report).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** The guess deadline for this report has passed (see guessDeadlineNy). */
private fun tooLateToGuess(e: com.eventradar.data.EarningsEvent): Boolean =
    !java.time.ZonedDateTime.now(com.eventradar.data.MarketTime.NEW_YORK).toLocalDateTime()
        .isBefore(com.eventradar.data.guessDeadlineNy(e.date, e.timing, e.exchange))

/**
 * Size of the typical move, deliberately NOT red/green (those mean direction):
 * light purple for ≥5%, strong purple for ≥8%.
 */
@Composable
private fun moveColor(pct: Double?): Color = when {
    pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
    pct >= 8 -> Color(0xFFB388FF)
    pct >= 5 -> Color(0xFFD1C4E9)
    else -> MaterialTheme.colorScheme.onSurface
}

private val dayMonth = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)

/** "📈 Before the report: +20.5% in 5 trading days" plus a warning when the run-up is big. */
@Composable
private fun RunUpLine(r: com.eventradar.data.RunUp, exchange: com.eventradar.data.Exchange) {
    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (r.pct >= 0) "📈 Before the report: " else "📉 Before the report: ", style = MaterialTheme.typography.bodyMedium)
            Text(
                "%+.1f%%".format(r.pct),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (r.pct >= 0) UP_COLOR else DOWN_COLOR,
            )
            Text(
                " in ${com.eventradar.data.MoveCalculator.RUN_UP_DAYS} trading days",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val source = if (r.live) "live %s at %s your time".format(exchange.price(r.price), MarketTime.local(r.asOf))
        else "close ${exchange.price(r.price)}"
        Text(
            "Since the ${r.fromDate.format(dayMonth)} close · $source",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val (upShare, reports) = com.eventradar.data.BaseRates.afterRunUp(r.pct)
        Text(
            "History: after a similar week, %.0f%% of stocks rose after their report (%,d reports)".format(upShare, reports),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (kotlin.math.abs(r.pct) >= com.eventradar.work.EventAlerts.RALLY_ALERT_PCT) {
            Text(
                if (r.pct > 0) "Big rally: good news may already be in the price, so even good results can drop it."
                else "Big slide: bad news may already be in the price, so the reaction can bounce back up.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

/** "⚡ After-hours: +12.2% ($34.89, Tue 05:29 your time)" plus a reminder of what gets scored. */
@Composable
private fun EarlyMoveLine(m: com.eventradar.data.EarlyMove, reactionDay: java.time.LocalDate) {
    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    m.overnight -> "🌙 Overnight (Trading 212): "
                    m.preMarket -> "⚡ Pre-market: "
                    else -> "⚡ After-hours: "
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "%+.1f%%".format(m.pct),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (m.pct >= 0) UP_COLOR else DOWN_COLOR,
            )
            Text(
                "  (\$%.2f, %s your time)".format(m.price, MarketTime.local(m.asOf)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "Early trading with few trades; it often changes. The real move is the close at " +
                "${MarketTime.local(reactionDay.atTime(16, 0))} your time.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- Explore
