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

object Usage {
    /** List prices of [ClaudePredictor.MODEL] (Claude Haiku 5.5), US$ per million tokens. */
    const val INPUT_USD_PER_MTOK = 0.10
    const val OUTPUT_USD_PER_MTOK = 0.50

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
