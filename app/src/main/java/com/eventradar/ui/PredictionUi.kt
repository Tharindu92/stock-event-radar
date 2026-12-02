package com.eventradar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eventradar.data.Prediction
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private fun dirText(up: Boolean) = if (up) "▲ Up" else "▼ Down"

/** One line on an event card, e.g. "🤖 AI guess: ▲ Up · 60%" or "🤖 Early guess: ▼ Down · 55%". */
@Composable
fun AiGuessLine(p: Prediction) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (p.early) "🤖 Early guess: " else "🤖 AI guess: ", style = MaterialTheme.typography.bodyMedium)
        Text(
            "${dirText(p.up)} · ${p.confidence}%",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (p.up) UP_COLOR else DOWN_COLOR,
        )
        p.correct?.let { ok ->
            Text(
                if (ok) "  ✓ right" else "  ✗ wrong",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Detail block inside the stock's history sheet. */
@Composable
fun AiGuessSection(p: Prediction) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        val made = java.time.Instant.ofEpochMilli(p.createdAtMillis).atZone(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
        Text(
            (if (p.early) "🤖 Early AI guess" else "🤖 AI guess") + " (experiment, made $made)",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "${dirText(p.up)} · ${p.confidence}% confidence",
            style = MaterialTheme.typography.titleSmall,
            color = if (p.up) UP_COLOR else DOWN_COLOR,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(p.reasoning, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
        if (p.headlines.isNotEmpty()) {
            Text(
                "Based mostly on:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            p.headlines.forEach {
                Text("• $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
            }
        }
        val verdict = if (p.correct == true) "✓ right" else "✗ wrong"
        val result = if (p.sinceGuessPct != null && p.priceAtGuess != null) {
            "Result: " + "%+.1f%%".format(p.sinceGuessPct) + " from the guess (" + p.exchange.price(p.priceAtGuess) +
                ") to the " + p.reactionDay.format(SHORT) + " close → " + verdict + "." +
                (p.beforeReportPct?.let { " Before the report " + "%+.1f%%".format(it) + "," } ?: "") +
                " reaction day " + "%+.1f%%".format(p.actualPct) + "."
        } else p.actualPct?.let {
            "Result: actual %+.1f%% on %s → %s".format(it, p.reactionDay.format(SHORT), verdict)
        } ?: "Result: scored after the market closes on ${p.reactionDay.format(SHORT)} " +
            "(${com.eventradar.data.MarketTime.scoredText(p.reactionDay, exchange = p.exchange)} your time)"
        Text(
            result,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "An experimental guess from Claude Haiku based on headlines. Not advice.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** "AI track record: 3 of 5 right (60%) · coin flip = 50%" */
@Composable
fun ScorecardLine(predictions: List<Prediction>, onClick: () -> Unit) {
    val scored = com.eventradar.data.Calibration.perReport(predictions)
    val pending = predictions.count { !it.resolved }
    val text = if (scored.isEmpty()) {
        "🤖 AI track record: $pending guess(es) waiting for results ›"
    } else {
        val right = scored.count { it.correct == true }
        "🤖 AI track record: $right of ${scored.size} reports right (%.0f%%) · coin flip = 50%% ›"
            .format(100.0 * right / scored.size)
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp).clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScorecardSheet(predictions: List<Prediction>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("AI track record", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            val scored = com.eventradar.data.Calibration.perReport(predictions)
            val allScored = predictions.filter { it.resolved }
            val right = scored.count { it.correct == true }
            Text(
                if (scored.isEmpty()) "No results yet. Each guess is scored after the market reacts."
                else ("%d of %d reports right (%.0f%%), counting the final guess when there were two. " +
                    "A coin flip gets 50%%; you need dozens of results before this means much.")
                    .format(right, scored.size, 100.0 * right / scored.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            // Your stocks vs background guesses, and early vs final guesses
            val groups = listOf(
                "Your stocks" to scored.filter { !it.background },
                "Background (big companies)" to scored.filter { it.background },
                "Early guesses" to allScored.filter { it.early },
                "Final guesses" to allScored.filter { !it.early },
            ).filter { it.second.isNotEmpty() }
            groups.forEach { (label, list) ->
                val r = list.count { it.correct == true }
                Text(
                    "$label: $r of ${list.size} right (%.0f%%)".format(100.0 * r / list.size),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                "Background = guesses on the largest US companies reporting each day, to build a track record faster. " +
                    "No notifications for those. A guess is scored on the move from the price when it was made " +
                    "(\"Since\") to the reaction day's close, so a rally or drop before the report counts.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            )
            if (scored.isNotEmpty()) CalibrationSection(predictions)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Header("Stock", Modifier.weight(1f))
                Header("Report", Modifier.weight(1.3f))
                Header("Guess", Modifier.weight(1.2f), TextAlign.End)
                Header("Since", Modifier.weight(1f), TextAlign.End)
                Header("", Modifier.weight(0.4f), TextAlign.End)
            }
            HorizontalDivider()
            predictions.sortedByDescending { it.reportDate }.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.symbol, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Text(
                        p.reportDate.format(SHORT) + (if (p.early) " · early" else "") + (if (p.background) " · bg" else ""),
                        Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "${if (p.up) "▲" else "▼"} ${p.confidence}%", Modifier.weight(1.2f),
                        color = if (p.up) UP_COLOR else DOWN_COLOR, textAlign = TextAlign.End,
                    )
                    Text(
                        p.scoredPct?.let { "%+.1f%%".format(it) } ?: "…", Modifier.weight(1f),
                        color = p.scoredPct?.let { if (it >= 0) UP_COLOR else DOWN_COLOR }
                            ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                    Text(
                        when (p.correct) { true -> "✓"; false -> "✗"; null -> "" },
                        Modifier.weight(0.4f), textAlign = TextAlign.End,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

/**
 * Is the AI worth it? Its confidence per band (55% should be right ~55% of the time), the AI
 * next to two free rules on the same reports, and the Brier score.
 */
@Composable
private fun CalibrationSection(predictions: List<Prediction>) {
    val bands = com.eventradar.data.Calibration.bands(predictions)
    val benchmarks = com.eventradar.data.Calibration.benchmarks(predictions)
    val n = benchmarks.first().total
    val small = MaterialTheme.typography.bodySmall
    val hint = MaterialTheme.colorScheme.onSurfaceVariant

    Text("Is its confidence honest?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)) {
        Header("It said", Modifier.weight(1f))
        Header("Guesses", Modifier.weight(1f), TextAlign.End)
        Header("Right", Modifier.weight(1f), TextAlign.End)
    }
    bands.forEach { b ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(b.label, Modifier.weight(1f), style = small)
            Text("${b.total}", Modifier.weight(1f), style = small, textAlign = TextAlign.End)
            Text(
                "%.0f%%".format(b.hitRate), Modifier.weight(1f), style = small, textAlign = TextAlign.End,
                color = if (b.hitRate + 0.5 >= b.avgConfidence) UP_COLOR else DOWN_COLOR,
            )
        }
    }
    Text(
        "Honest = the \"Right\" column is about what it said.",
        style = MaterialTheme.typography.labelSmall, color = hint, modifier = Modifier.padding(top = 2.dp),
    )

    Text(
        "Does it beat free rules?",
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp),
    )
    benchmarks.forEach { b ->
        Text(
            "${b.label}: ${b.right} of ${b.total} right (%.0f%%)".format(b.hitRate),
            style = small,
            fontWeight = if (b.label == "AI") FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    com.eventradar.data.Calibration.brier(predictions)?.let { brier ->
        Text(
            "Brier score %.3f (always saying 50%% = %.3f; lower is better, confident mistakes cost the most)"
                .format(brier, 0.25),
            style = small, modifier = Modifier.padding(top = 4.dp),
        )
    }
    Text(
        ("\"Always up\": stocks rose after 52%% of past reports. \"Base rates\": up, except down after a 10%%+ " +
            "rise in the week before. With $n results, luck alone can move a hit rate by about " +
            "±%.0f points, so differences smaller than that mean nothing yet.")
            .format(com.eventradar.data.Calibration.marginPct(n)),
        style = MaterialTheme.typography.labelSmall, color = hint,
        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
    )
}

@Composable
private fun Header(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(text, modifier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, textAlign = align)
}
