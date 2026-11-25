package com.eventradar.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

class Repository(context: Context) {
    val store = Store(context.applicationContext)

    /** Dates are US market dates, because the calendar is for US listings. */
    private fun marketToday(): LocalDate = LocalDate.now(NEW_YORK)

    private companion object {
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

        /** Watch the run-up for reports up to a week away. */
        const val RUN_UP_WINDOW_DAYS = 7

        /** The early AI guess is made this many days (or fewer, but at least 2) before the report. */
        const val EARLY_GUESS_DAYS = 7
    }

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
    /**
     * [background] = true also makes background AI guesses (see [BackgroundGuesses]). Only the
     * hourly worker does that, so tapping Refresh stays fast.
     */
    suspend fun refresh(daysAhead: Int = 14, background: Boolean = false): RefreshResult = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<String>()
        val today = marketToday()

        val holdings = try {
            syncPortfolio()
        } catch (e: Exception) {
            warnings += "Trading 212 sync failed (${e.message}). Using last known holdings."
            store.portfolioHoldings
        }
        val owned = holdings.mapNotNull { it.symbol }.toSet()
        // Trading 212 prices (USD listings only), used for the overnight move Nasdaq doesn't show.
        val t212Prices = holdings
            .filter { it.t212Ticker.endsWith("_US_EQ") && it.symbol != null && it.currentPrice != null }
            .associate { it.symbol!! to it.currentPrice!! }
        val untracked = holdings.filter { it.symbol == null && !it.isFund }
        if (untracked.isNotEmpty()) {
            warnings += "Not covered yet (non-US companies): " + untracked.joinToString { it.name }
        }

        val watched = owned + store.watchlist
        if (watched.isEmpty()) {
            return@withContext RefreshResult(emptyList(), warnings + "Add stocks to your watchlist or connect Trading 212.")
        }

        val events = mutableListOf<EarningsEvent>()
        val everyone = mutableListOf<EarningsEvent>() // all companies, for background guesses
        // Start a few days back so a report from last night stays visible on its reaction day.
        for (offset in -3..daysAhead) {
            val day = today.plusDays(offset.toLong())
            if (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) continue
            try {
                val all = NasdaqApi.earningsOn(day)
                everyone += all
                events += all.filter { it.symbol in watched && !it.reactionDay.isBefore(today) }
            } catch (e: Exception) {
                warnings += "Calendar for $day failed: ${e.message}"
            }
        }

        val items = events
            .distinctBy { it.symbol to it.date }
            .sortedWith(compareBy({ it.date }, { it.symbol }))
            .map { event ->
                val daysUntil = ChronoUnit.DAYS.between(today, event.date).toInt()
                // Recent prices only matter close to the report: one download for run-up + early move.
                val closes = if (daysUntil <= RUN_UP_WINDOW_DAYS) recentCloses(event.symbol) else null
                RadarItem(
                    event = event,
                    stats = statsFor(event.symbol, today, warnings),
                    daysUntil = daysUntil,
                    inPortfolio = event.symbol in owned,
                    earlyMove = closes?.let { earlyMoveFor(event, it, t212Prices[event.symbol]) },
                    runUp = closes?.let { runUpFor(event, it) },
                )
            }

        scorePredictions(warnings)
        makePredictions(items, warnings)
        if (background && store.backgroundGuesses) makeBackgroundPredictions(everyone, watched, today, warnings)

        store.lastItems = items
        store.lastRefreshMillis = System.currentTimeMillis()
        warnings.forEach { android.util.Log.w("EventRadar", it) }
        android.util.Log.i("EventRadar", "refresh: ${items.size} events, ${items.count { it.stats != null }} with history")
        RefreshResult(items, warnings)
    }

    /**
     * Explore: the biggest US companies reporting in the next 7 days that you don't own or watch,
     * with their typical move, past reactions and the run-up. History is cached for 30 days, so
     * only the first load is slow.
     */
    suspend fun refreshExplore(): List<RadarItem> = withContext(Dispatchers.IO) {
        val today = marketToday()
        val watched = store.portfolioHoldings.mapNotNull { it.symbol }.toSet() + store.watchlist
        val events = (0L..7L).map { today.plusDays(it) }
            .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
            .flatMap { day -> runCatching { NasdaqApi.earningsOn(day) }.getOrDefault(emptyList()) }
        val items = BackgroundGuesses.explore(events, watched, today).map { e ->
            val closes = recentCloses(e.symbol)
            RadarItem(
                event = e,
                stats = statsFor(e.symbol, today, mutableListOf()),
                daysUntil = ChronoUnit.DAYS.between(today, e.date).toInt(),
                inPortfolio = false,
                runUp = runUpFor(e, closes),
            )
        }
        store.exploreItems = items
        store.exploreRefreshMillis = System.currentTimeMillis()
        android.util.Log.i("EventRadar", "explore: ${items.size} companies")
        items
    }

    // ------------------------------------------------------------------ AI predictions

    /**
     * Asks Claude for up to two guesses per report: an early one 2–[EARLY_GUESS_DAYS] days ahead
     * (before a rally can build up), and a final one 0–1 days ahead that sees the early guess,
     * the run-up and the latest news. Only before the report is published: a guess made after
     * the numbers are out would be cheating.
     */
    private fun makePredictions(items: List<RadarItem>, warnings: MutableList<String>) {
        val key = store.claudeKey
        if (key.isBlank()) return
        val existing = store.predictions
        val done = existing.map { it.key }.toSet()
        val now = ZonedDateTime.now(NEW_YORK)
        // (item, early?) pairs
        val due = items.mapNotNull { item ->
            val eventKey = "${item.event.symbol}|${item.event.date}"
            when {
                !now.isBefore(guessDeadlineNy(item.event.date, item.event.timing).atZone(NEW_YORK)) || eventKey in done -> null
                // before-open reports: the deadline is midnight, so the final guess comes the day before
                item.daysUntil in 0..1 -> item to false
                item.daysUntil in 2..EARLY_GUESS_DAYS && "$eventKey|early" !in done -> item to true
                else -> null
            }
        }
        if (due.isEmpty()) return

        val predictor = ClaudePredictor(key)
        val added = mutableListOf<Prediction>()
        for ((item, early) in due) {
            val e = item.event
            try {
                val headlines = withRetry { NewsApi.headlines(e.name, e.symbol) }
                val earlier = if (early) null else existing.firstOrNull { it.key == "${e.symbol}|${e.date}|early" }
                val guess = withRetry {
                    predictor.predict(e, item.stats, headlines, existing + added, item.runUp, item.daysUntil, earlier)
                }
                added += Prediction(
                    symbol = e.symbol, name = e.name, reportDate = e.date, timing = e.timing,
                    reactionDay = e.reactionDay, up = guess.up, confidence = guess.confidence,
                    reasoning = guess.reasoning,
                    headlines = guess.keyHeadlines.ifEmpty { headlines.take(3).map { it.title } },
                    createdAtMillis = System.currentTimeMillis(),
                    early = early,
                    runUpPct = item.runUp?.pct,
                )
            } catch (ex: Exception) {
                android.util.Log.w("EventRadar", "AI guess for ${e.symbol} failed", ex)
                val cause = generateSequence<Throwable>(ex) { it.cause }.last()
                warnings += "AI guess for ${e.symbol} failed: ${ex.javaClass.simpleName}: ${ex.message}" +
                    if (cause !== ex) " (cause: ${cause.javaClass.simpleName}: ${cause.message})" else ""
            }
        }
        if (added.isNotEmpty()) store.predictions = existing + added
    }

    private fun makeBackgroundPredictions(
        everyone: List<EarningsEvent>,
        watched: Set<String>,
        today: LocalDate,
        warnings: MutableList<String>,
    ) {
        val key = store.claudeKey
        if (key.isBlank()) return
        val existing = store.predictions
        val due = BackgroundGuesses.pick(
            everyone, watched, existing.map { it.key }.toSet(), ZonedDateTime.now(NEW_YORK).toLocalDateTime(),
        )
        if (due.isEmpty()) return
        val predictor = ClaudePredictor(key)
        val added = mutableListOf<Prediction>()
        for ((e, early) in due) {
            try {
                val stats = statsFor(e.symbol, today, mutableListOf())
                val runUp = runUpFor(e, recentCloses(e.symbol))
                val headlines = withRetry { NewsApi.headlines(e.name, e.symbol) }
                val daysUntil = ChronoUnit.DAYS.between(today, e.date).toInt()
                val earlier = if (early) null else existing.firstOrNull { it.key == "${e.symbol}|${e.date}|early" }
                val guess = withRetry {
                    predictor.predict(e, stats, headlines, existing + added, runUp, daysUntil, earlier)
                }
                added += Prediction(
                    symbol = e.symbol, name = e.name, reportDate = e.date, timing = e.timing,
                    reactionDay = e.reactionDay, up = guess.up, confidence = guess.confidence,
                    reasoning = guess.reasoning,
                    headlines = guess.keyHeadlines.ifEmpty { headlines.take(3).map { it.title } },
                    createdAtMillis = System.currentTimeMillis(),
                    runUpPct = runUp?.pct,
                    background = true,
                    early = early,
                )
            } catch (ex: Exception) {
                android.util.Log.w("EventRadar", "Background guess for ${e.symbol} failed", ex)
            }
        }
        android.util.Log.i("EventRadar", "Background guesses: ${added.joinToString { it.symbol }}")
        // Re-read: makePredictions may have saved in between.
        if (added.isNotEmpty()) store.predictions = store.predictions + added
    }

    /** Mobile networks drop requests now and then: try once more after a short pause. */
    private fun <T> withRetry(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Thread.sleep(3000)
        block()
    }

    /** Fills in the real reaction-day move for guesses whose reaction day has closed. */
    private fun scorePredictions(warnings: MutableList<String>) {
        val all = store.predictions
        val now = ZonedDateTime.now(NEW_YORK)
        var changed = false
        val updated = all.map { p ->
            val closed = now.isAfter(p.reactionDay.atTime(16, 30).atZone(NEW_YORK))
            if (p.resolved || !closed) return@map p
            try {
                val closes = NasdaqApi.dailyCloses(p.symbol, years = 1)
                MoveCalculator.changeOn(closes, p.reactionDay)
                    ?.let { changed = true; p.copy(actualPct = it) } ?: p
            } catch (ex: Exception) {
                warnings += "Could not score ${p.symbol}: ${ex.message}"
                p
            }
        }
        if (changed) store.predictions = updated
    }

    private fun recentCloses(symbol: String): List<DailyClose> = try {
        NasdaqApi.dailyCloses(symbol, years = 1)
    } catch (ex: Exception) {
        android.util.Log.w("EventRadar", "Prices for $symbol failed", ex)
        emptyList()
    }

    /** The rally (or slide) into the report, using the live price while the market is open. */
    private fun runUpFor(e: EarningsEvent, closes: List<DailyClose>): RunUp? {
        val live = try {
            NasdaqApi.liveQuote(e.symbol)
        } catch (ex: Exception) {
            android.util.Log.w("EventRadar", "Live quote ${e.symbol} failed", ex)
            null
        }
        return MoveCalculator.runUp(e, closes, live)
    }

    /** After-hours / pre-market move, only between the release and the reaction day's close. */
    private fun earlyMoveFor(e: EarningsEvent, closes: List<DailyClose>, t212Price: Double?): EarlyMove? {
        val now = ZonedDateTime.now(NEW_YORK).toLocalDateTime()
        val start = if (e.timing == Timing.AFTER_CLOSE) e.date.atTime(16, 0) else e.date.atTime(4, 0)
        if (now.isBefore(start) || !now.isBefore(e.reactionDay.atTime(16, 0))) return null
        return try {
            val quotes = listOf(true, false).mapNotNull { pre ->
                try {
                    NasdaqApi.extendedQuote(e.symbol, pre)
                } catch (ex: Exception) {
                    android.util.Log.w("EventRadar", "Extended quote ${e.symbol} pre=$pre failed", ex)
                    null
                }
            }
            val overnight = MoveCalculator.overnightQuote(
                t212Price, now, closes.lastOrNull { it.date < e.reactionDay }?.close, quotes.maxByOrNull { it.asOf },
            )
            MoveCalculator.earlyMove(e, quotes + listOfNotNull(overnight), closes).also {
                android.util.Log.i(
                    "EventRadar",
                    "Early move ${e.symbol}: quotes=$quotes lastClose=${closes.lastOrNull()} -> $it",
                )
            }
        } catch (ex: Exception) {
            android.util.Log.w("EventRadar", "Early move for ${e.symbol} failed", ex)
            null
        }
    }


    private fun statsFor(symbol: String, today: LocalDate, warnings: MutableList<String>): MoveStats? {
        store.cachedStats(symbol, today)?.let { return it }
        return try {
            val reports = NasdaqApi.pastReportDates(symbol)
            // Nasdaq first (reliable); Yahoo only as a fallback because it often answers 429.
            val closes = runCatching { NasdaqApi.dailyCloses(symbol) }.getOrNull()
                ?.takeIf { it.size > 50 }
                ?: YahooApi.dailyCloses(symbol)
            MoveCalculator.stats(closes, reports)?.also { store.saveStats(symbol, it, today) }
        } catch (e: Exception) {
            // A dropped connection must not wipe the history: fall back to the last saved copy.
            val old = store.cachedStats(symbol, today, anyAge = true)
            warnings += if (old != null) "Could not update history for $symbol (${e.message}); showing the saved copy."
            else "No move history for $symbol (${e.message})."
            old
        }
    }
}
