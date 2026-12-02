package com.eventradar.data

import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class DailyClose(val date: LocalDate, val close: Double)

/**
 * Free, key-less Yahoo Finance data: daily prices for any stock, and for European stocks (which
 * Nasdaq doesn't cover) the home listing, the next report date and past report dates.
 */
object YahooApi {
    fun dailyCloses(symbol: String, range: String = "2y"): List<DailyClose> {
        // US class shares: BRK.B -> BRK-B. European symbols keep their exchange suffix (RHM.DE).
        val yahooSymbol = if (Exchange.of(symbol).isUs) symbol.replace('.', '-') else symbol
        val path = "/v8/finance/chart/$yahooSymbol?range=$range&interval=1d"
        // Yahoo has two equivalent hosts; fall back to the second if the first is unreachable.
        val body = try {
            Http.get("https://query1.finance.yahoo.com$path")
        } catch (e: java.io.IOException) {
            Http.get("https://query2.finance.yahoo.com$path")
        }
        val root = JSONObject(body)
        val result = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)
            ?: return emptyList()
        val zone = runCatching {
            ZoneId.of(result.optJSONObject("meta")?.optString("exchangeTimezoneName"))
        }.getOrDefault(ZoneId.of("America/New_York"))
        val timestamps = result.optJSONArray("timestamp") ?: return emptyList()
        val closes = result.optJSONObject("indicators")
            ?.optJSONArray("quote")?.optJSONObject(0)
            ?.optJSONArray("close") ?: return emptyList()

        return (0 until minOf(timestamps.length(), closes.length())).mapNotNull { i ->
            if (closes.isNull(i)) return@mapNotNull null
            val close = closes.optDouble(i)
            if (close.isNaN() || close <= 0) return@mapNotNull null
            val date = Instant.ofEpochSecond(timestamps.optLong(i)).atZone(zone).toLocalDate()
            DailyClose(date, close)
        }
    }

    /**
     * Daily closes for many stocks at once (Yahoo "spark", no session needed), keyed by the app's
     * symbols. The last value is today's latest price while the market is open.
     */
    fun spark(symbols: List<String>, range: String = "3mo"): Map<String, List<DailyClose>> {
        val result = mutableMapOf<String, List<DailyClose>>()
        symbols.distinct().chunked(20).forEach { chunk ->
            val yahoo = chunk.associateBy { if (Exchange.of(it).isUs) it.replace('.', '-') else it }
            val url = "https://query1.finance.yahoo.com/v7/finance/spark?interval=1d&range=$range&symbols=" +
                URLEncoder.encode(yahoo.keys.joinToString(","), "UTF-8")
            val arr = JSONObject(Http.get(url)).optJSONObject("spark")?.optJSONArray("result") ?: return@forEach
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val symbol = yahoo[r.optString("symbol")] ?: continue
                val data = r.optJSONArray("response")?.optJSONObject(0) ?: continue
                result[symbol] = closesFrom(data)
            }
        }
        return result
    }

    /** Closes from one Yahoo chart result (meta + timestamp + indicators). */
    private fun closesFrom(result: JSONObject): List<DailyClose> {
        val zone = runCatching {
            ZoneId.of(result.optJSONObject("meta")?.optString("exchangeTimezoneName"))
        }.getOrDefault(ZoneId.of("America/New_York"))
        val timestamps = result.optJSONArray("timestamp") ?: return emptyList()
        val closes = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)
            ?.optJSONArray("close") ?: return emptyList()
        return (0 until minOf(timestamps.length(), closes.length())).mapNotNull { i ->
            if (closes.isNull(i)) return@mapNotNull null
            val close = closes.optDouble(i)
            if (close.isNaN() || close <= 0) return@mapNotNull null
            DailyClose(Instant.ofEpochSecond(timestamps.optLong(i)).atZone(zone).toLocalDate(), close)
        }.distinctBy { it.date }
    }

    // ------------------------------------------------------------------ European stocks

    /**
     * The Yahoo symbol of a company on its home exchange, e.g. "RHM.DE" for Rheinmetall, found by
     * name. The ISIN's country picks the exchange, so a German company never maps to a London
     * listing or an American OTC copy.
     */
    fun homeListing(name: String, isin: String): String? {
        val home = Exchange.home(isin)
        for (query in listOf(name, shortName(name)).distinct().filter { it.isNotBlank() }) {
            val url = "https://query1.finance.yahoo.com/v1/finance/search?quotesCount=10&newsCount=0&q=" +
                URLEncoder.encode(query, "UTF-8")
            pickListing(Http.get(url), home)?.let { return it }
        }
        return null
    }

    private val legalSuffix = Regex(
        "(,?\\s+(AG|SE|SA|S\\.A\\.|plc|PLC|N\\.V\\.|NV|AB|ASA|A/S|Oyj|SpA|S\\.p\\.A\\.|Ltd\\.?|Holdings?|Group|ser\\.? ?[AB]))+$",
        RegexOption.IGNORE_CASE,
    )

    /** "Rolls-Royce Holdings plc" -> "Rolls-Royce" */
    fun shortName(name: String): String = name.replace(legalSuffix, "").trim()

    /** From Yahoo search results: the first European share listing, on the [home] exchange if known. */
    fun pickListing(json: String, home: Exchange?): String? {
        val quotes = JSONObject(json).optJSONArray("quotes") ?: return null
        val listings = (0 until quotes.length()).mapNotNull { quotes.optJSONObject(it) }
            .filter { it.optString("quoteType") == "EQUITY" }
            .mapNotNull { q ->
                val ex = Exchange.byYahooCode(q.optString("exchange")) ?: return@mapNotNull null
                val symbol = q.optString("symbol")
                if (!ex.isUs && symbol.endsWith(ex.suffix!!)) symbol to ex else null
            }
        return if (home != null) listings.firstOrNull { it.second == home }?.first else listings.firstOrNull()?.first
    }

    /** The next (or the latest, until Yahoo moves on) confirmed report of a European stock. */
    fun nextReport(symbol: String, name: String): EarningsEvent? =
        parseNextReport(quoteSummary(symbol, "calendarEvents,price"), symbol, name)

    /** Dates of the last (up to 4) reports, in the exchange's own time zone. */
    fun pastReportDates(symbol: String): List<LocalDate> =
        parseReportDates(quoteSummary(symbol, "earnings"), Exchange.of(symbol))

    fun parseNextReport(json: String, symbol: String, name: String): EarningsEvent? {
        val result = summaryResult(json) ?: return null
        val earnings = result.optJSONObject("calendarEvents")?.optJSONObject("earnings") ?: return null
        // Estimated dates still move, and a guess scored on the wrong day would be worthless.
        if (earnings.optBoolean("isEarningsDateEstimate", true)) return null
        val raw = earnings.optJSONArray("earningsDate")?.optJSONObject(0)?.optLong("raw", 0L) ?: 0L
        if (raw <= 0L) return null
        val exchange = Exchange.of(symbol)
        val at = Instant.ofEpochSecond(raw).atZone(exchange.zone).toLocalDateTime()
        val price = result.optJSONObject("price")
        val currency = price?.optString("currency")?.ifBlank { null } ?: exchange.currency
        val eps = earnings.optJSONObject("earningsAverage")?.optDouble("raw")
            ?.takeIf { !it.isNaN() }?.let { "%.2f".format(it) }
        val cap = price?.optJSONObject("marketCap")?.optLong("raw", 0L)
            ?.takeIf { it > 0 }?.let { "%,d %s".format(it, currency) }
        return EarningsEvent(symbol, name, at.toLocalDate(), timingAt(at.toLocalTime(), exchange), eps, cap)
    }

    /**
     * Release time -> timing. European companies mostly publish at ~07:00, before the open.
     * Yahoo fills unknown European times with a placeholder (17:30 Berlin, the close), so only a
     * time before the open is trusted. UNKNOWN reacts on the report day, which is right for
     * the usual morning release.
     */
    fun timingAt(time: LocalTime, exchange: Exchange): Timing = when {
        time != LocalTime.MIDNIGHT && time.isBefore(exchange.open) -> Timing.BEFORE_OPEN
        else -> Timing.UNKNOWN
    }

    fun parseReportDates(json: String, exchange: Exchange): List<LocalDate> {
        val quarters = summaryResult(json)?.optJSONObject("earnings")
            ?.optJSONObject("earningsChart")?.optJSONArray("quarterly") ?: return emptyList()
        return (0 until quarters.length()).mapNotNull { i ->
            val raw = quarters.optJSONObject(i)?.optJSONObject("reportedDate")?.optLong("raw", 0L) ?: 0L
            if (raw <= 0L) null else Instant.ofEpochSecond(raw).atZone(exchange.zone).toLocalDate()
        }.distinct().sortedDescending()
    }

    private fun summaryResult(json: String): JSONObject? =
        JSONObject(json).optJSONObject("quoteSummary")?.optJSONArray("result")?.optJSONObject(0)

    /** Yahoo's "crumb": a token tied to the session cookie, required by quoteSummary. */
    @Volatile
    private var crumb: String? = null

    private fun crumb(): String = crumb ?: synchronized(this) {
        crumb ?: run {
            // fc.yahoo.com answers 404 but sets the session cookie.
            try {
                Http.get("https://fc.yahoo.com")
            } catch (e: HttpException) {
                // expected
            }
            val c = Http.get("https://query2.finance.yahoo.com/v1/test/getcrumb", mapOf("Accept" to "text/plain")).trim()
            if (c.isEmpty() || c.contains('<') || c.contains(' ')) throw IOException("Yahoo gave no session token")
            crumb = c
            c
        }
    }

    private fun quoteSummary(symbol: String, modules: String): String {
        fun url() = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/$symbol?modules=$modules&crumb=" +
            URLEncoder.encode(crumb(), "UTF-8")
        return try {
            Http.get(url())
        } catch (e: HttpException) {
            if (e.code != 401 && e.code != 403) throw e
            crumb = null // the session expired: start a new one
            Http.get(url())
        }
    }
}
