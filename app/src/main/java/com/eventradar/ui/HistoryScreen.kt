package com.eventradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eventradar.data.HistoryRow
import java.time.format.DateTimeFormatter
import java.util.Locale

private val UP = Color(0xFF2E9E5B)
private val DOWN = Color(0xFFE5484D)
private val BIG = Color(0xFFB388FF)
private val cellDate = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private enum class SortBy(val label: String) { BIGGEST("Biggest moves"), NAME("A–Z"), OWNED("Owned first") }

@Composable
fun HistoryScreen(state: UiState, onLoad: () -> Unit, modifier: Modifier = Modifier) {
    var sort by rememberSaveable { mutableStateOf(SortBy.BIGGEST) }
    LaunchedEffect(Unit) { if (state.history.isEmpty()) onLoad() }

    val rows = when (sort) {
        SortBy.BIGGEST -> state.history.sortedByDescending { it.stats?.avgMovePct ?: -1.0 }
        SortBy.NAME -> state.history.sortedBy { it.symbol }
        SortBy.OWNED -> state.history.sortedWith(compareBy({ !it.inPortfolio }, { -(it.stats?.avgMovePct ?: -1.0) }))
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
        item {
            Text(
                "How each stock moved after its last 4 earnings reports (newest left). " +
                    "History only, not a forecast.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SortBy.entries.forEach { s ->
                    FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                }
            }
            state.historyProgress?.let { (done, total) ->
                Text("Loading history $done / $total…", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else done / total.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }
            if (state.history.isEmpty() && state.historyProgress == null) {
                Button(onClick = onLoad, modifier = Modifier.padding(top = 8.dp)) { Text("Load history") }
            }
            if (state.history.isNotEmpty()) HeaderRow()
        }
        items(rows, key = { it.symbol }) { row ->
            HistoryTableRow(row)
            HorizontalDivider()
        }
    }
}

@Composable
private fun HeaderRow() {
    val style = MaterialTheme.typography.labelSmall
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Stock", Modifier.width(70.dp), style = style, color = color)
        Text("Latest  →  older reports", Modifier.weight(1f), style = style, color = color, textAlign = TextAlign.Center)
        Text("Avg", Modifier.width(52.dp), style = style, color = color, textAlign = TextAlign.End)
    }
    HorizontalDivider()
}

@Composable
private fun HistoryTableRow(row: HistoryRow) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(70.dp)) {
            Text(row.symbol, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            val sub = when {
                row.nextReport != null -> "📅 " + row.nextReport.format(shortDay)
                row.inPortfolio -> "Owned"
                else -> "Watching"
            }
            Text(
                sub, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                color = if (row.nextReport != null) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val history = row.stats?.history.orEmpty().take(4)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (history.isEmpty()) {
                Text(
                    "No history", Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            history.forEach { m ->
                val color = if (m.changePct >= 0) UP else DOWN
                Column(
                    Modifier.weight(1f)
                        .background(color.copy(alpha = 0.15f), RoundedCornerShape(6.dp))
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "%+.1f".format(m.changePct),
                        style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        m.reportDate.format(cellDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
            // keep columns aligned when a stock has fewer than 4 reports
            repeat(if (history.isEmpty()) 0 else 4 - history.size) { Column(Modifier.weight(1f)) {} }
        }

        Column(Modifier.width(52.dp), horizontalAlignment = Alignment.End) {
            val s = row.stats
            if (s != null) {
                Text(
                    "±%.1f".format(s.avgMovePct),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = if (s.avgMovePct >= 8) BIG else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    "${s.ups}▲ ${s.downs}▼",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
