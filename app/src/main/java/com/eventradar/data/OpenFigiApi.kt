package com.eventradar.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Maps ISINs to US tickers with OpenFIGI (free, no key: max 10 ISINs per request, 25 requests/min).
 * Used for US companies bought on a European exchange, e.g. Northrop Grumman on Xetra ("NTHd_EQ").
 */
object OpenFigiApi {
    /** Returns isin -> US ticker; ISINs with no US listing are mapped to null. */
    fun usTickers(isins: List<String>): Map<String, String?> {
        val result = mutableMapOf<String, String?>()
        isins.distinct().chunked(10).forEach { chunk ->
            val jobs = JSONArray()
            chunk.forEach { jobs.put(JSONObject().put("idType", "ID_ISIN").put("idValue", it).put("exchCode", "US")) }
            val response = JSONArray(Http.postJson("https://api.openfigi.com/v3/mapping", jobs.toString()))
            chunk.forEachIndexed { i, isin ->
                val ticker = response.optJSONObject(i)?.optJSONArray("data")?.optJSONObject(0)?.optString("ticker")
                // OpenFIGI uses "BRK/B"; Nasdaq uses "BRK.B".
                result[isin] = ticker?.takeIf { it.isNotBlank() }?.replace('/', '.')
            }
        }
        return result
    }
}
