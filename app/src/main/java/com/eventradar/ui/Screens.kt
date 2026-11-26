package com.eventradar.ui

import android.text.format.DateUtils
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.text.style.TextAlign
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
import com.eventradar.data.Prediction
import com.eventradar.data.MarketTime
import com.eventradar.data.RadarItem
import com.eventradar.data.T212Settings

// ---------------------------------------------------------------- Upcoming

@Composable
fun UpcomingScreen(state: UiState, modifier: Modifier = Modifier) {
    var selected by remember { mutableStateOf<RadarItem?>(null) }
    var showScorecard by remember { mutableStateOf(false) }
    selected?.let { HistorySheet(it, state.predictionsFor(it), onDismiss = { selected = null }) }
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

/** Bottom sheet with one stock's past earnings reactions as a table. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(item: RadarItem, predictions: List<Prediction>, onDismiss: () -> Unit) {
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
                val color = if (up) UP else DOWN
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(m.reportDate.format(monthFormat), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        m.runUpPct?.let { "%+.1f%%".format(it) } ?: "–", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
                        color = m.runUpPct?.let { if (it >= 0) UP else DOWN } ?: MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun EventCard(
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
                        color = if (pct >= 0) UP else DOWN,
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

private val dayMonth = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)

/** "📈 Before the report: +20.5% in 5 trading days" plus a warning when the run-up is big. */
/** Claude calls, tokens and estimated cost: this month (with a projection) and last month. */
@Composable
private fun UsageCard(usage: List<com.eventradar.data.MonthUsage>, predictions: List<Prediction>) {
    val today = java.time.LocalDate.now()
    val thisMonth = java.time.YearMonth.from(today)
    val monthName = java.time.format.DateTimeFormatter.ofPattern("MMMM", java.util.Locale.ENGLISH)
    val rows = listOf(thisMonth, thisMonth.minusMonths(1))
        .map { m -> com.eventradar.data.Usage.summary(m, predictions, usage, today) }
    androidx.compose.material3.OutlinedCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("AI usage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            rows.forEach { u ->
                val title = if (u.month == thisMonth) "This month (${u.month.format(monthName)})" else u.month.format(monthName)
                Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                val t = u.tracked
                Text(
                    if (u.guesses == 0) "No AI guesses."
                    else "%d guesses (%d your stocks, %d background) · ≈ %s"
                        .format(u.guesses, u.guesses - u.backgroundGuesses, u.backgroundGuesses, usd(u.costUsd)) +
                        (u.projectedUsd?.let { " · on pace for ≈ ${usd(it)}" } ?: "") +
                        (if (t.calls > 0) "\nMeasured: %,d tokens in / %,d out over %d calls"
                            .format(t.inputTokens, t.outputTokens, t.calls) else "") +
                        (if (u.untracked > 0) "\n${u.untracked} older guess(es) estimated: tokens weren't recorded yet" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "Estimated from Claude Haiku list prices (\$%.2f in / \$%.2f out per million tokens). "
                    .format(com.eventradar.data.Usage.INPUT_USD_PER_MTOK, com.eventradar.data.Usage.OUTPUT_USD_PER_MTOK) +
                    "Your Anthropic console shows the exact bill.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Small amounts need more digits: $0.004, $0.12, $1.80. */
private fun usd(v: Double): String = if (v < 0.1) "\$%.3f".format(v) else "\$%.2f".format(v)

@Composable
private fun RunUpLine(r: com.eventradar.data.RunUp, exchange: com.eventradar.data.Exchange) {
    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (r.pct >= 0) "📈 Before the report: " else "📉 Before the report: ", style = MaterialTheme.typography.bodyMedium)
            Text(
                "%+.1f%%".format(r.pct),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (r.pct >= 0) UP else DOWN,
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
                color = if (m.pct >= 0) UP else DOWN,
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

@Composable
fun ExploreScreen(state: UiState, onWatch: (String) -> Unit, modifier: Modifier = Modifier) {
    var selected by remember { mutableStateOf<RadarItem?>(null) }
    selected?.let { HistorySheet(it, state.predictionsFor(it), onDismiss = { selected = null }) }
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
    onSaveClaudeKey: (String) -> Unit,
    onBackgroundGuesses: (Boolean) -> Unit,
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
        Text("AI predictions (experiment)", style = MaterialTheme.typography.titleMedium)
        Text(
            "About a week before each report (and again the day before), the app reads recent Google News " +
                "headlines and asks Claude Haiku for an up/down guess, then scores it against the real move. " +
                "Needs an Anthropic API key (console.anthropic.com, prepaid credit). Costs a few cents per month.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (state.claudeConfigured) "✓ ON · key saved (ending …${state.claudeKeyHint}). The box below stays empty " +
                "for safety; only type in it to replace the key."
            else "OFF · no key saved",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (state.claudeConfigured) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        var claudeKey by remember { mutableStateOf("") }
        OutlinedTextField(
            value = claudeKey, onValueChange = { claudeKey = it },
            label = { Text(if (state.claudeConfigured) "Replace key (optional)" else "Anthropic API key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSaveClaudeKey(claudeKey); claudeKey = "" }, enabled = claudeKey.isNotBlank()) {
                Text("Save key")
            }
            if (state.claudeConfigured) {
                OutlinedButton(onClick = { onSaveClaudeKey("") }) { Text("Turn off") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Background guesses", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Also guess on the companies in Explore (the ${com.eventradar.data.BackgroundGuesses.PER_DAY} " +
                        "largest reporting each day), so the track record grows faster. Shown on Explore cards, " +
                        "no notifications. About \$1–2 per month.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.backgroundGuesses, onCheckedChange = onBackgroundGuesses)
        }
        if (state.lastBackgroundRun.isNotBlank()) {
            Text(
                "Last background run: ${state.lastBackgroundRun}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        UsageCard(state.usage, state.predictions)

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
