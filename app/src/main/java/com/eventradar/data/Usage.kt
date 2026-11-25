package com.eventradar.data

import java.time.LocalDate
import java.time.YearMonth

/**
 * Claude usage in one calendar month (phone time): how many guesses and how many tokens.
 * The cost is an estimate from list prices; the Anthropic console shows the exact bill.
 */
data class MonthUsage(
    val month: YearMonth,
    val calls: Int = 0,
    /** Of [calls], the background guesses (Explore companies). */
    val backgroundCalls: Int = 0,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
) {
    val costUsd: Double
        get() = inputTokens * Usage.INPUT_USD_PER_MTOK / 1e6 + outputTokens * Usage.OUTPUT_USD_PER_MTOK / 1e6

    /** This month's cost scaled up to the whole month, based on the days so far (null for past months). */
    fun projectedUsd(today: LocalDate): Double? {
        if (YearMonth.from(today) != month) return null
        return costUsd / today.dayOfMonth * month.lengthOfMonth()
    }
}

/**
 * What the Settings card shows for one month. [guesses] come from the saved guesses (the
 * complete list); token counts exist only for guesses made since tokens were recorded, so the
 * cost of older ones ([untracked]) is estimated from the average recorded call.
 */
data class MonthSummary(
    val month: YearMonth,
    val guesses: Int,
    val backgroundGuesses: Int,
    val tracked: MonthUsage,
    val untracked: Int,
    val costUsd: Double,
    val projectedUsd: Double?,
)

object Usage {
    /** List prices of [ClaudePredictor.MODEL] (Claude Haiku 5.5), US$ per million tokens. */
    const val INPUT_USD_PER_MTOK = 0.10
    const val OUTPUT_USD_PER_MTOK = 0.50

    /** Cost of one guess before any call has been measured (a cautious guess; replaced by real averages). */
    const val DEFAULT_COST_PER_GUESS_USD = 0.002

    /** Guesses per month from [predictions], costs from [usage] plus an estimate for older guesses. */
    fun summary(
        month: YearMonth,
        predictions: List<Prediction>,
        usage: List<MonthUsage>,
        today: LocalDate,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): MonthSummary {
        val inMonth = predictions.filter {
            YearMonth.from(java.time.Instant.ofEpochMilli(it.createdAtMillis).atZone(zone)) == month
        }
        val tracked = usage.firstOrNull { it.month == month } ?: MonthUsage(month)
        val untracked = (inMonth.size - tracked.calls).coerceAtLeast(0)
        val measuredCalls = usage.sumOf { it.calls }
        val perGuess = if (measuredCalls > 0) usage.sumOf { it.costUsd } / measuredCalls else DEFAULT_COST_PER_GUESS_USD
        val cost = tracked.costUsd + untracked * perGuess
        val projected = if (YearMonth.from(today) == month) cost / today.dayOfMonth * month.lengthOfMonth() else null
        return MonthSummary(
            month, maxOf(inMonth.size, tracked.calls), inMonth.count { it.background },
            tracked, untracked, cost, projected,
        )
    }

    /** How many months are kept. */
    const val KEEP_MONTHS = 12

    /** Adds one call to [history] (newest month first) and drops months beyond [KEEP_MONTHS]. */
    fun add(
        history: List<MonthUsage>,
        month: YearMonth,
        background: Boolean,
        inputTokens: Long,
        outputTokens: Long,
    ): List<MonthUsage> {
        val current = history.firstOrNull { it.month == month } ?: MonthUsage(month)
        val updated = current.copy(
            calls = current.calls + 1,
            backgroundCalls = current.backgroundCalls + if (background) 1 else 0,
            inputTokens = current.inputTokens + inputTokens,
            outputTokens = current.outputTokens + outputTokens,
        )
        return (history.filter { it.month != month } + updated)
            .sortedByDescending { it.month }
            .take(KEEP_MONTHS)
    }
}
