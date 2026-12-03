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

    init {
        // Lets network calls wait for the connection to come back (see NetworkGate).
        val connectivity = context.applicationContext.getSystemService(android.net.ConnectivityManager::class.java)
        NetworkGate.isOnline = {
            val caps = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
            caps != null &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }

    /** Dates are US market dates, because the calendar is for US listings. */
    private fun marketToday(): LocalDate = LocalDate.now(NEW_YORK)

    private companion object {
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

        /** At most this many big moves get an explanation per run (one Claude call each). */
        const val MAX_EXPLAIN_PER_RUN = 5

        private val bigMoveLock = Any()

        /** Watch the run-up for reports up to a week away. */
        const val RUN_UP_WINDOW_DAYS = 7

        /** The early AI guess is made this many days (or fewer, but at least 2) before the report. */
        const val EARLY_GUESS_DAYS = 7

        /**
         * Only one guess run at a time per app process. Android can stop an hourly run and start
         * the next while the old one's network calls still finish; without this both saved the
         * same guesses (VEEV was guessed five times).
         */
        private val guessLock = Any()
    }

    /**
     * One-time repair: guesses made over the Thanksgiving weekend 2026 saved a stale price because
     * Nasdaq's history lacked Friday 27 Nov. A guess made outside trading hours should carry the
     * last close; where it doesn't, the price (and any score) is recomputed.
     */
    private fun repairGuessPrices() {
        val all = store.predictions
        val closesBySymbol = mutableMapOf<String, List<DailyClose>>()
        var failed = false
        val repaired = all.map { p ->
            val pg = p.priceAtGuess ?: return@map p
            val at = java.time.Instant.ofEpochMilli(p.createdAtMillis).atZone(p.exchange.zone).toLocalDateTime()
            if (!MoveCalculator.outsideSession(at, p.exchange.open, p.exchange.close)) return@map p
            val closes = try {
                closesBySymbol.getOrPut(p.symbol) { pricesFor(p.symbol, years = 1) }
            } catch (ex: Exception) {
                failed = true
                return@map p
            }
            val right = MoveCalculator.priceAt(closes, at, p.exchange.open) ?: return@map p
            if (kotlin.math.abs(right / pg - 1) < 0.001) return@map p
            android.util.Log.i("EventRadar", "Guess price ${p.key}: $pg -> $right")
            p.copy(
                priceAtGuess = right,
                sinceGuessPct = if (p.resolved) MoveCalculator.changeSince(closes, right, p.reactionDay) else null,
                beforeReportPct = if (p.resolved) MoveCalculator.changeBefore(closes, right, p.reactionDay) else null,
            )
        }
        if (repaired != all) store.predictions = repaired
        if (!failed) store.guessPricesRepaired = true
    }

    /** Big-move check on its own, for hourly runs that skip the full refresh. */
    suspend fun checkBigMovesOnly() = withContext(Dispatchers.IO) {
        val holdings = store.portfolioHoldings
        val watched = holdings.mapNotNull { it.symbol }.toSet() + store.watchlist
        checkBigMoves(watched, holdings, store.lastItems, mutableListOf())
    }

    /**
     * Finds ±8% days of your stocks that aren't earnings reactions (one Yahoo request per 20
     * stocks), asks Claude for the reason of new ones, and fills in what happened after.
     */
    private fun checkBigMoves(
        watched: Set<String>,
        holdings: List<Holding>,
        items: List<RadarItem>,
        warnings: MutableList<String>,
    ) = synchronized(bigMoveLock) {
        if (watched.isEmpty()) return@synchronized
        val prices = YahooApi.spark(watched.toList() + "SPY")
        val spy = prices["SPY"].orEmpty()
        val names = holdings.filter { it.symbol != null }.associate { it.symbol!! to it.name } +
            items.associate { it.event.symbol to it.event.name }
        // Earnings reactions are covered elsewhere: the report day and the reaction day.
        val reportDays = items.map { it.event }
            .groupBy({ it.symbol }, { listOf(it.date, it.reactionDay) })
            .mapValues { (_, d) -> d.flatten().toMutableSet() }.toMutableMap()
        store.predictions.forEach { p -> reportDays.getOrPut(p.symbol) { mutableSetOf() } += listOf(p.reportDate, p.reactionDay) }
        items.forEach { it.stats?.history?.forEach { m ->
            reportDays.getOrPut(it.event.symbol) { mutableSetOf() } += listOf(m.reportDate, nextWeekday(m.reportDate))
        } }

        val found = watched.flatMap { s ->
            val closes = prices[s] ?: return@flatMap emptyList()
            // 3 trading days: the earnings window above (3 calendar days back) always covers them.
            BigMoves.detect(s, names[s] ?: s, closes, reportDays[s].orEmpty(), lookback = 3, market = spy)
        }
        val today = marketToday()
        var moves = BigMoves.merge(store.bigMoves, found, today)
            .map { m -> prices[m.symbol]?.let { BigMoves.followThrough(m, it, spy) } ?: m }

        // Reasons for new moves: one Claude call per day, so moves with one cause become a theme.
        val key = store.claudeKey
        val byDay = moves.filter { it.reason == null }.groupBy { it.date }.entries
            .sortedByDescending { it.key }.take(2) // at most 2 days per run
        var themes = store.moveThemes
        for ((day, dayMoves) in byDay) {
            val batch = dayMoves.take(MAX_EXPLAIN_PER_RUN)
            if (key.isBlank()) {
                val done = batch.associate { it.key to it.copy(reason = "Reason not checked (no Anthropic key).") }
                moves = moves.map { done[it.key] ?: it }
                continue
            }
            try {
                val withNews = batch.map { m -> m to withRetry { NewsApi.headlines(m.name, m.symbol, around = m.date) } }
                val moved = batch.map { it.symbol }.toSet()
                val others = watched.filter { it !in moved }.sorted().map { s ->
                    s to prices[s]?.let { c -> MoveCalculator.changeOn(c, day) }
                }
                val r = withRetry { ClaudePredictor(key).explainDay(day, withNews, others, batch.first().marketPct) }
                store.recordUsage(background = true, r.inputTokens, r.outputTokens)
                val bySymbol = r.reasons.associateBy { it.symbol }
                val done = batch.associate { m ->
                    val x = bySymbol[m.symbol]
                    m.key to if (x == null) m.copy(reason = "No reason found.", strength = ReasonStrength.WEAK)
                    else m.copy(
                        reason = x.reason, category = x.category, strength = x.strength,
                        theme = x.theme?.takeIf { t -> r.themes.any { it.name == t } }, headlines = x.keyHeadlines,
                    )
                }
                moves = moves.map { done[it.key] ?: it }
                themes = BigMoves.mergeThemes(themes, r.themes, today)
            } catch (ex: Exception) {
                warnings += "Reasons for the moves on $day failed: ${ex.message}"
            }
        }
        store.moveThemes = themes
        store.bigMoves = moves
        android.util.Log.i("EventRadar", "Big moves: ${found.joinToString { "${it.symbol} " + "%+.1f".format(it.movePct) }}")
    }

    /** See [updateTimings]. */
    private fun syncGuessTimings(events: List<EarningsEvent>) = synchronized(guessLock) {
        val all = store.predictions
        val updated = updateTimings(all, events)
        if (updated != all) {
            android.util.Log.i("EventRadar", "Report times updated for ${updated.filter { it !in all }.joinToString { it.symbol }}")
            store.predictions = updated
        }
    }

    /** Saves one guess unless a guess with the same key exists already. */
    private fun saveGuess(p: Prediction): Boolean {
        val all = store.predictions
        if (all.any { it.key == p.key }) return false
        store.predictions = all + p
        return true
    }

    /** Pulls Trading 212 holdings (if a key is set) with their US or European symbols. */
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
        val resolved = holdings.map { h ->
            if (h.isFund || h.isin.isBlank()) return@map h
            val ticker = store.cachedUsTicker(h.isin)?.ifBlank { null }
            when {
                // European ordinaries only trade OTC in the US (e.g. Rheinmetall = RNMBF) and are
                // not in the US earnings calendar: they get their home listing below instead.
                ticker != null && isOtcForeignOrdinary(ticker, h) -> h.copy(symbol = null)
                else -> h.copy(symbol = ticker ?: h.symbol)
            }
        }
        return resolveHomeListings(resolved)
    }

    /** European companies: their listing on the home exchange ("RHM.DE"), found once via Yahoo. */
    private fun resolveHomeListings(holdings: List<Holding>): List<Holding> {
        for (h in holdings) {
            if (h.symbol != null || h.isFund || h.isin.isBlank() || store.cachedHomeTicker(h.isin) != null) continue
            // Not saved on a network error, so it is tried again next time.
            runCatching { YahooApi.homeListing(h.name, h.isin) }
                .onSuccess { store.saveHomeTicker(h.isin, it) }
                .onFailure { android.util.Log.w("EventRadar", "Home listing for ${h.name} failed", it) }
        }
        return holdings.map { h ->
            if (h.symbol != null || h.isFund || h.isin.isBlank()) h
            else h.copy(symbol = store.cachedHomeTicker(h.isin)?.ifBlank { null })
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
            warnings += "Not covered yet (no listing found): " + untracked.joinToString { it.name }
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

        events += europeanEvents(watched, holdings, today, daysAhead, warnings)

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
                    reactionPct = closes?.let { reactionFor(event, it) },
                )
            }

        syncGuessTimings(everyone + events)
        val scoreWarnings = mutableListOf<String>()
        scorePredictions(scoreWarnings)
        makePredictions(items, warnings)
        if (scoreWarnings.isNotEmpty()) {
            // A second chance at the end of the run: the connection is often back by now.
            scoreWarnings.clear()
            scorePredictions(scoreWarnings)
        }
        warnings += scoreWarnings
        if (background && store.backgroundGuesses) {
            if (everyone.isEmpty()) noteBackgroundRun("skipped: the US calendar could not be loaded")
            else makeBackgroundPredictions(everyone, watched, today, warnings)
        }

        runCatching { checkBigMoves(watched, holdings, items, warnings) }
            .onFailure { warnings += "Big-move check failed: ${it.message}" }

        store.lastItems = items
        store.lastRefreshMillis = System.currentTimeMillis()
        warnings.forEach { android.util.Log.w("EventRadar", it) }
        android.util.Log.i("EventRadar", "refresh: ${items.size} events, ${items.count { it.stats != null }} with history")
        RefreshResult(items, warnings)
    }

    /**
     * European stocks are not in Nasdaq's calendar: ask Yahoo for each one's next confirmed
     * report. Past dates are remembered, so their history grows even where Yahoo lists none.
     */
    private fun europeanEvents(
        watched: Set<String>,
        holdings: List<Holding>,
        today: LocalDate,
        daysAhead: Int,
        warnings: MutableList<String>,
    ): List<EarningsEvent> {
        val names = holdings.filter { it.symbol != null }.associate { it.symbol!! to it.name }
        val events = mutableListOf<EarningsEvent>()
        val noDate = mutableListOf<String>()
        for (symbol in watched.filter { !Exchange.of(it).isUs }.sorted()) {
            val name = names[symbol] ?: symbol
            try {
                val e = withRetry { YahooApi.nextReport(symbol, name) }
                if (e == null) {
                    noDate += name
                    continue
                }
                if (!e.date.isAfter(today)) store.rememberReportDate(symbol, e.date)
                if (!e.reactionDay.isBefore(today) && !e.date.isAfter(today.plusDays(daysAhead.toLong()))) events += e
            } catch (ex: Exception) {
                warnings += "Report date for $name failed: ${ex.message}"
            }
        }
        if (noDate.isNotEmpty()) warnings += "No confirmed report date yet: " + noDate.joinToString()
        return events
    }

    /**
     * Explore: the biggest US companies reporting in the next 7 days that you don't own or watch,
     * with their typical move, past reactions and the run-up. History is cached for 30 days, so
     * only the first load is slow.
     */
    suspend fun refreshExplore(): List<RadarItem> = withContext(Dispatchers.IO) {
        val today = marketToday()
        val watched = store.portfolioHoldings.mapNotNull { it.symbol }.toSet() + store.watchlist
        // From a few days back: a report from Friday evening reacts on Monday.
        val events = (-3L..7L).map { today.plusDays(it) }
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
                earlyMove = earlyMoveFor(e, closes, null),
                reactionPct = reactionFor(e, closes),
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
    private fun makePredictions(items: List<RadarItem>, warnings: MutableList<String>) = synchronized(guessLock) {
        val key = store.claudeKey
        if (key.isBlank()) return@synchronized
        val existing = store.predictions
        val done = existing.map { it.key }.toSet()
        val now = ZonedDateTime.now(NEW_YORK)
        // (item, early?) pairs
        val due = items.mapNotNull { item ->
            val eventKey = "${item.event.symbol}|${item.event.date}"
            when {
                !now.isBefore(guessDeadlineNy(item.event.date, item.event.timing, item.event.exchange).atZone(NEW_YORK)) ||
                    eventKey in done -> null
                // before-open reports: the deadline is midnight, so the final guess comes the day before
                item.daysUntil in 0..1 -> item to false
                item.daysUntil in 2..EARLY_GUESS_DAYS && "$eventKey|early" !in done -> item to true
                else -> null
            }
        }
        if (due.isEmpty()) return@synchronized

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
                store.recordUsage(background = false, guess.inputTokens, guess.outputTokens)
                val p = Prediction(
                    symbol = e.symbol, name = e.name, reportDate = e.date, timing = e.timing,
                    reactionDay = e.reactionDay, up = guess.up, confidence = guess.confidence,
                    reasoning = guess.reasoning,
                    headlines = guess.keyHeadlines.ifEmpty { headlines.take(3).map { it.title } },
                    createdAtMillis = System.currentTimeMillis(),
                    early = early,
                    runUpPct = item.runUp?.pct,
                    priceAtGuess = item.runUp?.price,
                )
                if (saveGuess(p)) added += p
            } catch (ex: Exception) {
                android.util.Log.w("EventRadar", "AI guess for ${e.symbol} failed", ex)
                val cause = generateSequence<Throwable>(ex) { it.cause }.last()
                warnings += "AI guess for ${e.symbol} failed: ${ex.javaClass.simpleName}: ${ex.message}" +
                    if (cause !== ex) " (cause: ${cause.javaClass.simpleName}: ${cause.message})" else ""
            }
        }
    }

    private fun makeBackgroundPredictions(
        everyone: List<EarningsEvent>,
        watched: Set<String>,
        today: LocalDate,
        warnings: MutableList<String>,
    ): Unit = synchronized(guessLock) {
        val key = store.claudeKey
        if (key.isBlank()) return noteBackgroundRun("skipped: no Anthropic key")
        val existing = store.predictions
        val due = BackgroundGuesses.pick(
            everyone, watched, existing.map { it.key }.toSet(), ZonedDateTime.now(NEW_YORK).toLocalDateTime(),
        )
        if (due.isEmpty()) return noteBackgroundRun("nothing due")
        var firstError: String? = null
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
                store.recordUsage(background = true, guess.inputTokens, guess.outputTokens)
                val p = Prediction(
                    symbol = e.symbol, name = e.name, reportDate = e.date, timing = e.timing,
                    reactionDay = e.reactionDay, up = guess.up, confidence = guess.confidence,
                    reasoning = guess.reasoning,
                    headlines = guess.keyHeadlines.ifEmpty { headlines.take(3).map { it.title } },
                    createdAtMillis = System.currentTimeMillis(),
                    runUpPct = runUp?.pct,
                    priceAtGuess = runUp?.price,
                    background = true,
                    early = early,
                )
                if (saveGuess(p)) added += p
            } catch (ex: Exception) {
                android.util.Log.w("EventRadar", "Background guess for ${e.symbol} failed", ex)
                val cause = generateSequence<Throwable>(ex) { it.cause }.last()
                if (firstError == null) firstError = "${e.symbol}: ${cause.javaClass.simpleName}: ${cause.message}".take(200)
            }
        }
        android.util.Log.i("EventRadar", "Background guesses: ${added.joinToString { it.symbol }}")
        noteBackgroundRun(
            "${due.size} due, ${added.size} made" +
                (if (added.isNotEmpty()) " (${added.joinToString { it.symbol + if (it.early) " early" else "" }})" else "") +
                (firstError?.let { " · first error: $it" } ?: "")
        )
    }

    private fun noteBackgroundRun(result: String) {
        val time = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm"))
        store.lastBackgroundRun = "$time: $result"
    }

    /** Mobile networks drop requests now and then: try once more after a short pause. */
    private fun <T> withRetry(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Thread.sleep(3000)
        block()
    }

    /**
     * Scores guesses whose reaction day has closed: the move from the price at the guess to the
     * reaction day's close (what counts), plus the reaction day alone. Guesses saved before the
     * guess price was recorded get it from the daily closes; this also rescores them.
     */
    private fun scorePredictions(warnings: MutableList<String>) = synchronized(guessLock) {
        if (!store.guessPricesRepaired) repairGuessPrices()
        val all = store.predictions
        val now = ZonedDateTime.now(NEW_YORK)
        val today = now.toLocalDate()
        var changed = false
        val closesBySymbol = mutableMapOf<String, List<DailyClose>>()
        val updated = all.map { p ->
            val closed = now.isAfter(p.exchange.closeNy(p.reactionDay).plusMinutes(30).atZone(NEW_YORK))
            val done = p.resolved && p.sinceGuessPct != null && p.beforeReportPct != null
            // Old results without a guess price: only try to fill them in for a few weeks.
            val tooOld = p.resolved && p.reactionDay.isBefore(today.minusDays(60))
            if (!closed || done || tooOld) return@map p
            try {
                val closes = closesBySymbol.getOrPut(p.symbol) { pricesFor(p.symbol, years = 1) }
                val actual = p.actualPct ?: MoveCalculator.changeOn(closes, p.reactionDay) ?: return@map p
                val guessedAt = java.time.Instant.ofEpochMilli(p.createdAtMillis).atZone(p.exchange.zone).toLocalDateTime()
                val base = p.priceAtGuess ?: MoveCalculator.priceAt(closes, guessedAt, p.exchange.open)
                val since = base?.let { MoveCalculator.changeSince(closes, it, p.reactionDay) }
                val before = base?.let { MoveCalculator.changeBefore(closes, it, p.reactionDay) }
                changed = true
                p.copy(actualPct = actual, priceAtGuess = base, sinceGuessPct = since, beforeReportPct = before)
            } catch (ex: Exception) {
                warnings += "Could not score ${p.symbol}: ${ex.message}"
                p
            }
        }
        if (changed) {
            // Keep guesses saved in the meantime; replace only the ones scored here.
            val byKey = updated.associateBy { it.key }
            store.predictions = store.predictions.map { byKey[it.key] ?: it }
        }
    }

    /** A year of daily closes for the price chart in the AI record. */
    suspend fun chartPrices(symbol: String): List<DailyClose> = withContext(Dispatchers.IO) { pricesFor(symbol, years = 1) }

    /** Daily closes: Nasdaq for US stocks, Yahoo for European ones. */
    private fun pricesFor(symbol: String, years: Long): List<DailyClose> {
        val exchange = Exchange.of(symbol)
        if (!exchange.isUs) return YahooApi.dailyCloses(symbol, "${years}y")
        val closes = NasdaqApi.dailyCloses(symbol, years)
        // Nasdaq sometimes lags behind (a missing half day): fill the last days from Yahoo.
        val now = ZonedDateTime.now(NEW_YORK)
        val lastComplete = if (now.toLocalDateTime().isBefore(exchange.closeNy(now.toLocalDate()))) now.toLocalDate().minusDays(1)
        else now.toLocalDate()
        val last = closes.maxOfOrNull { it.date } ?: return closes
        if (!last.isBefore(previousWeekday(lastComplete))) return closes
        val recent = runCatching { YahooApi.dailyCloses(symbol, "5d") }.getOrDefault(emptyList())
        return MoveCalculator.fillMissingDays(closes, recent, lastComplete)
    }

    /** [day] itself if it is a weekday, else the Friday before. */
    private fun previousWeekday(day: LocalDate): LocalDate {
        var d = day
        while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.minusDays(1)
        return d
    }

    private fun recentCloses(symbol: String): List<DailyClose> = try {
        pricesFor(symbol, years = 1)
    } catch (ex: Exception) {
        android.util.Log.w("EventRadar", "Prices for $symbol failed", ex)
        emptyList()
    }

    /** The reaction day's move, once that day has closed (null before). */
    private fun reactionFor(e: EarningsEvent, closes: List<DailyClose>): Double? {
        val closed = ZonedDateTime.now(NEW_YORK).isAfter(e.exchange.closeNy(e.reactionDay).plusMinutes(30).atZone(NEW_YORK))
        return if (closed) MoveCalculator.changeOn(closes, e.reactionDay) else null
    }

    /** The rally (or slide) into the report, using the live price while the market is open. */
    private fun runUpFor(e: EarningsEvent, closes: List<DailyClose>): RunUp? {
        // Europe: Yahoo's daily data already includes today's price while the market is open.
        if (!e.exchange.isUs) return MoveCalculator.runUp(e, closes, null)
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
        // European exchanges have no after-hours / pre-market session in Nasdaq's data.
        if (!e.exchange.isUs) return null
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
            val us = Exchange.of(symbol).isUs
            val reports = if (us) NasdaqApi.pastReportDates(symbol)
            else (YahooApi.pastReportDates(symbol) + store.reportDates(symbol)).distinct()
            // US: Nasdaq first (reliable); Yahoo only as a fallback because it often answers 429.
            val closes = (if (us) runCatching { NasdaqApi.dailyCloses(symbol) }.getOrNull() else null)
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
