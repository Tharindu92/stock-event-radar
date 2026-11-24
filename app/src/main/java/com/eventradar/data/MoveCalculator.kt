package com.eventradar.data

import java.time.LocalDate
import kotlin.math.abs

/**
 * Estimates how much a stock typically moves when it reports earnings.
 *
 * Past report times (before open / after close) are not known, so for each report date D
 * we take whichever of the two candidate reaction days moved more:
 *  - close(D) vs close(previous trading day) -> catches before-open reports
 *  - close(next trading day) vs close(D)     -> catches after-close reports
 */
object MoveCalculator {

    /** Signed % reaction per report, newest first. */
    fun reactions(closes: List<DailyClose>, reportDates: List<LocalDate>): List<PastMove> {
        val sorted = closes.sortedBy { it.date }
        return reportDates.sortedDescending().mapNotNull { report ->
            val i = sorted.indexOfFirst { !it.date.isBefore(report) }
            if (i <= 0) return@mapNotNull null // report is outside the price history
            val sameDay = change(sorted[i - 1].close, sorted[i].close)
            val nextDay = if (i + 1 < sorted.size) change(sorted[i].close, sorted[i + 1].close) else 0.0
            PastMove(report, if (abs(nextDay) > abs(sameDay)) nextDay else sameDay)
        }
    }

    fun reactionMovesPct(closes: List<DailyClose>, reportDates: List<LocalDate>): List<Double> =
        reactions(closes, reportDates).map { abs(it.changePct) }

    fun stats(closes: List<DailyClose>, reportDates: List<LocalDate>): MoveStats? {
        val history = reactions(closes, reportDates)
        if (history.isEmpty()) return null
        val sizes = history.map { abs(it.changePct) }
        return MoveStats(avgMovePct = sizes.average(), maxMovePct = sizes.max(), samples = sizes.size, history = history)
    }

    /** Close-to-close % change on [day] (vs. the previous trading day), or null if not in the data yet. */
    fun changeOn(closes: List<DailyClose>, day: LocalDate): Double? {
        val sorted = closes.sortedBy { it.date }
        val i = sorted.indexOfFirst { it.date == day }
        if (i <= 0) return null
        return change(sorted[i - 1].close, sorted[i].close)
    }

    private fun change(from: Double, to: Double) = (to / from - 1.0) * 100.0

    /**
     * The early (extended-trading) reaction to a report: the latest after-hours or pre-market trade
     * between the release and the reaction day's open, compared with the last regular close before
     * the reaction day. Times are US Eastern.
     */
    fun earlyMove(e: EarningsEvent, quotes: List<ExtendedQuote>, closes: List<DailyClose>): EarlyMove? {
        val start = if (e.timing == Timing.AFTER_CLOSE) e.date.atTime(16, 0) else e.date.atTime(4, 0)
        val end = e.reactionDay.atTime(9, 30)
        val q = quotes.filter { !it.asOf.isBefore(start) && !it.asOf.isAfter(end) }
            .maxByOrNull { it.asOf } ?: return null
        val base = closes.lastOrNull { it.date < e.reactionDay } ?: return null
        // For an after-close report the base must be that day's close; Nasdaq can lag right after 16:00.
        if (e.timing == Timing.AFTER_CLOSE && base.date != e.date) return null
        return EarlyMove((q.price / base.close - 1) * 100, q.price, q.preMarket, q.asOf)
    }
}
