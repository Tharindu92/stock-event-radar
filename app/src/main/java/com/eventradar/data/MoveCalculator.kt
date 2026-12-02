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
    /** Trading days counted as the "run-up" into a report (one trading week). */
    const val RUN_UP_DAYS = 5

    /** Signed % reaction per report, newest first. */
    fun reactions(closes: List<DailyClose>, reportDates: List<LocalDate>): List<PastMove> {
        val sorted = closes.sortedBy { it.date }
        return reportDates.sortedDescending().mapNotNull { report ->
            val i = sorted.indexOfFirst { !it.date.isBefore(report) }
            if (i <= 0) return@mapNotNull null // report is outside the price history
            val sameDay = change(sorted[i - 1].close, sorted[i].close)
            val nextDay = if (i + 1 < sorted.size) change(sorted[i].close, sorted[i + 1].close) else 0.0
            val afterClose = abs(nextDay) > abs(sameDay)
            // The run-up ends at the last close before the reaction day.
            val end = if (afterClose) i else i - 1
            val runUp = if (end >= RUN_UP_DAYS) change(sorted[end - RUN_UP_DAYS].close, sorted[end].close) else null
            PastMove(report, if (afterClose) nextDay else sameDay, runUp)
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

    /**
     * Trading 212's price as an overnight quote, only during the overnight session (20:00–04:00
     * New York, [nowNy]) and only when it is plausible and adds something: a price far from the
     * last close is probably in another currency, and a price equal to the last after-hours trade
     * means there was no overnight trading.
     */
    fun overnightQuote(t212Price: Double?, nowNy: java.time.LocalDateTime, lastClose: Double?, latest: ExtendedQuote?): ExtendedQuote? {
        if (t212Price == null || lastClose == null) return null
        val hour = nowNy.hour
        if (hour in 4 until 20) return null
        if (abs(t212Price / lastClose - 1) > 0.5) return null
        if (latest != null && abs(latest.price - t212Price) < 0.005) return null
        return ExtendedQuote(t212Price, preMarket = false, asOf = nowNy.withSecond(0).withNano(0), overnight = true)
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
     * The price at a past moment [at] (exchange time), from daily closes: before the [open] it is
     * the previous close; during or after the session, that day's close (an approximation for a
     * moment during trading). For guesses saved before their price was recorded.
     */
    fun priceAt(closes: List<DailyClose>, at: java.time.LocalDateTime, open: java.time.LocalTime): Double? {
        val day = at.toLocalDate()
        val sorted = closes.sortedBy { it.date }
        return if (at.toLocalTime().isBefore(open)) sorted.lastOrNull { it.date < day }?.close
        else sorted.lastOrNull { it.date <= day }?.close
    }

    /**
     * Adds the days from [extra] that [primary] is still missing at its end, up to [lastCompleteDay]
     * (no half-finished trading day). Nasdaq's history can lag a day or more, e.g. it had no
     * 27 Nov 2026 (a half day) until the next Monday.
     */
    fun fillMissingDays(primary: List<DailyClose>, extra: List<DailyClose>, lastCompleteDay: LocalDate): List<DailyClose> {
        val sorted = primary.sortedBy { it.date }
        val last = sorted.lastOrNull()?.date ?: return sorted
        return sorted + extra.filter { it.date > last && it.date <= lastCompleteDay }.sortedBy { it.date }
    }

    /** Was [at] (exchange time) outside the regular session, i.e. is the price then simply a close? */
    fun outsideSession(at: java.time.LocalDateTime, open: java.time.LocalTime, close: java.time.LocalTime): Boolean =
        at.dayOfWeek == java.time.DayOfWeek.SATURDAY || at.dayOfWeek == java.time.DayOfWeek.SUNDAY ||
            at.toLocalTime().isBefore(open) || !at.toLocalTime().isBefore(close)

    /** % change from [base] to the last close before [day] (the move before the reaction day). */
    fun changeBefore(closes: List<DailyClose>, base: Double, day: LocalDate): Double? =
        closes.sortedBy { it.date }.lastOrNull { it.date < day }?.close?.let { change(base, it) }

    /** % change from [base] to the close on [day], or null if that close isn't in the data yet. */
    fun changeSince(closes: List<DailyClose>, base: Double, day: LocalDate): Double? =
        closes.firstOrNull { it.date == day }?.close?.let { change(base, it) }

    /**
     * The run-up into an upcoming report: from the close [RUN_UP_DAYS] trading days ago to the
     * last close before the reaction day. While today's session is open (and today is before the
     * reaction day), the [live] price stands in for today's close. Times are US Eastern.
     */
    fun runUp(e: EarningsEvent, closes: List<DailyClose>, live: LiveQuote?): RunUp? {
        val before = closes.filter { it.date < e.reactionDay }.sortedBy { it.date }
        val today = live?.asOf?.toLocalDate()
        if (live != null && today != null && today < e.reactionDay && (before.isEmpty() || before.last().date < today)) {
            // Today's close isn't in the data yet, so today is the last of the RUN_UP_DAYS.
            val from = before.getOrNull(before.size - RUN_UP_DAYS) ?: return null
            return RunUp(change(from.close, live.price), from.date, live.price, live.asOf, live = true)
        }
        val last = before.lastOrNull() ?: return null
        val from = before.getOrNull(before.size - 1 - RUN_UP_DAYS) ?: return null
        return RunUp(change(from.close, last.close), from.date, last.close, e.exchange.closeNy(last.date), live = false)
    }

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
        return EarlyMove((q.price / base.close - 1) * 100, q.price, q.preMarket, q.asOf, q.overnight)
    }
}
