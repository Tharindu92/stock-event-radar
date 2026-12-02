package com.eventradar.data

import kotlin.math.sqrt

/**
 * Is the AI's confidence honest, and does it beat simple rules? Works on scored guesses only.
 *
 * - Calibration: of the guesses made with ~55% confidence, about 55% should be right.
 * - Benchmarks: the AI is only worth its cost if it beats "always guess up" (stocks rise after
 *   ~52% of reports) and the measured base rates (up, except after a 10%+ run-up).
 * - Brier score: the average squared gap between the stated probability and what happened
 *   (0 = perfect, 0.25 = always saying 50%). Lower is better; it punishes confident mistakes.
 */
object Calibration {
    /**
     * One scored result per report: the final guess, or the early one if there was no final guess.
     * An early and a final guess on the same report share one outcome, so counting both would count
     * the same miss (or hit) twice.
     */
    fun perReport(predictions: List<Prediction>): List<Prediction> =
        predictions.filter { it.resolved }.groupBy { it.eventKey }.values.map { g -> g.minBy { it.early } }

    /** Confidence bands; the AI is told to stay mostly in 50–60. */
    val BANDS: List<IntRange> = listOf(50..54, 55..59, 60..64, 65..95)

    data class Band(val range: IntRange, val total: Int, val right: Int, val avgConfidence: Double) {
        val hitRate get() = 100.0 * right / total
        val label get() = if (range.last >= 95) "${range.first}%+" else "${range.first}–${range.last}%"
    }

    data class Benchmark(val label: String, val right: Int, val total: Int) {
        val hitRate get() = if (total == 0) 0.0 else 100.0 * right / total
    }

    /** Non-empty bands, lowest confidence first. */
    fun bands(predictions: List<Prediction>): List<Band> {
        val scored = perReport(predictions)
        return BANDS.mapNotNull { range ->
            val inBand = scored.filter { it.confidence in range }
            if (inBand.isEmpty()) null
            else Band(range, inBand.size, inBand.count { it.correct == true }, inBand.map { it.confidence }.average())
        }
    }

    /** The AI next to two free rules, on the same reports. */
    fun benchmarks(predictions: List<Prediction>): List<Benchmark> {
        val scored = perReport(predictions)
        val wentUp = scored.map { it.scoredPct!! >= 0 }
        return listOf(
            Benchmark("AI", scored.count { it.correct == true }, scored.size),
            Benchmark("Always up", wentUp.count { it }, scored.size),
            Benchmark(
                "Base rates",
                scored.indices.count { i -> baseRateSaysUp(scored[i].runUpPct) == wentUp[i] },
                scored.size,
            ),
        )
    }

    /** The base-rate rule: up, unless the history says fewer than half rose after such a run-up. */
    fun baseRateSaysUp(runUpPct: Double?): Boolean =
        (runUpPct?.let { BaseRates.afterRunUp(it).first } ?: BaseRates.UP_OVERALL) >= 50.0

    /** Mean squared error of the stated up-probability, or null without results. */
    fun brier(predictions: List<Prediction>): Double? {
        val scored = perReport(predictions)
        if (scored.isEmpty()) return null
        return scored.map { p ->
            val pUp = if (p.up) p.confidence / 100.0 else 1 - p.confidence / 100.0
            val outcome = if (p.scoredPct!! >= 0) 1.0 else 0.0
            (pUp - outcome) * (pUp - outcome)
        }.average()
    }

    /**
     * How far a hit rate can be off by pure luck with [n] results (95% margin, in % points).
     * 10 results: ±31; 100: ±10; 400: ±5.
     */
    fun marginPct(n: Int): Double = if (n == 0) 100.0 else 1.96 * sqrt(0.25 / n) * 100
}
