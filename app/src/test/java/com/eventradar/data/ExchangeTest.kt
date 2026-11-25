package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ExchangeTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val thu = LocalDate.parse("2026-11-05")

    @Test
    fun recognisesTheExchangeFromTheSymbol() {
        assertEquals(Exchange.XETRA, Exchange.of("RHM.DE"))
        assertEquals(Exchange.LONDON, Exchange.of("BA.L"))
        assertEquals(Exchange.STOCKHOLM, Exchange.of("SAAB-B.ST"))
        assertEquals(Exchange.US, Exchange.of("NVDA"))
        assertEquals(Exchange.US, Exchange.of("BRK.B"))
        assertEquals(Exchange.AMSTERDAM, Exchange.home("NL0010273215"))
        assertNull(Exchange.home("US0378331005"))
        assertEquals(Exchange.PARIS, Exchange.byYahooCode("PAR"))
    }

    @Test
    fun europeanTimesInNewYorkAndPhoneTime() {
        // Xetra closes 17:30 Berlin = 11:30 New York
        assertEquals(LocalDateTime.parse("2026-11-05T11:30"), Exchange.XETRA.closeNy(thu))
        assertEquals("before Thu 09:00", MarketTime.releaseText(thu, Timing.BEFORE_OPEN, berlin, Exchange.XETRA))
        assertEquals("Thu 09:00–17:30", MarketTime.sessionText(thu, berlin, Exchange.XETRA))
        assertEquals("Thu 18:00", MarketTime.scoredText(thu, berlin, Exchange.LONDON)) // 17:00 London = 18:00 Berlin
    }

    @Test
    fun guessDeadlinesFollowTheExchange() {
        // Before-open in Europe: midnight Berlin = 18:00 the evening before in New York
        assertEquals(LocalDateTime.parse("2026-11-04T18:00"), guessDeadlineNy(thu, Timing.BEFORE_OPEN, Exchange.XETRA))
        // After the close in London: 16:30 London = 11:30 New York
        assertEquals(LocalDateTime.parse("2026-11-05T11:30"), guessDeadlineNy(thu, Timing.AFTER_CLOSE, Exchange.LONDON))
        // US unchanged
        assertEquals(LocalDateTime.parse("2026-11-05T16:00"), guessDeadlineNy(thu, Timing.AFTER_CLOSE))
        assertEquals(LocalDateTime.parse("2026-11-05T00:00"), guessDeadlineNy(thu, Timing.BEFORE_OPEN))
        assertEquals(LocalDateTime.parse("2026-11-05T09:00"), publishTimeNy(thu, Timing.BEFORE_OPEN))
    }

    @Test
    fun pricesInTheirCurrency() {
        assertEquals("\$12.30", Exchange.US.price(12.3))
        assertEquals("739.10 EUR", Exchange.XETRA.price(739.1))
    }
}
