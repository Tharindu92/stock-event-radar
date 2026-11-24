package com.eventradar.data

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
