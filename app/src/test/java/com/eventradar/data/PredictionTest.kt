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

    private val symAfterHours = """
        {"data":{"previousInfo":" Market Close: ${'$'}31.1",
         "lastUpdateInfo":["Data last updated Nov 23, 2026 08:00 PM ET.","This page will resume updating on Nov 23, 2026 04:00 PM ET."],
         "infoTable":{"rows":[{"consolidated":"${'$'}34.89 +3.79 (+12.19%)","volume":"236,802"}]},
         "tradeDetailTable":{"rows":[{"time":"19:59:00","price":"${'$'}34.89","shareVolume":"5"}]}}}
    """.trimIndent()

    @Test
    fun parsesExtendedTrading() {
        val q = NasdaqApi.parseExtended(symAfterHours, preMarket = false)!!
        assertEquals(34.89, q.price, 0.001)
        assertEquals(java.time.LocalDateTime.parse("2026-11-23T19:59:00"), q.asOf)
        // No trades yet in that session
        val empty = """{"data":{"lastUpdateInfo":["Data last updated Nov 23, 2026 09:30 AM ET."],
            "infoTable":{"rows":null},"tradeDetailTable":{"rows":null}}}"""
        assertNull(NasdaqApi.parseExtended(empty, preMarket = true))
    }

    @Test
    fun earlyMoveUsesTheRightCloseAndSession() {
        val sym = EarningsEvent("SYM", "Symbotic", d("2026-11-23"), Timing.AFTER_CLOSE, null, null)
        val closes = listOf(DailyClose(d("2026-11-20"), 31.10), DailyClose(d("2026-11-23"), 34.97))
        val ah = NasdaqApi.parseExtended(symAfterHours, preMarket = false)!!
        val stalePre = ExtendedQuote(33.0, true, java.time.LocalDateTime.parse("2026-11-23T09:00:00"))

        val m = MoveCalculator.earlyMove(sym, listOf(ah, stalePre), closes)!!
        // vs the 23 Nov close (34.97), not Nasdaq's stale 31.10 that gave "+12.19%"
        assertEquals(-0.23, m.pct, 0.01)
        assertEquals(false, m.preMarket)

        // Newer pre-market trade on the reaction day wins
        val pre = ExtendedQuote(38.0, true, java.time.LocalDateTime.parse("2026-11-24T08:15:00"))
        assertEquals(true, MoveCalculator.earlyMove(sym, listOf(ah, pre), closes)!!.preMarket)

        // Report day's close not in the data yet: show nothing rather than a wrong number
        assertNull(MoveCalculator.earlyMove(sym, listOf(ah), closes.dropLast(1)))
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
