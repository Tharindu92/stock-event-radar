package com.eventradar.data

import java.time.LocalDate

/** Why a stock made a big move, as Claude read it from that day's headlines. */
enum class MoveCategory(val label: String) {
    PARTNERSHIP("partnership / contract"),
    ANALYST("analyst call"),
    ACQUISITION("acquisition / merger"),
    PRODUCT("product / approval"),
    RESULTS("results / guidance"),
    FINANCING("share sale / financing"),
    LEGAL("legal / regulatory"),
    MARKET("whole market / sector"),
    NO_CLEAR_NEWS("no clear news"),
    OTHER("other");

    companion object {
        fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: OTHER
    }
}

/** How well the news found explains a move. */
enum class ReasonStrength(val label: String) {
    CLEAR("clear"),
    LIKELY("likely"),
    WEAK("weak: maybe not the real reason");

    companion object {
        fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: WEAK
    }
}

/**
 * Several of your stocks moving on one cause the same day, e.g. "Cybersecurity rally". [peers] are
 * your other stocks Claude thinks the same news concerns but that moved less, with their % that day.
 */
data class MoveTheme(
    val date: LocalDate,
    val name: String,
    val summary: String,
    val symbols: List<String>,
    val peers: List<Pair<String, Double?>> = emptyList(),
) {
    val key get() = "$name|$date"
}

/**
 * A big one-day move (±[BigMoves.THRESHOLD_PCT]% or more) of a stock you own or watch that is not an
 * earnings reaction. [movePct] is the close (or the latest price, while trading) vs the previous
 * close. [after1] / [after5] / [after20] are the following 1 / 5 / 20 trading days relative to
 * the market (SPY), filled in as they happen.
 */
data class BigMove(
    val symbol: String,
    val name: String,
    val date: LocalDate,
    val movePct: Double,
    val price: Double,
    val reason: String? = null,
    val category: MoveCategory? = null,
    val headlines: List<String> = emptyList(),
    val marketPct: Double? = null,
    val after1: Double? = null,
    val after5: Double? = null,
    val after20: Double? = null,
    val strength: ReasonStrength? = null,
    /** The theme (see [MoveTheme]) this move was part of, if any. */
    val theme: String? = null,
) {
    val key get() = "$symbol|$date"
    val up get() = movePct > 0
}

object BigMoves {
    const val THRESHOLD_PCT = 8.0

    /** Moves are kept this long (the 20-day follow-through needs about 4 weeks). */
    const val KEEP_DAYS = 60L

    /**
     * Big moves in the last [lookback] bars of [closes] (oldest first; the last bar may be today,
     * still trading). [reportDays] are dates whose move is an earnings reaction, so they are skipped.
     */
    fun detect(
        symbol: String,
        name: String,
        closes: List<DailyClose>,
        reportDays: Set<LocalDate>,
        lookback: Int = 5,
        market: List<DailyClose> = emptyList(),
    ): List<BigMove> {
        val sorted = closes.sortedBy { it.date }
        return (maxOf(1, sorted.size - lookback) until sorted.size).mapNotNull { i ->
            val day = sorted[i]
            if (day.date in reportDays) return@mapNotNull null
            val move = (day.close / sorted[i - 1].close - 1) * 100
            if (kotlin.math.abs(move) < THRESHOLD_PCT) return@mapNotNull null
            BigMove(symbol, name, day.date, move, day.close, marketPct = changeOn(market, day.date))
        }
    }

    /** Follow-through vs the market after [m.date]: 1, 5, 20 trading days, once they exist. */
    fun followThrough(m: BigMove, closes: List<DailyClose>, market: List<DailyClose>): BigMove {
        val s = closes.sortedBy { it.date }
        val i = s.indexOfFirst { it.date == m.date }
        if (i < 0) return m
        fun after(n: Int): Double? {
            val later = s.getOrNull(i + n) ?: return null
            val own = (later.close / s[i].close - 1) * 100
            val mkt = marketChange(market, m.date, later.date) ?: return own
            return own - mkt
        }
        return m.copy(after1 = after(1) ?: m.after1, after5 = after(5) ?: m.after5, after20 = after(20) ?: m.after20)
    }

    /** Adds new themes; one with the same day and name is replaced (it may have grown). Old ones drop off. */
    fun mergeThemes(old: List<MoveTheme>, found: List<MoveTheme>, today: LocalDate): List<MoveTheme> {
        val byKey = old.associateBy { it.key }.toMutableMap()
        found.forEach { f ->
            val o = byKey[f.key]
            byKey[f.key] = if (o == null) f else f.copy(symbols = (o.symbols + f.symbols).distinct(), peers = (o.peers + f.peers).distinctBy { it.first })
        }
        return byKey.values.filter { !it.date.isBefore(today.minusDays(KEEP_DAYS)) }.sortedByDescending { it.date }
    }

    /** Adds new moves and updates known ones (latest price; the reason is kept). */
    fun merge(old: List<BigMove>, found: List<BigMove>, today: LocalDate): List<BigMove> {
        val byKey = old.associateBy { it.key }.toMutableMap()
        found.forEach { f ->
            val o = byKey[f.key]
            byKey[f.key] = if (o == null) f else o.copy(movePct = f.movePct, price = f.price, marketPct = f.marketPct ?: o.marketPct)
        }
        return byKey.values.filter { !it.date.isBefore(today.minusDays(KEEP_DAYS)) }.sortedByDescending { it.date }
    }

    /**
     * What history says after a move like this (research/BIG_MOVES.md: 58,702 non-earnings moves of
     * US stocks, 2017-2026, measured against the market over the next 5 trading days).
     */
    fun historyText(movePct: Double): String {
        val a = kotlin.math.abs(movePct)
        return if (movePct > 0) {
            val (lagged, median) = when {
                a >= 30 -> 51 to -0.3
                a >= 15 -> 55 to -1.3
                else -> 53 to -0.6
            }
            "History: after a jump like this, $lagged% of stocks lagged the market over the next week " +
                "(median " + "%+.1f%%".format(median) + "). Chasing it has not paid on average."
        } else {
            val (fell, median) = when {
                a >= 30 -> 49 to 0.4
                a >= 15 -> 47 to 1.0
                else -> 49 to 0.1
            }
            "History: after a drop like this, $fell% kept lagging the market over the next week " +
                "(median " + "%+.1f%%".format(median) + "): close to a coin flip."
        }
    }

    private fun changeOn(closes: List<DailyClose>, day: LocalDate): Double? {
        val s = closes.sortedBy { it.date }
        val i = s.indexOfFirst { it.date == day }
        return if (i <= 0) null else (s[i].close / s[i - 1].close - 1) * 100
    }

    private fun marketChange(market: List<DailyClose>, from: LocalDate, to: LocalDate): Double? {
        val a = market.firstOrNull { it.date == from }?.close ?: return null
        val b = market.firstOrNull { it.date == to }?.close ?: return null
        return (b / a - 1) * 100
    }
}
