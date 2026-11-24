package com.eventradar.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class Repository(context: Context) {
    val store = Store(context.applicationContext)

    /** Dates are US market dates, because the calendar is for US listings. */
    private fun marketToday(): LocalDate = LocalDate.now(ZoneId.of("America/New_York"))

    /** Pulls Trading 212 holdings (if a key is set) and returns the US symbols. */
    suspend fun syncPortfolio(): List<Holding> = withContext(Dispatchers.IO) {
        val s = store.t212
        if (!s.configured) return@withContext store.portfolioHoldings
        val holdings = Trading212Api(s.apiKey, s.apiSecret, s.practice).positions()
        store.portfolioHoldings = holdings
        holdings
    }

    /**
     * Scans the next [daysAhead] calendar days for earnings of watched or owned stocks
     * and attaches each stock's typical earnings-day move.
     */
    suspend fun refresh(daysAhead: Int = 14): RefreshResult = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<String>()
        val today = marketToday()

        val holdings = try {
            syncPortfolio()
        } catch (e: Exception) {
            warnings += "Trading 212 sync failed (${e.message}). Using last known holdings."
            store.portfolioHoldings
        }
        val owned = holdings.mapNotNull { it.symbol }.toSet()
        val skipped = holdings.count { it.symbol == null }
        if (skipped > 0) warnings += "$skipped non-US holding(s) skipped (calendar covers US listings only)."

        val watched = owned + store.watchlist
        if (watched.isEmpty()) {
            return@withContext RefreshResult(emptyList(), warnings + "Add stocks to your watchlist or connect Trading 212.")
        }

        val events = mutableListOf<EarningsEvent>()
        for (offset in 0..daysAhead) {
            val day = today.plusDays(offset.toLong())
            if (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) continue
            try {
                events += NasdaqApi.earningsOn(day).filter { it.symbol in watched }
            } catch (e: Exception) {
                warnings += "Calendar for $day failed: ${e.message}"
            }
        }

        val items = events
            .distinctBy { it.symbol to it.date }
            .sortedWith(compareBy({ it.date }, { it.symbol }))
            .map { event ->
                RadarItem(
                    event = event,
                    stats = statsFor(event.symbol, today, warnings),
                    daysUntil = ChronoUnit.DAYS.between(today, event.date).toInt(),
                    inPortfolio = event.symbol in owned,
                )
            }

        store.lastItems = items
        store.lastRefreshMillis = System.currentTimeMillis()
        RefreshResult(items, warnings)
    }

    private fun statsFor(symbol: String, today: LocalDate, warnings: MutableList<String>): MoveStats? {
        store.cachedStats(symbol, today)?.let { return it }
        return try {
            val reports = NasdaqApi.pastReportDates(symbol)
            val closes = YahooApi.dailyCloses(symbol)
            MoveCalculator.stats(closes, reports)?.also { store.saveStats(symbol, it, today) }
        } catch (e: Exception) {
            warnings += "No move history for $symbol (${e.message})."
            null
        }
    }
}
