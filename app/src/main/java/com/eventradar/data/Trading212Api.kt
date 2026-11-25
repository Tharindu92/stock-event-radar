package com.eventradar.data

import org.json.JSONArray
import java.util.Base64

/**
 * A Trading 212 position. [symbol] is the ticker used for the earnings calendar: a US ticker
 * ("NVDA"), a European home listing ("RHM.DE"), or null when unknown (e.g. funds).
 */
data class Holding(
    val t212Ticker: String,
    val symbol: String?,
    val name: String,
    val isin: String = "",
    /** Trading 212's current price in the instrument's currency (USD for "_US_EQ"). Not saved. */
    val currentPrice: Double? = null,
) {
    /** ETFs and other funds (Irish/Luxembourg ISINs or fund names) never report earnings. */
    val isFund: Boolean
        get() = isin.startsWith("IE") || isin.startsWith("LU") ||
            FUND_WORDS.any { name.contains(it, ignoreCase = true) }

    /** A US company bought on a European exchange (e.g. Xetra), resolvable via its ISIN. */
    val isUsCompany: Boolean get() = isin.startsWith("US")

    private companion object {
        val FUND_WORDS = listOf("iShares", "Vanguard", "Xtrackers", "SPDR", "Amundi", "Invesco", "WisdomTree", "ETF", "UCITS")
    }
}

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
            val position = array.optJSONObject(i) ?: return@mapNotNull null
            val instrument = position.optJSONObject("instrument") ?: return@mapNotNull null
            val ticker = instrument.optString("ticker")
            Holding(
                t212Ticker = ticker,
                symbol = usSymbolFromT212(ticker),
                name = instrument.optString("name", ticker),
                isin = instrument.optString("isin"),
                currentPrice = position.optDouble("currentPrice").takeIf { !it.isNaN() && it > 0 },
            )
        }
    }

    companion object {
        /** "AAPL_US_EQ" -> "AAPL". Other listings (e.g. "NTHd_EQ" on Xetra) return null. */
        fun usSymbolFromT212(ticker: String): String? =
            ticker.takeIf { it.endsWith("_US_EQ") }?.removeSuffix("_US_EQ")?.uppercase()
    }
}
