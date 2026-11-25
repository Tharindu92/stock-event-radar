package com.eventradar.data

import java.time.LocalDateTime

/**
 * Background guesses: the AI also guesses on big US companies you don't own or watch, so its
 * track record grows from ~40 results a year to a few hundred in a few months. They never show
 * as cards or notifications; they only count in the AI track record (and teach the AI, because
 * the last scored results go into every prompt).
 */
object BackgroundGuesses {
    /** Largest companies per report date. */
    const val PER_DAY = 8

    /** Skip small companies: less news, noisier moves. */
    const val MIN_MARKET_CAP = 10e9

    /** New background guesses per refresh, so one refresh never takes long. */
    const val MAX_PER_REFRESH = 5

    /**
     * Which reports get a background guess now: the [PER_DAY] largest companies per report date
     * (≥ [MIN_MARKET_CAP]), not watched, with a known report time, 0–1 days ahead and before the
     * guess deadline ([guessDeadlineNy]), without a guess yet. [nowNy] is US Eastern time.
     */
    fun pick(
        events: List<EarningsEvent>,
        watched: Set<String>,
        alreadyGuessed: Set<String>,
        nowNy: LocalDateTime,
    ): List<EarningsEvent> {
        val today = nowNy.toLocalDate()
        return events
            .asSequence()
            .filter { it.symbol !in watched && it.timing != Timing.UNKNOWN } // unknown time = unknown reaction day
            .filter { (marketCap(it) ?: 0.0) >= MIN_MARKET_CAP }
            .groupBy { it.date }
            .flatMap { (_, sameDay) -> sameDay.sortedByDescending { marketCap(it) }.take(PER_DAY) }
            .filter { !it.date.isBefore(today) && !it.date.isAfter(today.plusDays(1)) }
            .filter { nowNy.isBefore(guessDeadlineNy(it.date, it.timing)) }
            .filter { "${it.symbol}|${it.date}" !in alreadyGuessed }
            .sortedWith(compareBy({ publishTimeNy(it.date, it.timing) }, { -(marketCap(it) ?: 0.0) }))
            .take(MAX_PER_REFRESH)
            .toList()
    }

    /**
     * Explore tab: the [PER_DAY] largest companies (≥ [MIN_MARKET_CAP]) per report date in the
     * next [days] days that you don't own or watch. Unknown report times are kept here.
     */
    fun explore(events: List<EarningsEvent>, watched: Set<String>, today: java.time.LocalDate, days: Long = 7): List<EarningsEvent> =
        events
            .filter { it.symbol !in watched && !it.date.isBefore(today) && !it.date.isAfter(today.plusDays(days)) }
            .filter { (marketCap(it) ?: 0.0) >= MIN_MARKET_CAP }
            .distinctBy { it.symbol to it.date }
            .groupBy { it.date }
            .toSortedMap()
            .flatMap { (_, sameDay) -> sameDay.sortedByDescending { marketCap(it) }.take(PER_DAY) }

    /** "$212,940,046,000" -> 2.1294e11 */
    fun marketCap(e: EarningsEvent): Double? =
        e.marketCap?.replace("$", "")?.replace(",", "")?.trim()?.toDoubleOrNull()
}
