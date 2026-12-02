package com.eventradar.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eventradar.data.MarketTime
import com.eventradar.data.Prediction
import com.eventradar.data.RadarItem

// The sheet that opens when you tap a card: past reactions and the AI guesses.

/** Bottom sheet with one stock's past earnings reactions as a table. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistorySheet(
    item: RadarItem,
    predictions: List<Prediction>,
    onDismiss: () -> Unit,
    closes: List<com.eventradar.data.DailyClose>? = null,
    bigMoves: List<com.eventradar.data.BigMove> = emptyList(),
    onLoadChart: (String) -> Unit = {},
) {
    androidx.compose.runtime.LaunchedEffect(item.event.symbol) { onLoadChart(item.event.symbol) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.event.symbol, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(item.event.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            // 3 months of prices: past reports, big moves, the run-up and the AI's guesses
            val chart = closes?.let {
                com.eventradar.data.ChartData.forStock(
                    it, item.event,
                    pastReportDates = item.stats?.history?.map { m -> m.reportDate }.orEmpty(),
                    guesses = predictions,
                    bigMoveDates = bigMoves.filter { m -> m.symbol == item.event.symbol }.map { m -> m.date },
                )
            }
            if (chart != null) {
                PriceChart(chart, item.event.exchange, Modifier.padding(top = 12.dp))
                if (chart.reactionIndex == null) {
                    Text(
                        "Next report ${dayText(item.event.date)} (${relativeDay(item.daysUntil)})" +
                            if (chart.runUpFrom != null) "; the shaded part is the run-up into it." else ".",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (closes == null) {
                Text("Loading the chart…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp))
            }
            Text(
                "Price move after each past earnings report (history, not a forecast)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )

            val s = item.stats
            if (s == null || s.history.isEmpty()) {
                Text("No history available for this stock.")
            } else {
                PastMovesTable(s)
            }
            Text(
                "Next report: ${dayText(item.event.date)}, ${item.event.timing.label}" +
                    (MarketTime.releaseText(item.event.date, item.event.timing, exchange = item.event.exchange)
                        ?.let { " ($it your time)" } ?: "") +
                    ". Market reacts ${MarketTime.sessionText(item.event.reactionDay, exchange = item.event.exchange)} your time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
            predictions.forEach { AiGuessSection(it) }
        }
    }
}

@Composable
private fun PastMovesTable(s: com.eventradar.data.MoveStats) {
    Column {
            // header
            Text(
                "Before = the ${com.eventradar.data.MoveCalculator.RUN_UP_DAYS} trading days into the report. " +
                    "After = the reaction day.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                TableHeader("Report", Modifier.weight(1f))
                TableHeader("Before", Modifier.weight(1f), TextAlign.End)
                TableHeader("After", Modifier.weight(1.2f), TextAlign.End)
            }
            HorizontalDivider()
            s.history.forEach { m ->
                val up = m.changePct >= 0
                val color = if (up) UP_COLOR else DOWN_COLOR
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(m.reportDate.format(monthFormat), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        m.runUpPct?.let { "%+.1f%%".format(it) } ?: "–", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
                        color = m.runUpPct?.let { if (it >= 0) UP_COLOR else DOWN_COLOR } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        (if (up) "▲ " else "▼ ") + "%+.1f%%".format(m.changePct), Modifier.weight(1.2f),
                        style = MaterialTheme.typography.bodyLarge, color = color,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
                    )
                }
                HorizontalDivider()
            }

            // summary
            Row(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                SummaryCell("Average", "±%.1f%%".format(s.avgMovePct), Modifier.weight(1f))
                SummaryCell("Biggest", "±%.1f%%".format(s.maxMovePct), Modifier.weight(1f))
                SummaryCell("Up / Down", "${s.ups} / ${s.downs}", Modifier.weight(1f))
            }
    }
}

@Composable
private fun TableHeader(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        text, modifier, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary, textAlign = align,
    )
}

@Composable
private fun SummaryCell(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

private val monthFormat = java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", java.util.Locale.ENGLISH)
