package com.eventradar.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Where a stock trades. US stocks use plain tickers ("NVDA") and Nasdaq data. European stocks
 * use Yahoo symbols with the exchange as suffix ("RHM.DE" = Rheinmetall on Xetra), Yahoo data
 * and their own trading hours.
 *
 * The app's internal clock is US Eastern time, so [toNy] converts an exchange's local time.
 */
enum class Exchange(
    val suffix: String?,
    /** Exchange code in Yahoo's search results. */
    val yahooCode: String?,
    zoneId: String,
    val open: LocalTime,
    val close: LocalTime,
    val label: String,
    /** Currency of the prices (London quotes in pence). */
    val currency: String,
) {
    US(null, null, "America/New_York", t(9, 30), t(16, 0), "US", "USD"),
    XETRA(".DE", "GER", "Europe/Berlin", t(9, 0), t(17, 30), "Xetra", "EUR"),
    PARIS(".PA", "PAR", "Europe/Paris", t(9, 0), t(17, 30), "Euronext Paris", "EUR"),
    AMSTERDAM(".AS", "AMS", "Europe/Amsterdam", t(9, 0), t(17, 30), "Euronext Amsterdam", "EUR"),
    BRUSSELS(".BR", "BRU", "Europe/Brussels", t(9, 0), t(17, 30), "Euronext Brussels", "EUR"),
    MILAN(".MI", "MIL", "Europe/Rome", t(9, 0), t(17, 30), "Milan", "EUR"),
    MADRID(".MC", "MCE", "Europe/Madrid", t(9, 0), t(17, 30), "Madrid", "EUR"),
    LONDON(".L", "LSE", "Europe/London", t(8, 0), t(16, 30), "London", "GBp"),
    STOCKHOLM(".ST", "STO", "Europe/Stockholm", t(9, 0), t(17, 30), "Stockholm", "SEK"),
    COPENHAGEN(".CO", "CPH", "Europe/Copenhagen", t(9, 0), t(17, 0), "Copenhagen", "DKK"),
    HELSINKI(".HE", "HEL", "Europe/Helsinki", t(10, 0), t(18, 30), "Helsinki", "EUR"),
    OSLO(".OL", "OSL", "Europe/Oslo", t(9, 0), t(16, 20), "Oslo", "NOK"),
    ZURICH(".SW", "EBS", "Europe/Zurich", t(9, 0), t(17, 30), "SIX Swiss", "CHF"),
    VIENNA(".VI", "VIE", "Europe/Vienna", t(9, 0), t(17, 30), "Vienna", "EUR"),
    PRAGUE(".PR", "PRA", "Europe/Prague", t(9, 0), t(16, 25), "Prague", "CZK");

    val zone: ZoneId = ZoneId.of(zoneId)
    val isUs get() = this == US

    /** [time] on [day] at this exchange, as US Eastern time. */
    fun toNy(day: LocalDate, time: LocalTime): LocalDateTime =
        day.atTime(time).atZone(zone).withZoneSameInstant(NEW_YORK).toLocalDateTime()

    fun openNy(day: LocalDate) = toNy(day, open)
    fun closeNy(day: LocalDate) = toNy(day, close)

    /** "$12.34" for US stocks, "739.10 EUR" for European ones. */
    fun price(value: Double): String = if (isUs) "\$%.2f".format(value) else "%.2f %s".format(value, currency)

    companion object {
        private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

        fun of(symbol: String): Exchange =
            entries.firstOrNull { it.suffix != null && symbol.endsWith(it.suffix) } ?: US

        fun byYahooCode(code: String): Exchange? = entries.firstOrNull { it.yahooCode == code }

        /** A company's main exchange, from the country in its ISIN ("DE…" -> Xetra). */
        fun home(isin: String): Exchange? = when (isin.take(2)) {
            "DE" -> XETRA
            "FR" -> PARIS
            "NL" -> AMSTERDAM
            "BE" -> BRUSSELS
            "IT" -> MILAN
            "ES" -> MADRID
            "GB" -> LONDON
            "SE" -> STOCKHOLM
            "DK" -> COPENHAGEN
            "FI" -> HELSINKI
            "NO" -> OSLO
            "CH" -> ZURICH
            "AT" -> VIENNA
            "CZ" -> PRAGUE
            else -> null
        }
    }
}

private fun t(hour: Int, minute: Int): LocalTime = LocalTime.of(hour, minute)
