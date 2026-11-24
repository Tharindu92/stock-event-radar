package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PredictionTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun parsesGoogleNewsRss() {
        val xml = """
            <rss><channel>
            <item><title>Dell Stock Rallies 20% Ahead of Earnings &amp; More - Benzinga</title>
              <pubDate>Mon, 23 Nov 2026 16:51:17 GMT</pubDate></item>
            <item><title>Older Dell headline</title><pubDate>Fri, 20 Nov 2026 10:00:00 GMT</pubDate></item>
            <item><title>Older Dell headline</title><pubDate>Fri, 20 Nov 2026 10:00:00 GMT</pubDate></item>
            </channel></rss>
        """.trimIndent()
        val h = NewsApi.parse(xml)
        assertEquals(2, h.size) // duplicate removed
        assertEquals("Dell Stock Rallies 20% Ahead of Earnings & More - Benzinga", h[0].title)
        assertEquals(23, h[0].published!!.dayOfMonth)
    }

    @Test
    fun changeOnReactionDay() {
        val closes = listOf(
            DailyClose(d("2026-11-24"), 100.0),
            DailyClose(d("2026-11-25"), 90.0),
        )
        assertEquals(-10.0, MoveCalculator.changeOn(closes, d("2026-11-25"))!!, 0.001)
        assertNull(MoveCalculator.changeOn(closes, d("2026-11-26"))) // not traded yet
        assertNull(MoveCalculator.changeOn(closes, d("2026-11-24"))) // no previous close
    }

    @Test
    fun scoringUsesDirection() {
        val p = Prediction(
            "DELL", "Dell", d("2026-11-24"), Timing.AFTER_CLOSE, d("2026-11-25"),
            up = true, confidence = 60, reasoning = "", headlines = emptyList(), createdAtMillis = 0,
        )
        assertNull(p.correct)
        assertEquals(true, p.copy(actualPct = 3.1).correct)
        assertEquals(false, p.copy(actualPct = -0.4).correct)
    }
}
