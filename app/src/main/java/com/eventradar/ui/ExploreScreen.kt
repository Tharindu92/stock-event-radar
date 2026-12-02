package com.eventradar.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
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

// The Explore tab: big companies reporting soon that you don't own or watch.

@Composable
fun ExploreScreen(
    state: UiState,
    onWatch: (String) -> Unit,
    modifier: Modifier = Modifier,
    onLoadChart: (String) -> Unit = {},
) {
    var selected by remember { mutableStateOf<RadarItem?>(null) }
    selected?.let {
        HistorySheet(
            it, state.predictionsFor(it), onDismiss = { selected = null },
            closes = state.charts[it.event.symbol], bigMoves = state.bigMoves, onLoadChart = onLoadChart,
        )
    }
    // A stock you just added moves to Upcoming after the next refresh.
    val items = state.explore.filter { it.event.symbol !in state.watchlist }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "The largest US companies reporting in the next 7 days that you don't own or watch " +
                    "(up to ${com.eventradar.data.BackgroundGuesses.PER_DAY} per day, worth \$10B+). " +
                    "AI guesses appear about a week ahead and are updated the day before. " +
                    "For learning how stocks react, not buy suggestions: tested on 61,721 past reports, " +
                    "up or down was right only ~52% of the time. Tap ＋ Watch to follow one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.exploreRefreshMillis > 0) {
                Text(
                    "Updated " + DateUtils.getRelativeTimeSpanString(state.exploreRefreshMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (items.isEmpty()) {
            item {
                Text(
                    if (state.exploreLoading) "Loading… the first time takes a minute (past reactions are downloaded once)."
                    else "No big companies report in the next 7 days. Tap refresh to check again.",
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
        items(items, key = { "x" + it.event.symbol + it.event.date }) { item ->
            EventCard(
                item, state.predictionsFor(item),
                onClick = { selected = item },
                onWatch = { onWatch(item.event.symbol) },
            )
        }
    }
}

// ---------------------------------------------------------------- Watchlist
