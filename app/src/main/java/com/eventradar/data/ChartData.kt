package com.eventradar.data

import java.time.Instant
import java.time.LocalDate

/**
 * What the price chart of one report shows: daily closes from a little before the first guess
 * until a few days after the reaction day, and where each guess was made.
 */
data class ChartData(
    /** The closes in the chart, oldest first. */
    val closes: List<DailyClose>,
    val marks: List<Mark>,
    /** Index of the last close before the reaction day: the results come out after it. */
    val reportIndex: Int?,
    /** Index of the reaction day's close, once it exists. */
    val reactionIndex: Int?,
    /** Days of past earnings reports in the chart (marked R). */
    val pastReports: List<Int> = emptyList(),
    /** Days of big non-earnings moves (marked ⚡). */
    val bigMoves: List<Int> = emptyList(),
    /** Start of the shaded run-up: the last trading days before an upcoming report. */
    val runUpFrom: Int? = null,
) {
    /** A guess at [index] (the trading day it was made, or the last one before it) and [price]. */
    data class Mark(val index: Int, val price: Double, val early: Boolean, val up: Boolean)

    companion object {
        /** [guesses] are the early and/or final guess for one report. */
        fun build(all: List<DailyClose>, guesses: List<Prediction>, before: Int = 10, after: Int = 3): ChartData? {
            if (guesses.isEmpty() || all.isEmpty()) return null
            val sorted = all.sortedBy { it.date }
            val firstGuess = guesses.minOf { guessDay(it) }
            val reaction = guesses.first().reactionDay

            val firstIndex = sorted.indexOfLast { it.date <= firstGuess }.coerceAtLeast(0)
            val start = (firstIndex - before).coerceAtLeast(0)
            val reactionAt = sorted.indexOfFirst { it.date == reaction }
            val end = if (reactionAt >= 0) minOf(sorted.lastIndex, reactionAt + after) else sorted.lastIndex
            val window = sorted.subList(start, end + 1)

            val marks = guesses.mapNotNull { g ->
                val i = window.indexOfLast { it.date <= guessDay(g) }
                if (i < 0) null else Mark(i, g.priceAtGuess ?: window[i].close, g.early, g.up)
            }
            return ChartData(
                closes = window,
                marks = marks,
                reportIndex = window.indexOfLast { it.date < reaction }.takeIf { it >= 0 },
                reactionIndex = window.indexOfFirst { it.date == reaction }.takeIf { it >= 0 },
            )
        }

        /**
         * The chart on a stock's sheet: about [tradingDays] of closes up to today, with past report
         * days, big moves, the guesses on the next report and, when that report is near, the run-up.
         */
        fun forStock(
            all: List<DailyClose>,
            next: EarningsEvent,
            pastReportDates: List<LocalDate>,
            guesses: List<Prediction>,
            bigMoveDates: List<LocalDate>,
            tradingDays: Int = 63,
        ): ChartData? {
            val window = all.sortedBy { it.date }.takeLast(tradingDays)
            if (window.size < 2) return null
            val first = window.first().date
            fun dayIndex(d: LocalDate) = window.indexOfFirst { it.date >= d }.takeIf { it >= 0 }
            val marks = guesses.mapNotNull { g ->
                val i = window.indexOfLast { it.date <= guessDay(g) }
                if (i < 0) null else Mark(i, g.priceAtGuess ?: window[i].close, g.early, g.up)
            }
            val reacted = window.any { it.date == next.reactionDay }
            val lastBefore = window.indexOfLast { it.date < next.reactionDay }
            val soon = !reacted && java.time.temporal.ChronoUnit.DAYS.between(window.last().date, next.date) <= 7
            return ChartData(
                closes = window,
                marks = marks,
                reportIndex = if (reacted) lastBefore.takeIf { it >= 0 } else null,
                reactionIndex = window.indexOfFirst { it.date == next.reactionDay }.takeIf { it >= 0 },
                pastReports = pastReportDates.filter { !it.isBefore(first) && it != next.date }
                    .mapNotNull { dayIndex(it) }.distinct(),
                bigMoves = bigMoveDates.mapNotNull { d -> window.indexOfFirst { it.date == d }.takeIf { it >= 0 } },
                runUpFrom = if (soon || reacted) (lastBefore - MoveCalculator.RUN_UP_DAYS).takeIf { it >= 0 } else null,
            )
        }

        /** The day the guess was made, at its exchange. */
        fun guessDay(p: Prediction): LocalDate =
            Instant.ofEpochMilli(p.createdAtMillis).atZone(p.exchange.zone).toLocalDate()
    }
}
