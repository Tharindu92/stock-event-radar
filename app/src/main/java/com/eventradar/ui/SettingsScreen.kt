package com.eventradar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.eventradar.data.Prediction
import com.eventradar.data.T212Settings

// The Settings tab: API keys, background guesses, AI usage and notifications.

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
