package com.eventradar.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eventradar.data.RadarItem

// The Upcoming tab: your own and watched stocks with a report in the next 2 weeks.

@Composable
fun UpcomingScreen(state: UiState, modifier: Modifier = Modifier, onLoadChart: (String) -> Unit = {}) {
    var selected by remember { mutableStateOf<RadarItem?>(null) }
    var showScorecard by remember { mutableStateOf(false) }
    selected?.let {
        HistorySheet(
            it, state.predictionsFor(it), onDismiss = { selected = null },
            closes = state.charts[it.event.symbol], bigMoves = state.bigMoves, onLoadChart = onLoadChart,
        )
    }
    if (showScorecard) ScorecardSheet(state.predictions, onDismiss = { showScorecard = false })
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Earnings reports in the next 2 weeks for your stocks. " +
                    "This shows WHEN a big move is likely, not which direction. " +
                    "Tap a stock to see how it moved after past reports.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.lastRefreshMillis > 0) {
                Text(
                    "Updated " + DateUtils.getRelativeTimeSpanString(state.lastRefreshMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.predictions.isNotEmpty()) {
                ScorecardLine(state.predictions, onClick = { showScorecard = true })
            }
        }
        if (state.items.isEmpty() && !state.loading) {
            item {
                Text(
                    if (state.watchlist.isEmpty() && state.holdings.isEmpty())
                        "No stocks yet. Add tickers in Watchlist or connect Trading 212 in Settings."
                    else "None of your stocks report earnings in the next 2 weeks.",
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
        items(state.items, key = { it.event.symbol + it.event.date }) { item ->
            EventCard(item, state.predictionsFor(item), onClick = { selected = item })
        }
        if (state.warnings.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = 8.dp)) {
                    state.warnings.forEach {
                        Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
