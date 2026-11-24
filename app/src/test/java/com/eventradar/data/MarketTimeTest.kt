package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class MarketTimeTest {
    private val colombo = ZoneId.of("Asia/Colombo")   // UTC+5:30, the phone's current zone
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tue = LocalDate.parse("2026-11-24")

    @Test
    fun afterHoursTradeInPhoneTime() {
        // SYM's last after-hours trade: Mon 19:59 New York
        assertEquals("Tue 06:29", MarketTime.local(LocalDateTime.parse("2026-11-23T19:59"), colombo))
        assertEquals("Tue 01:59", MarketTime.local(LocalDateTime.parse("2026-11-23T19:59"), berlin))
    }

    @Test
    fun releaseAndSessionTimes() {
        // DELL reports Tue after the close: Wed 02:30 in Colombo, Tue 22:00 in Berlin
        assertEquals("~Wed 02:30", MarketTime.releaseText(tue, Timing.AFTER_CLOSE, colombo))
        assertEquals("~Tue 22:00", MarketTime.releaseText(tue, Timing.AFTER_CLOSE, berlin))
        assertEquals("before Tue 20:00", MarketTime.releaseText(tue, Timing.BEFORE_OPEN, colombo))
        assertEquals(null, MarketTime.releaseText(tue, Timing.UNKNOWN, colombo))
        // Regular session crosses midnight in Colombo, not in Berlin
        assertEquals("Tue 20:00 – Wed 02:30", MarketTime.sessionText(tue, colombo))
        assertEquals("Tue 15:30–22:00", MarketTime.sessionText(tue, berlin))
        assertEquals("Wed 03:00", MarketTime.scoredText(tue, colombo))
    }

    @Test
    fun followsDaylightSaving() {
        // 1 July: New York is UTC-4, Berlin UTC+2 → 6 hours apart (not 6 in winter by luck: both shift)
        assertEquals("Wed 15:30–22:00", MarketTime.sessionText(LocalDate.parse("2026-07-01"), berlin))
        // 10 March 2026: US already on summer time, Europe not yet → only 5 hours apart
        assertEquals("Tue 14:30–21:00", MarketTime.sessionText(LocalDate.parse("2026-03-10"), berlin))
    }
}
