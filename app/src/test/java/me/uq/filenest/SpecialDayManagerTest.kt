package me.uq.filenest

import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.*

class SpecialDayManagerTest {

    @Test
    fun testParseAndFilterToday_MatchingCountry() {
        val sdf = SimpleDateFormat("dd/MM", Locale.getDefault())
        val todayStr = sdf.format(Date())

        val json = """
            [
              {
                "name": "Indian Republic Day 🇮🇳",
                "date": "$todayStr",
                "description": "Marks the date when the Constitution of India came into effect in 1950.",
                "link": "https://en.wikipedia.org/wiki/Republic_Day_(India)",
                "country": "IN"
              }
            ]
        """.trimIndent()

        val indiaLocale = Locale.forLanguageTag("en-IN")
        val dayForIndia = SpecialDayManager.parseAndFilterToday(json, indiaLocale)
        assertNotNull(dayForIndia)
        assertEquals("Indian Republic Day 🇮🇳", dayForIndia?.name)
        assertEquals("IN", dayForIndia?.country)

        val usLocale = Locale.US
        val dayForUS = SpecialDayManager.parseAndFilterToday(json, usLocale)
        assertNull(dayForUS)
    }

    @Test
    fun testParseAndFilterToday_GlobalCountry() {
        val sdf = SimpleDateFormat("dd/MM", Locale.getDefault())
        val todayStr = sdf.format(Date())

        val json = """
            [
              {
                "name": "Earth Day 🌍",
                "date": "$todayStr",
                "description": "Global environmental awareness.",
                "link": "https://en.wikipedia.org/wiki/Earth_Day"
              }
            ]
        """.trimIndent()

        val usLocale = Locale.US
        val dayForUS = SpecialDayManager.parseAndFilterToday(json, usLocale)
        assertNotNull(dayForUS)
        assertEquals("Earth Day 🌍", dayForUS?.name)
        assertNull(dayForUS?.country)
    }
}
