package com.eventradar.data

import org.json.JSONArray
import java.util.Base64

data class Holding(val t212Ticker: String, val symbol: String?, val name: String)

/**
 * Read-only access to the Trading 212 public API (Invest / Stocks ISA accounts).
 * The key only needs the "portfolio" scope. Never give it order permissions.
 */
class Trading212Api(
    private val apiKey: String,
    private val apiSecret: String,
    private val practice: Boolean,
) {
    private val baseUrl =
        if (practice) "https://demo.trading212.com" else "https://live.trading212.com"

    private fun authHeader(): String =
        if (apiSecret.isBlank()) {
            apiKey // legacy single-key header
        } else {
            "Basic " + Base64.getEncoder().encodeToString("$apiKey:$apiSecret".toByteArray())
        }

    fun positions(): List<Holding> {
        val body = Http.get("$baseUrl/api/v0/equity/positions", mapOf("Authorization" to authHeader()))
        val array = JSONArray(body)
        return (0 until array.length()).mapNotNull { i ->
            val instrument = array.optJSONObject(i)?.optJSONObject("instrument") ?: return@mapNotNull null
            val ticker = instrument.optString("ticker")
            Holding(
                t212Ticker = ticker,
                symbol = usSymbolFromT212(ticker),
                name = instrument.optString("name", ticker),
            )
        }
    }

    companion object {
        /**
         * "AAPL_US_EQ" -> "AAPL". Non-US listings (e.g. "VODl_EQ") return null for now,
         * because the free earnings calendar only covers US listings.
         */
        fun usSymbolFromT212(ticker: String): String? =
            ticker.takeIf { it.endsWith("_US_EQ") }?.removeSuffix("_US_EQ")?.uppercase()
    }
}
