package com.eventradar.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
        val holdings = resolveUsListings(Trading212Api(s.apiKey, s.apiSecret, s.practice).positions())
        store.portfolioHoldings = holdings
        holdings
    }

    /**
     * Resolves the real US ticker of every stock holding via its ISIN. Needed because
     * Trading 212 tickers can be outdated (e.g. "SVFC_US_EQ" is Symbotic = SYM) and because
     * US companies bought on Xetra ("NTHd_EQ") have no US ticker at all.
     */
    private fun resolveUsListings(holdings: List<Holding>): List<Holding> {
        val unknown = holdings
            .filter { !it.isFund && it.isin.isNotBlank() && store.cachedUsTicker(it.isin) == null }
            .map { it.isin }
        if (unknown.isNotEmpty()) {
            runCatching { store.saveUsTickers(OpenFigiApi.usTickers(unknown)) }
        }
        return holdings.map { h ->
            if (h.isFund || h.isin.isBlank()) return@map h
            val ticker = store.cachedUsTicker(h.isin)?.ifBlank { null }
            when {
                // European ordinaries only trade OTC in the US (e.g. Rheinmetall = RNMBF) and are
                // not in the US earnings calendar, so treat them as not covered yet.
                ticker != null && isOtcForeignOrdinary(ticker, h) -> h.copy(symbol = null)
                else -> h.copy(symbol = ticker ?: h.symbol)
            }
        }
    }

    private fun isOtcForeignOrdinary(ticker: String, h: Holding) =
        !h.isUsCompany && ticker.length == 5 && ticker.endsWith("F")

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
        val untracked = holdings.filter { it.symbol == null && !it.isFund }
        if (untracked.isNotEmpty()) {
            warnings += "Not covered yet (non-US companies): " + untracked.joinToString { it.name }
        }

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

    /**
     * Earnings-reaction history for every tracked stock (portfolio + watchlist).
     * Uses the 30-day cache, so only the first load is slow.
     */
    suspend fun historyTable(onProgress: (done: Int, total: Int) -> Unit): List<HistoryRow> =
        withContext(Dispatchers.IO) {
            val today = marketToday()
            val names = mutableMapOf<String, String>()
            val owned = store.portfolioHoldings.mapNotNull { h -> h.symbol?.also { names[it] = h.name } }.toSet()
            val symbols = (owned + store.watchlist).sorted()
            val upcoming = store.lastItems.associate { it.event.symbol to it.event.date }
            val ignored = mutableListOf<String>()

            symbols.mapIndexed { i, symbol ->
                val cached = store.cachedStats(symbol, today)
                val stats = cached ?: statsFor(symbol, today, ignored).also { delay(250) } // be gentle with free APIs
                onProgress(i + 1, symbols.size)
                HistoryRow(symbol, names[symbol] ?: symbol, stats, symbol in owned, upcoming[symbol])
            }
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
