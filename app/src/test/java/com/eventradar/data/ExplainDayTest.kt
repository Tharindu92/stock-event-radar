package com.eventradar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ExplainDayTest {
    private val day = LocalDate.parse("2026-12-03")

    @Test
    fun readsReasonsThemesAndPeers() {
        val json = """
            {"moves":[
              {"symbol":"PANW","reason":"NSA push for quantum-safe encryption lifted security stocks.","category":"MARKET","strength":"CLEAR","theme":"Cybersecurity rally","key_headlines":["h1"]},
              {"symbol":"FTNT","reason":"Same NSA news.","category":"MARKET","strength":"LIKELY","theme":"Cybersecurity rally","key_headlines":[]},
              {"symbol":"BAH","reason":"A small Air Force contract change.","category":"PARTNERSHIP","strength":"WEAK","theme":"","key_headlines":[]}
            ],
            "themes":[
              {"name":"Cybersecurity rally","summary":"An NSA push for quantum-safe encryption.","symbols":["PANW","FTNT"],"peers":["CSCO","NOTMINE"]},
              {"name":"Alone","summary":"x","symbols":["BAH"],"peers":[]}
            ]}
        """
        val r = ClaudePredictor.DayParser.parseDay(json, day, listOf("CSCO" to 0.8, "AAPL" to -0.2))
        assertEquals(listOf(ReasonStrength.CLEAR, ReasonStrength.LIKELY, ReasonStrength.WEAK), r.reasons.map { it.strength })
        assertEquals(null, r.reasons[2].theme)
        val t = r.themes.single() // a "theme" of one stock is dropped
        assertEquals(listOf("PANW", "FTNT"), t.symbols)
        assertEquals(listOf("CSCO" to 0.8), t.peers) // only the user's own stocks
    }

    @Test
    fun promptListsEachMoveAndTheOtherStocks() {
        val m = BigMove("PANW", "Palo Alto Networks", day, 13.8, 200.0)
        val text = ClaudePredictor("test-key").explainPrompt(day, listOf(m to emptyList()), listOf("CSCO" to 0.8), -0.4)
        assertTrue(text, text.contains("PANW (Palo Alto Networks): +13.8% vs the previous close"))
        assertTrue(text, text.contains("CSCO +0.8%"))
        assertTrue(text, text.contains("S&P 500) that day: -0.4%"))
    }
}
