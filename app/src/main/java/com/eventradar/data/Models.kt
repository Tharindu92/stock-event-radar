package com.eventradar.data

import java.time.DayOfWeek
import java.time.LocalDate

/** When the company publishes its numbers relative to the US trading session. */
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
    /** The first trading day on which the market can react to the report. */
    val reactionDay: LocalDate
        get() = if (timing == Timing.AFTER_CLOSE) nextWeekday(date) else date
}

/** The price reaction to one past earnings report (signed %, e.g. -12.4). */
data class PastMove(val reportDate: LocalDate, val changePct: Double)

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
)

/** One row of the History table. */
data class HistoryRow(
    val symbol: String,
    val name: String,
    val stats: MoveStats?,
    val inPortfolio: Boolean,
    val nextReport: LocalDate?, // set when the stock reports within the radar window
)

data class RefreshResult(
    val items: List<RadarItem>,
    val warnings: List<String>,
)

fun nextWeekday(date: LocalDate): LocalDate {
    var d = date.plusDays(1)
    while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
    return d
}
