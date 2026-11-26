package com.eventradar.data

/**
 * Real-world odds from the offline statistics model (research/README.md): 61,721 earnings
 * reports of US companies worth $2B+, 2017–2026. Given to Claude so its confidence starts
 * from measured numbers instead of a feeling. Re-run research/train.py to update them.
 */
object BaseRates {
    /** Share of all reactions that went up. */
    const val UP_OVERALL = 52.3

    /** Average size of the reaction-day move (either direction), in %. */
    const val AVG_MOVE = 5.1

    /** From ~5 trading days before the reaction day to its close (an early guess's window). */
    const val UP_WEEK_AND_REACTION = 53.6
    const val AVG_MOVE_WEEK_AND_REACTION = 6.6

    /** (lower bound of the 5-day run-up in %, share that went up afterwards in %, number of reports) */
    private val BY_RUN_UP = listOf(
        Triple(Double.NEGATIVE_INFINITY, 54.8, 1970), // fell 10%+
        Triple(-10.0, 53.4, 5409),                     // fell 5–10%
        Triple(-5.0, 52.1, 9765),                      // fell 2–5%
        Triple(-2.0, 52.5, 23529),                     // flat (±2%)
        Triple(2.0, 52.3, 11986),                      // rose 2–5%
        Triple(5.0, 51.4, 6525),                       // rose 5–10%
        Triple(10.0, 49.0, 2535),                      // rose 10%+
    )

    /** Share that went up after a 5-day run-up of [runUpPct] %, plus how many reports that is based on. */
    fun afterRunUp(runUpPct: Double): Pair<Double, Int> {
        val row = BY_RUN_UP.last { runUpPct >= it.first }
        return row.second to row.third
    }

    /** Short text for the prompt. */
    fun promptText(runUp: RunUp?): String = buildString {
        appendLine("Measured base rates (61,721 US earnings reports, 2017-2026, companies worth \$2B+):")
        appendLine("- Overall, %.1f%% of reaction days closed up; the average move was ±%.1f%%.".format(UP_OVERALL, AVG_MOVE))
        appendLine("- By the run-up in the 5 trading days before: fell 10%+ -> 54.8% up; fell 5-10% -> 53.4%; " +
            "flat -> 52.5%; rose 5-10% -> 51.4%; rose 10%+ -> 49.0%.")
        runUp?.let {
            val (up, n) = afterRunUp(it.pct)
            appendLine("- For this stock's run-up (%+.1f%%): %.1f%% up in %,d similar reports.".format(it.pct, up, n))
        }
        appendLine("- Beat estimates by 5%+ -> 61% up; missed by 5%+ -> 36% up (the result itself is still unknown).")
        appendLine(
            "- From about a week before the reaction day to its close (report day included): %.1f%% up, average move ±%.1f%%; "
                .format(UP_WEEK_AND_REACTION, AVG_MOVE_WEEK_AND_REACTION) +
                "about half of that move came before the report. After a fall of 10%+ in the 3 weeks before that week: " +
                "59% up; after a rise of 10%+: 55% up."
        )
        appendLine("- A statistical model using run-ups, past reactions, past surprises, size and the market was right only " +
            "51.8% of the time on 2024-2026, the same as always guessing up.")
    }
}
