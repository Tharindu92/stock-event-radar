package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BaseRatesTest {
    @Test
    fun picksTheRightRunUpBucket() {
        assertEquals(49.0, BaseRates.afterRunUp(20.5).first, 0.0)   // DELL's +20.5% week
        assertEquals(49.0, BaseRates.afterRunUp(10.0).first, 0.0)
        assertEquals(51.4, BaseRates.afterRunUp(9.9).first, 0.0)
        assertEquals(52.5, BaseRates.afterRunUp(0.0).first, 0.0)
        assertEquals(53.4, BaseRates.afterRunUp(-7.0).first, 0.0)
        assertEquals(54.8, BaseRates.afterRunUp(-12.0).first, 0.0)
    }

    @Test
    fun promptMentionsThisStocksRunUp() {
        val r = RunUp(20.5, LocalDate.parse("2026-11-16"), 334.91, LocalDateTime.parse("2026-11-23T16:00"), live = false)
        val text = BaseRates.promptText(r)
        assertTrue(text, text.contains("For this stock's run-up (+20.5%): 49.0% up in 2,535 similar reports."))
        assertTrue(BaseRates.promptText(null).contains("52.3% of reaction days closed up"))
        assertTrue(BaseRates.promptText(null).contains("53.6% up, average move ±6.6%"))
    }
}
