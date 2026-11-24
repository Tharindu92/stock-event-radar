package com.eventradar.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.eventradar.data.RadarItem
import com.eventradar.data.T212Settings

// ---------------------------------------------------------------- Upcoming

@Composable
fun UpcomingScreen(state: UiState, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Earnings reports in the next 2 weeks for your stocks. " +
                    "This shows WHEN a big move is likely, not which direction. " +
                    "Purple = big typical move. Green/red = past moves up/down.",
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
        items(state.items, key = { it.event.symbol + it.event.date }) { EventCard(it) }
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

private val UP = Color(0xFF2E9E5B)
private val DOWN = Color(0xFFE5484D)
private val monthFormat = java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", java.util.Locale.ENGLISH)

/** "Sep 26 ▲ +15.8%" chips for each past report, newest first. */
@Composable
private fun PastMoves(stats: com.eventradar.data.MoveStats) {
    if (stats.history.isEmpty()) return
    Text(
        "After past reports (history, not a forecast): ${stats.ups} up · ${stats.downs} down",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        stats.history.forEach { m ->
            val up = m.changePct >= 0
            val color = if (up) UP else DOWN
            Column(
                Modifier
                    .weight(1f)
                    .background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    m.reportDate.format(monthFormat),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    (if (up) "▲ +" else "▼ ") + "%.1f%%".format(m.changePct),
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun EventCard(item: RadarItem) {
    val e = item.event
    val urgent = item.daysUntil <= 2
    Card(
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
            }
            Text(
                "Reports ${dayText(e.date)} (${relativeDay(item.daysUntil)}), ${e.timing.label}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Market reacts on ${dayText(e.reactionDay)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                PastMoves(s)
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
        }
    }
}

// ---------------------------------------------------------------- Watchlist

@Composable
fun WatchlistScreen(
    state: UiState,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by remember { mutableStateOf("") }
    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("US ticker, e.g. NVDA") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onAdd(input); input = "" }) { Text("Add") }
            }
            SectionTitle("My watchlist")
            if (state.watchlist.isEmpty()) Text("Empty", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.watchlist.toList(), key = { "w_$it" }) { symbol ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(symbol, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { onRemove(symbol) }) { Icon(Icons.Default.Delete, "Remove $symbol") }
            }
            HorizontalDivider()
        }
        item {
            SectionTitle("From Trading 212")
            if (!state.t212.configured) {
                Text("Not connected. Add a read-only API key in Settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (state.holdings.isEmpty()) {
                Text("No positions loaded yet. Tap refresh.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(state.holdings, key = { "h_${it.t212Ticker}" }) { h ->
            Row(Modifier.padding(vertical = 8.dp)) {
                Text(h.symbol ?: h.t212Ticker, Modifier.width(90.dp), fontWeight = FontWeight.SemiBold)
                val note = when {
                    h.isFund -> " (fund, no earnings)"
                    h.symbol == null -> " (non-US, not tracked yet)"
                    !h.t212Ticker.endsWith("_US_EQ") -> " (via ${h.t212Ticker})"
                    else -> ""
                }
                Text(
                    h.name + note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (h.symbol == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
    )
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(
    state: UiState,
    onSave: (T212Settings) -> Unit,
    onTest: () -> Unit,
    onDisconnect: () -> Unit,
    onTestNotification: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var key by remember(state.t212) { mutableStateOf(state.t212.apiKey) }
    var secret by remember(state.t212) { mutableStateOf(state.t212.apiSecret) }
    var practice by remember(state.t212) { mutableStateOf(state.t212.practice) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Trading 212", style = MaterialTheme.typography.titleMedium)
        Text(
            "In Trading 212: Settings → API (Beta) → Generate API key. Tick ONLY read permissions " +
                "(Portfolio, Metadata). Never tick order permissions. The key is stored encrypted on this phone " +
                "and only sent to Trading 212.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = key, onValueChange = { key = it }, label = { Text("API key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = secret, onValueChange = { secret = it }, label = { Text("API secret") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Practice (demo) account", Modifier.weight(1f))
            Switch(checked = practice, onCheckedChange = { practice = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(T212Settings(key, secret, practice)) }) { Text("Save") }
            OutlinedButton(onClick = onTest, enabled = state.t212.configured && !state.loading) { Text("Test connection") }
        }
        if (state.t212.configured) {
            OutlinedButton(onClick = onDisconnect) { Text("Disconnect Trading 212") }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Notifications", style = MaterialTheme.typography.titleMedium)
        Text(
            "The app checks every morning around 07:30 and notifies you 2 days and 1 day before " +
                "an earnings report of a stock you own or watch.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onTestNotification, enabled = !state.loading) {
            Text("Check now and notify")
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(
            "Data: Nasdaq earnings calendar (US listings) and Yahoo Finance daily prices. " +
                "Typical move = average absolute price change on the reaction day of the last 4 reports. " +
                "Past moves don't guarantee future moves. Not financial advice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
