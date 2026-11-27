package com.eventradar.data

import java.time.DayOfWeek
import java.time.LocalDate

/** When the company publishes its numbers relative to its exchange's trading session. */
enum class Timing(val label: String) {
    BEFORE_OPEN("before market open"),
    AFTER_CLOSE("after market close"),
    UNKNOWN("time not announced");

    companion object {
        fun fromNasdaq(value: String?): Timing = when (value) {
            "time-pre-market" -> BEFORE_OPEN
            "time-after-hours" -> AFTER_CLOSE
            else -> UNKNOWN
        }
    }
}

data class EarningsEvent(
    val symbol: String,
    val name: String,
    val date: LocalDate,
    val timing: Timing,
    val epsForecast: String?,
    val marketCap: String?,
) {
    /** Where the stock trades: US, or a European exchange for symbols like "RHM.DE". */
    val exchange: Exchange get() = Exchange.of(symbol)

    /** The first trading day on which the market can react to the report. */
    val reactionDay: LocalDate
        get() = if (timing == Timing.AFTER_CLOSE) nextWeekday(date) else date
}

/**
 * The price reaction to one past earnings report (signed %, e.g. -12.4), and the run-up:
 * how much the price moved in the [MoveCalculator.RUN_UP_DAYS] trading days BEFORE it.
 */
data class PastMove(val reportDate: LocalDate, val changePct: Double, val runUpPct: Double? = null)

/** How strongly the stock reacted to its recent earnings reports (avg/max are absolute %). */
data class MoveStats(
    val avgMovePct: Double,
    val maxMovePct: Double,
    val samples: Int,
    val history: List<PastMove> = emptyList(), // newest first
) {
    val ups get() = history.count { it.changePct > 0 }
    val downs get() = history.count { it.changePct < 0 }
}

data class RadarItem(
    val event: EarningsEvent,
    val stats: MoveStats?,
    val daysUntil: Int,
    val inPortfolio: Boolean,
    /** After-hours / pre-market move once the report is out, before regular trading reacts. */
    val earlyMove: EarlyMove? = null,
    /** How much the price moved in the days before the report (the "rally"). */
    val runUp: RunUp? = null,
    /** The reaction day's close-to-close move, once that day has closed. */
    val reactionPct: Double? = null,
)

/**
 * Price change from the close [MoveCalculator.RUN_UP_DAYS] trading days ago ([fromDate]) to
 * [price]: the last close before the reaction day, or the live price during today's session
 * ([live] = true). [asOf] is US Eastern time.
 */
data class RunUp(
    val pct: Double,
    val fromDate: LocalDate,
    val price: Double,
    val asOf: java.time.LocalDateTime,
    val live: Boolean,
)

/** A price from extended trading (US time), compared with the last regular close before the reaction day. */
data class EarlyMove(
    val pct: Double,
    val price: Double,
    val preMarket: Boolean,
    val asOf: java.time.LocalDateTime,
    /** Trading 212's overnight price (20:00–04:00 US time), which Nasdaq does not show. */
    val overnight: Boolean = false,
) {
    val sessionName get() = when {
        overnight -> "overnight"
        preMarket -> "pre-market"
        else -> "after-hours"
    }
}

/**
 * An AI guess made BEFORE an earnings report, later scored against the real move.
 * It is scored on [sinceGuessPct]: from the price when the guess was made to the reaction day's
 * close, so a rally or drop before the report counts too. [actualPct] is the reaction day alone.
 */
data class Prediction(
    val symbol: String,
    val name: String,
    val reportDate: LocalDate,
    val timing: Timing,
    val reactionDay: LocalDate,
    val up: Boolean,
    val confidence: Int,          // 50..95
    val reasoning: String,
    val headlines: List<String>,  // the headlines the guess was based on
    val createdAtMillis: Long,
    val actualPct: Double? = null,
    /** true = the first guess, about a week ahead; false = the guess made the day before (or on the day). */
    val early: Boolean = false,
    /** The run-up into the report when the guess was made, so later guesses can learn from it. */
    val runUpPct: Double? = null,
    /** A background guess on a big company you don't follow (see BackgroundGuesses). */
    val background: Boolean = false,
    /** Price when the guess was made (live price or last close), in the stock's currency. */
    val priceAtGuess: Double? = null,
    /** Change from [priceAtGuess] to the reaction day's close, in %. */
    val sinceGuessPct: Double? = null,
    /**
     * The part of [sinceGuessPct] before the report: from [priceAtGuess] to the last close before
     * the reaction day. The rest is the reaction day itself ([actualPct]).
     */
    val beforeReportPct: Double? = null,
) {
    val exchange: Exchange get() = Exchange.of(symbol)

    /** One report can have two guesses: an early one and a final one. */
    val key get() = if (early) "$eventKey|early" else eventKey
    val eventKey get() = "$symbol|$reportDate"
    val resolved get() = actualPct != null

    /** The move the guess is scored on: since the guess; the reaction day only if no guess price is known. */
    val scoredPct: Double? get() = sinceGuessPct ?: actualPct
    val correct: Boolean? get() = scoredPct?.let { (it >= 0) == up }
}

data class RefreshResult(
    val items: List<RadarItem>,
    val warnings: List<String>,
)

/**
 * Unscored guesses follow later news about their report's time: a guess made while the time was
 * "not announced" assumed a reaction on the report day; if the company then says "after the
 * close", the reaction (and the score) is the next trading day.
 */
fun updateTimings(predictions: List<Prediction>, events: List<EarningsEvent>): List<Prediction> {
    val known = events.filter { it.timing != Timing.UNKNOWN }.associateBy { "${it.symbol}|${it.date}" }
    return predictions.map { p ->
        val e = known[p.eventKey]
        if (p.resolved || e == null || e.timing == p.timing) p
        else p.copy(timing = e.timing, reactionDay = e.reactionDay)
    }
}

fun nextWeekday(date: LocalDate): LocalDate {
    var d = date.plusDays(1)
    while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
    return d
}

/**
 * Last moment an AI guess may be made (US Eastern): it must not see the results in the news.
 * Before-open results often come out early in the morning (Europe: ~07:00), and an unknown time
 * could be any time of day, so those are guessed by midnight (exchange time) before the report
 * day. After-close: until the [exchange]'s close.
 */
fun guessDeadlineNy(date: LocalDate, timing: Timing, exchange: Exchange = Exchange.US): java.time.LocalDateTime =
    when (timing) {
        Timing.AFTER_CLOSE -> exchange.closeNy(date)
        else -> exchange.toNy(date, java.time.LocalTime.MIDNIGHT)
    }

/** When the numbers become public (US Eastern). Before-open or unknown: assume 30 minutes before the open. */
fun publishTimeNy(date: LocalDate, timing: Timing, exchange: Exchange = Exchange.US): java.time.LocalDateTime =
    when (timing) {
        Timing.AFTER_CLOSE -> exchange.closeNy(date)
        else -> exchange.openNy(date).minusMinutes(30)
    }
