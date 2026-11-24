package com.eventradar.data

import java.time.LocalDate
import kotlin.math.abs

/**
 * Estimates how much a stock typically moves when it reports earnings.
 *
 * Past report times (before open / after close) are not known, so for each report date D
 * we take the larger of the two candidate reaction days:
 *  - close(D) vs close(previous trading day) -> catches before-open reports
 *  - close(next trading day) vs close(D)     -> catches after-close reports
 */
object MoveCalculator {

    fun reactionMovesPct(closes: List<DailyClose>, reportDates: List<LocalDate>): List<Double> {
        val sorted = closes.sortedBy { it.date }
        return reportDates.mapNotNull { report ->
            val i = sorted.indexOfFirst { !it.date.isBefore(report) }
            if (i <= 0) return@mapNotNull null // report is outside the price history
            val sameDay = pct(sorted[i - 1].close, sorted[i].close)
            val nextDay = if (i + 1 < sorted.size) pct(sorted[i].close, sorted[i + 1].close) else 0.0
            maxOf(sameDay, nextDay)
        }
    }

    fun stats(closes: List<DailyClose>, reportDates: List<LocalDate>): MoveStats? {
        val moves = reactionMovesPct(closes, reportDates)
        if (moves.isEmpty()) return null
        return MoveStats(avgMovePct = moves.average(), maxMovePct = moves.max(), samples = moves.size)
    }

    private fun pct(from: Double, to: Double) = abs(to / from - 1.0) * 100.0
}
