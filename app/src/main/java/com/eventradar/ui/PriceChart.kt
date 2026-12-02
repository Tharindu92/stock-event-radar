package com.eventradar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eventradar.data.ChartData
import com.eventradar.data.Exchange

// A small stock-app style line chart: daily closes, the report, and where each AI guess was made.

/** Colour of the early guess mark (the final guess uses the theme's primary colour). */
private val EARLY_COLOR = Color(0xFFF5A623)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PriceChart(data: ChartData, exchange: Exchange, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val line = MaterialTheme.colorScheme.onSurface
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    val finalColor = MaterialTheme.colorScheme.primary
    val label = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val markLabel = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold)
    val runUpShade = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)

    Canvas(modifier.fillMaxWidth().height(220.dp)) {
        val closes = data.closes
        if (closes.size < 2) return@Canvas
        val left = 4.dp.toPx()
        val right = size.width - 52.dp.toPx() // room for price labels
        val top = 22.dp.toPx()
        val bottom = size.height - 22.dp.toPx()

        val prices = closes.map { it.close } + data.marks.map { it.price }
        val pad = (prices.max() - prices.min()).coerceAtLeast(0.01) * 0.08
        val lo = prices.min() - pad
        val hi = prices.max() + pad
        fun x(i: Int) = left + i * (right - left) / (closes.size - 1)
        fun y(p: Double) = (top + (hi - p) / (hi - lo) * (bottom - top)).toFloat()

        // the run-up into the next report, shaded
        data.runUpFrom?.let { from ->
            val to = data.reportIndex ?: closes.lastIndex
            drawRect(
                runUpShade, topLeft = Offset(x(from), top),
                size = androidx.compose.ui.geometry.Size((x(to) - x(from)).coerceAtLeast(2f), bottom - top),
            )
            text(measurer, "run-up", x(from) + 2.dp.toPx(), top, label)
        }

        // past reports: a dotted line with "R"
        data.pastReports.forEach { i ->
            drawLine(
                grid, Offset(x(i), top + 14.dp.toPx()), Offset(x(i), bottom), strokeWidth = 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)),
            )
            text(measurer, "R", x(i) - 3.dp.toPx(), top, label)
        }

        // price grid with labels on the right
        for (k in 0..2) {
            val p = lo + (hi - lo) * k / 2
            drawLine(grid, Offset(left, y(p)), Offset(right, y(p)), strokeWidth = 1f)
            text(measurer, exchange.price(p).replace(" ", " "), right + 4.dp.toPx(), y(p) - 7.sp.toPx(), label)
        }

        // the report: a dashed line between the last close before it and the reaction day
        data.reportIndex?.let { ri ->
            val rx = if (ri < closes.lastIndex) (x(ri) + x(ri + 1)) / 2 else x(ri)
            drawLine(
                grid.copy(alpha = 0.9f), Offset(rx, top - 6.dp.toPx()), Offset(rx, bottom),
                strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            )
            text(measurer, "Report", rx + 3.dp.toPx(), 2.dp.toPx(), label)
        }

        // the price line
        val path = Path().apply {
            closes.forEachIndexed { i, c -> if (i == 0) moveTo(x(i), y(c.close)) else lineTo(x(i), y(c.close)) }
        }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

        // big moves that weren't earnings
        data.bigMoves.forEach { i ->
            val c = closes[i].close
            drawCircle(EARLY_COLOR, 4.dp.toPx(), Offset(x(i), y(c)))
            text(measurer, "⚡", x(i) - 5.dp.toPx(), y(c) - 20.dp.toPx(), markLabel)
        }

        // the reaction day's close
        data.reactionIndex?.let { i ->
            val c = closes[i].close
            val color = if (c >= closes[maxOf(0, i - 1)].close) UP_COLOR else DOWN_COLOR
            drawCircle(color, 5.dp.toPx(), Offset(x(i), y(c)))
        }

        // guesses: E = early (ring), F = final (filled); arrow shows the direction guessed
        data.marks.forEach { m ->
            val center = Offset(x(m.index), y(m.price))
            val color = if (m.early) EARLY_COLOR else finalColor
            if (m.early) drawCircle(color, 6.dp.toPx(), center, style = Stroke(width = 2.5.dp.toPx()))
            else drawCircle(color, 6.dp.toPx(), center)
            val tag = (if (m.early) "E" else "F") + (if (m.up) "▲" else "▼")
            val above = if (m.early) 1 else -1 // E above, F below, so they don't overlap on the same day
            text(
                measurer, tag, center.x - 8.dp.toPx(),
                if (above > 0) center.y - 22.dp.toPx() else center.y + 8.dp.toPx(),
                markLabel.copy(color = color),
            )
        }

        // dates: first, last
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)
        text(measurer, closes.first().date.format(fmt), left, bottom + 6.dp.toPx(), label)
        val lastText = closes.last().date.format(fmt)
        text(measurer, lastText, right - measurer.measure(lastText, label).size.width, bottom + 6.dp.toPx(), label)
    }
    // Legend: only what this chart shows.
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    val parts = listOfNotNull(
        ("○ E = early guess" to EARLY_COLOR).takeIf { data.marks.any { it.early } },
        ("● F = final guess" to MaterialTheme.colorScheme.primary).takeIf { data.marks.any { !it.early } },
        ("┊ results out" to hint).takeIf { data.reportIndex != null },
        ("R = past report" to hint).takeIf { data.pastReports.isNotEmpty() },
        ("⚡ = big move" to EARLY_COLOR).takeIf { data.bigMoves.isNotEmpty() },
    )
    androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 4.dp)) {
        parts.forEach { (t, c) -> Text("$t   ", style = MaterialTheme.typography.labelSmall, color = c) }
    }
}

private fun DrawScope.text(measurer: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle) {
    drawText(measurer, s, topLeft = Offset(x.coerceAtLeast(0f), y.coerceAtLeast(0f)), style = style)
}
