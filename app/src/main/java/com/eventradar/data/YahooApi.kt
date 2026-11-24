package com.eventradar.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class DailyClose(val date: LocalDate, val close: Double)

/** Free, key-less daily price history from Yahoo Finance's chart endpoint. */
object YahooApi {
    fun dailyCloses(symbol: String, range: String = "2y"): List<DailyClose> {
        val yahooSymbol = symbol.replace('.', '-') // BRK.B -> BRK-B
        val root = JSONObject(
            Http.get("https://query1.finance.yahoo.com/v8/finance/chart/$yahooSymbol?range=$range&interval=1d")
        )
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
}
