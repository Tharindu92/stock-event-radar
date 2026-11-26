package com.eventradar.data

import java.time.LocalDateTime

/**
 * Background guesses: the AI also guesses on the big US companies in the Explore tab (ones you
 * don't own or watch), so its track record grows from ~40 results a year to a few hundred in a
 * few months. Like your own stocks they get an early guess (2–7 days ahead) and a final one
 * (0–1 days ahead). They show on Explore cards and count in the track record, but never notify.
 */
object BackgroundGuesses {
    /** A guess that is due: [early] = the first guess, about a week ahead. */
    data class Due(val event: EarningsEvent, val early: Boolean)

    /** How far ahead the early guess is made (same as for your own stocks). */
    const val EARLY_GUESS_DAYS = 7L

    /** Largest companies per report date. */
    const val PER_DAY = 8

    /** Skip small companies: less news, noisier moves. */
    const val MIN_MARKET_CAP = 10e9

    /** New background guesses per refresh, so one refresh never takes long (the worker runs hourly). */
    const val MAX_PER_REFRESH = 5

    /**
     * Which Explore companies get a guess now. [alreadyGuessed] holds prediction keys
     * ("SYM|date" for final guesses, "SYM|date|early" for early ones). Only reports with a known
     * time (otherwise the reaction day, and so the score, is unknown), before the guess deadline
     * ([guessDeadlineNy]). 0–1 days ahead: the final guess; 2–7 days: the early one.
     * The most urgent come first. [nowNy] is US Eastern time.
     */
    fun pick(
        events: List<EarningsEvent>,
        watched: Set<String>,
        alreadyGuessed: Set<String>,
        nowNy: LocalDateTime,
    ): List<Due> {
        val today = nowNy.toLocalDate()
        return explore(events, watched, today, EARLY_GUESS_DAYS)
            .filter { it.timing != Timing.UNKNOWN }
            .filter { nowNy.isBefore(guessDeadlineNy(it.date, it.timing)) }
            .mapNotNull { e ->
                val key = "${e.symbol}|${e.date}"
                when {
                    key in alreadyGuessed -> null
                    java.time.temporal.ChronoUnit.DAYS.between(today, e.date) <= 1 -> Due(e, early = false)
                    "$key|early" !in alreadyGuessed -> Due(e, early = true)
                    else -> null
                }
            }
            .sortedWith(compareBy({ guessDeadlineNy(it.event.date, it.event.timing) }, { -(marketCap(it.event) ?: 0.0) }))
            .take(MAX_PER_REFRESH)
    }

    /**
     * Explore tab: the [PER_DAY] largest companies (≥ [MIN_MARKET_CAP]) per report date in the
     * next [days] days that you don't own or watch. Unknown report times are kept here.
     */
    fun explore(events: List<EarningsEvent>, watched: Set<String>, today: java.time.LocalDate, days: Long = 7): List<EarningsEvent> =
        events
            // Kept until the reaction day, so yesterday's after-close report still shows how it reacted.
            .filter { it.symbol !in watched && !it.reactionDay.isBefore(today) && !it.date.isAfter(today.plusDays(days)) }
            .filter { (marketCap(it) ?: 0.0) >= MIN_MARKET_CAP }
            .distinctBy { it.symbol to it.date }
            .groupBy { it.date }
            .toSortedMap()
            .flatMap { (_, sameDay) -> sameDay.sortedByDescending { marketCap(it) }.take(PER_DAY) }

    /** "$212,940,046,000" -> 2.1294e11 */
    fun marketCap(e: EarningsEvent): Double? =
        e.marketCap?.replace("$", "")?.replace(",", "")?.trim()?.toDoubleOrNull()
}
