package com.eventradar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eventradar.data.Calibration
import com.eventradar.data.ChartData
import com.eventradar.data.DailyClose
import com.eventradar.data.Prediction
import java.time.format.DateTimeFormatter
import java.util.Locale

// The "AI record" tab: every report the AI guessed, newest first, with a price chart on tap.

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** The early and/or final guess on one report. */
private class Report(val guesses: List<Prediction>) {
    val first = guesses.first()
    val early = guesses.firstOrNull { it.early }
    val final = guesses.firstOrNull { !it.early }
    /** The guess that counts: the final one if there is one. */
    val counted = final ?: early!!
    val scored get() = counted.resolved
}

@Composable
fun AiRecordScreen(
    state: UiState,
    onLoadChart: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf<String?>(null) } // eventKey
    var showDetails by remember { mutableStateOf(false) }
    if (showDetails) ScorecardSheet(state.predictions, onDismiss = { showDetails = false })

    val reports = state.predictions.groupBy { it.eventKey }.values.map { Report(it) }
        .sortedWith(compareByDescending<Report> { it.first.reportDate }.thenBy { it.first.symbol })
    open?.let { key ->
        reports.firstOrNull { it.first.eventKey == key }?.let { r ->
            ReportSheet(r, state.charts[r.first.symbol], onLoadChart, onDismiss = { open = null })
        }
    }

    val waiting = reports.filter { !it.scored }
    val scored = reports.filter { it.scored }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { SummaryCard(state.predictions, onDetails = { showDetails = true }) }
        if (state.bigMoves.isNotEmpty()) {
            item { SectionHeader("Big moves of your stocks (${state.bigMoves.size})") }
            items(state.bigMoves, key = { "m" + it.key }) { BigMoveCard(it) }
        }
        if (reports.isEmpty()) {
            item {
                Text(
                    "No AI guesses yet. They are made about a week before a report (and updated the day before), " +
                        "for your stocks and for the companies in Explore.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (waiting.isNotEmpty()) {
            item { SectionHeader("Waiting for results (${waiting.size})") }
            items(waiting, key = { "w" + it.first.eventKey }) { r -> ReportCard(r) { open = r.first.eventKey } }
        }
        if (scored.isNotEmpty()) {
            item { SectionHeader("Scored (${scored.size})") }
            items(scored, key = { "s" + it.first.eventKey }) { r -> ReportCard(r) { open = r.first.eventKey } }
        }
    }
}

@Composable
private fun SummaryCard(predictions: List<Prediction>, onDetails: () -> Unit) {
    val reports = Calibration.perReport(predictions)
    val right = reports.count { it.correct == true }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (reports.isEmpty()) "No results yet"
                else "$right of ${reports.size} reports right (%.0f%%)".format(100.0 * right / reports.size),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "A guess is scored on the price from when it was made to the reaction day's close, so a move before " +
                    "the report counts too. A coin flip gets 50%; with ${reports.size} result(s), luck alone can move " +
                    "this by about ±%.0f points.".format(Calibration.marginPct(reports.size)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            TextButton(onClick = onDetails, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text("Details and calibration ›")
            }
        }
    }
}

/** A ±8% day that wasn't an earnings reaction: the reason and what happened after. */
@Composable
private fun BigMoveCard(m: com.eventradar.data.BigMove) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "  " + "%+.1f%%".format(m.movePct), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = if (m.up) UP_COLOR else DOWN_COLOR,
                )
                Text(
                    "  " + m.date.format(DAY) + (m.marketPct?.let { " · market " + "%+.1f%%".format(it) } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            m.theme?.let {
                Text(
                    "🔥 $it", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(
                (m.reason ?: "Looking for the reason…") + (m.category?.let { " (${it.label})" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
            m.strength?.let {
                Text(
                    "Explanation: ${it.label}", style = MaterialTheme.typography.labelSmall,
                    color = if (it == com.eventradar.data.ReasonStrength.WEAK) DOWN_COLOR
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            m.headlines.forEach {
                Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val after = listOfNotNull(
                m.after1?.let { "next day " + "%+.1f%%".format(it) },
                m.after5?.let { "5 days " + "%+.1f%%".format(it) },
                m.after20?.let { "20 days " + "%+.1f%%".format(it) },
            )
            Text(
                if (after.isEmpty()) "Since then: too early to tell"
                else "Since then, vs the market: " + after.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                com.eventradar.data.BigMoves.historyText(m.movePct),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun ReportCard(r: Report, onClick: () -> Unit) {
    val p = r.first
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "  ${p.name}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                r.counted.correct?.let { ok ->
                    Text(
                        if (ok) "✓" else "✗", style = MaterialTheme.typography.titleLarge,
                        color = if (ok) UP_COLOR else DOWN_COLOR, fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                "Report ${p.reportDate.format(DAY)}, ${p.timing.label}" + if (p.background) " · Explore" else " · your stock",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            r.early?.let { GuessRow("Early", it) }
            r.final?.let { GuessRow("Final", it) }
            val c = r.counted
            Text(
                if (c.resolved) resultText(c) else "Result after the ${c.reactionDay.format(DAY)} close",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (c.resolved) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                "Tap for the chart ›", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun GuessRow(label: String, g: Prediction) {
    Row(Modifier.padding(top = 4.dp)) {
        Text("$label: ", style = MaterialTheme.typography.bodyMedium)
        Text(
            (if (g.up) "▲ Up" else "▼ Down") + " ${g.confidence}%",
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = if (g.up) UP_COLOR else DOWN_COLOR,
        )
        Text(
            listOfNotNull(
                g.priceAtGuess?.let { " at " + g.exchange.price(it) },
                " · " + ChartData.guessDay(g).format(DAY),
            ).joinToString(""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "−10.7% since the final guess (before the report +3.4%, reaction day −13.6%)" */
private fun resultText(c: Prediction): String {
    val since = c.sinceGuessPct ?: return "Reaction day " + "%+.1f%%".format(c.actualPct)
    return "%+.1f%%".format(since) + " since the ${if (c.early) "early" else "final"} guess" +
        (c.beforeReportPct?.let {
            " (before the report " + "%+.1f%%".format(it) + ", reaction day " + "%+.1f%%".format(c.actualPct) + ")"
        } ?: "")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportSheet(r: Report, closes: List<DailyClose>?, onLoadChart: (String) -> Unit, onDismiss: () -> Unit) {
    val p = r.first
    LaunchedEffect(p.symbol) { onLoadChart(p.symbol) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("${p.symbol} · ${p.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Report ${p.reportDate.format(DAY)}, ${p.timing.label} · market reacts ${p.reactionDay.format(DAY)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val chart = closes?.let { ChartData.build(it, r.guesses) }
            when {
                closes == null -> Row(Modifier.fillMaxWidth().height(220.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp))
                    Text("Loading prices…")
                }
                chart == null -> Text("No price data.", modifier = Modifier.padding(vertical = 24.dp))
                else -> PriceChart(chart, p.exchange, Modifier.padding(top = 12.dp))
            }
            val c = r.counted
            if (c.resolved) {
                Text(
                    (if (c.correct == true) "✓ Right: " else "✗ Wrong: ") + resultText(c),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            r.guesses.sortedBy { !it.early }.forEach { AiGuessSection(it) }
        }
    }
}
