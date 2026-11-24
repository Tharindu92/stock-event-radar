package com.eventradar.data

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** An extended-hours price. [overnight] = from Trading 212's overnight session (Nasdaq has none). */
data class ExtendedQuote(
    val price: Double,
    val preMarket: Boolean,
    val asOf: java.time.LocalDateTime,
    val overnight: Boolean = false,
)

/** Last trade during the regular session (US Eastern time). */
data class LiveQuote(val price: Double, val asOf: java.time.LocalDateTime)

/** Free, key-less Nasdaq endpoints for the US earnings calendar and past report dates. */
object NasdaqApi {
    private val reportedFormat = DateTimeFormatter.ofPattern("M/d/yyyy")

    /** Every company reporting earnings on [date] (US listings). */
    fun earningsOn(date: LocalDate): List<EarningsEvent> {
        val root = JSONObject(Http.get("https://api.nasdaq.com/api/calendar/earnings?date=$date"))
        val rows = root.optJSONObject("data")?.optJSONArray("rows") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val symbol = row.optString("symbol").trim().uppercase()
            if (symbol.isEmpty()) return@mapNotNull null
            EarningsEvent(
                symbol = symbol,
                name = row.optString("name"),
                date = date,
                timing = Timing.fromNasdaq(row.optString("time")),
                epsForecast = row.optString("epsForecast").takeIf { it.isNotBlank() },
                marketCap = row.optString("marketCap").takeIf { it.isNotBlank() && it != "N/A" },
            )
        }
    }

    /** Daily closing prices for [symbol] over the last [years] years, oldest first. */
    fun dailyCloses(symbol: String, years: Long = 2): List<DailyClose> {
        val to = LocalDate.now()
        val from = to.minusYears(years)
        val root = JSONObject(
            Http.get(
                "https://api.nasdaq.com/api/quote/$symbol/historical" +
                    "?assetclass=stocks&fromdate=$from&todate=$to&limit=9999"
            )
        )
        val rows = root.optJSONObject("data")?.optJSONObject("tradesTable")?.optJSONArray("rows")
            ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(row.optString("date"), reportedFormat) }.getOrNull()
            val close = row.optString("close").replace("$", "").replace(",", "").toDoubleOrNull()
            if (date == null || close == null || close <= 0) null else DailyClose(date, close)
        }.sortedBy { it.date }
    }

    /** Last after-hours ([preMarket] = false) or pre-market trade for [symbol], or null if none. */
    fun extendedQuote(symbol: String, preMarket: Boolean): ExtendedQuote? {
        val type = if (preMarket) "pre" else "post"
        return parseExtended(
            Http.get("https://api.nasdaq.com/api/quote/$symbol/extended-trading?markettype=$type&assetclass=stocks"),
            preMarket,
        )
    }

    private val updatedRegex = Regex("([A-Z][a-z]{2} \\d{1,2}, \\d{4}) (\\d{1,2}:\\d{2} [AP]M)")
    private val updatedDate = DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.ENGLISH)
    private val updatedTime = DateTimeFormatter.ofPattern("hh:mm a", java.util.Locale.ENGLISH)

    /**
     * Uses only the trade price and time. Nasdaq's own "+x%" is ignored because its
     * reference close can be days old.
     */
    fun parseExtended(json: String, preMarket: Boolean): ExtendedQuote? {
        val data = JSONObject(json).optJSONObject("data") ?: return null
        val consolidated = data.optJSONObject("infoTable")?.optJSONArray("rows")
            ?.optJSONObject(0)?.optString("consolidated") ?: return null
        val price = consolidated.trim().substringBefore(" ").replace("$", "").replace(",", "")
            .toDoubleOrNull() ?: return null
        val updated = data.optJSONArray("lastUpdateInfo")?.optString(0)
            ?.let { updatedRegex.find(it) } ?: return null
        val day = LocalDate.parse(updated.groupValues[1], updatedDate)
        val lastTrade = data.optJSONObject("tradeDetailTable")?.optJSONArray("rows")
            ?.optJSONObject(0)?.optString("time")
            ?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
        val time = lastTrade ?: java.time.LocalTime.parse(updated.groupValues[2].padStart(8, '0'), updatedTime)
        return ExtendedQuote(price, preMarket, day.atTime(time))
    }

    /** Live price during regular trading hours, or null when the market is closed. */
    fun liveQuote(symbol: String): LiveQuote? =
        parseLive(Http.get("https://api.nasdaq.com/api/quote/$symbol/info?assetclass=stocks"))

    /** Outside the regular session Nasdaq's "last sale" is an extended-hours price, so it is ignored. */
    fun parseLive(json: String): LiveQuote? {
        val data = JSONObject(json).optJSONObject("data") ?: return null
        if (!data.optString("marketStatus").equals("Open", ignoreCase = true)) return null
        val primary = data.optJSONObject("primaryData") ?: return null
        val price = primary.optString("lastSalePrice").replace("$", "").replace(",", "").toDoubleOrNull()
            ?: return null
        val stamp = updatedRegex.find(primary.optString("lastTradeTimestamp")) ?: return null
        val day = LocalDate.parse(stamp.groupValues[1], updatedDate)
        val time = java.time.LocalTime.parse(stamp.groupValues[2].padStart(8, '0'), updatedTime)
        return LiveQuote(price, day.atTime(time))
    }

    /** Dates of the last (up to 4) earnings reports for [symbol]. */
    fun pastReportDates(symbol: String): List<LocalDate> {
        val root = JSONObject(Http.get("https://api.nasdaq.com/api/company/$symbol/earnings-surprise"))
        val rows = root.optJSONObject("data")
            ?.optJSONObject("earningsSurpriseTable")
            ?.optJSONArray("rows") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val raw = rows.optJSONObject(i)?.optString("dateReported") ?: return@mapNotNull null
            runCatching { LocalDate.parse(raw, reportedFormat) }.getOrNull()
        }
    }
}
