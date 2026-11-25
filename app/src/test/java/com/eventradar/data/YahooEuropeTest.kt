package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Trimmed real Yahoo answers (Nov 2026). */
class YahooEuropeTest {
    private val search = """
        {"quotes":[
          {"symbol":"RYCEY","exchange":"OID","quoteType":"EQUITY"},
          {"symbol":"RR.L","exchange":"LSE","quoteType":"EQUITY"},
          {"symbol":"RHM.F","exchange":"FRA","quoteType":"EQUITY"}
        ]}
    """

    @Test
    fun picksTheHomeListing() {
        assertEquals("RR.L", YahooApi.pickListing(search, Exchange.LONDON))
        assertNull(YahooApi.pickListing(search, Exchange.XETRA)) // never the wrong company's exchange
        assertEquals("RR.L", YahooApi.pickListing(search, null))
        assertEquals("Rolls-Royce", YahooApi.shortName("Rolls-Royce Holdings plc"))
        assertEquals("Rheinmetall", YahooApi.shortName("Rheinmetall AG"))
    }

    @Test
    fun parsesTheNextReport() {
        val json = """
            {"quoteSummary":{"result":[{
              "calendarEvents":{"earnings":{
                "earningsDate":[{"raw":1793896200,"fmt":"2026-11-05"}],
                "isEarningsDateEstimate":false,
                "earningsAverage":{"raw":16.14259,"fmt":"16.14"}}},
              "price":{"currency":"EUR","marketCap":{"raw":33800000000}}
            }]}}
        """
        val e = YahooApi.parseNextReport(json, "RHM.DE", "Rheinmetall")!!
        // 16:30 UTC = 17:30 Berlin: Yahoo's placeholder time, so the time counts as unknown
        assertEquals(LocalDate.parse("2026-11-05"), e.date)
        assertEquals(Timing.UNKNOWN, e.timing)
        assertEquals(LocalDate.parse("2026-11-05"), e.reactionDay)
        assertEquals("16.14", e.epsForecast)
        assertEquals("33,800,000,000 EUR", e.marketCap)

        // estimated dates are skipped
        assertNull(YahooApi.parseNextReport(json.replace("\"isEarningsDateEstimate\":false", "\"isEarningsDateEstimate\":true"), "RHM.DE", "Rheinmetall"))
    }

    @Test
    fun timingFromTheReleaseTime() {
        assertEquals(Timing.BEFORE_OPEN, YahooApi.timingAt(LocalTime.of(7, 0), Exchange.XETRA))
        assertEquals(Timing.UNKNOWN, YahooApi.timingAt(LocalTime.of(17, 30), Exchange.XETRA)) // placeholder
        assertEquals(Timing.UNKNOWN, YahooApi.timingAt(LocalTime.of(12, 0), Exchange.XETRA))
        assertEquals(Timing.UNKNOWN, YahooApi.timingAt(LocalTime.MIDNIGHT, Exchange.LONDON))
    }

    @Test
    fun parsesPastReportDatesInTheExchangeZone() {
        val json = """
            {"quoteSummary":{"result":[{"earnings":{"earningsChart":{"quarterly":[
              {"date":"2Q2026","reportedDate":{"raw":1785967200,"fmt":"2026-08-05"}},
              {"date":"3Q2026","reportedDate":{"raw":1793833200,"fmt":"2026-11-04"}}
            ]}}}]}}
        """
        // 1793833200 = 4 Nov 23:00 UTC = 5 Nov 00:00 Berlin
        assertEquals(
            listOf(LocalDate.parse("2026-11-05"), LocalDate.parse("2026-08-06")),
            YahooApi.parseReportDates(json, Exchange.XETRA),
        )
    }
}
