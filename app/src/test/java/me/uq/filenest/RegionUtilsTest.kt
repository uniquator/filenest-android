package me.uq.filenest

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class RegionUtilsTest {

    @Test
    fun testDetectUserRegion_EU_AllCountries() {
        RegionUtils.EU_COUNTRY_CODES.forEach { countryCode ->
            val locale = Locale.forLanguageTag("en-$countryCode")
            assertEquals(
                "Country $countryCode should be detected as EU",
                UserRegion.EU,
                RegionUtils.detectUserRegion(locale)
            )
        }
    }

    @Test
    fun testDetectUserRegion_US() {
        val us = Locale.US
        assertEquals(UserRegion.US, RegionUtils.detectUserRegion(us))
    }

    @Test
    fun testDetectUserRegion_Other() {
        val india = Locale.forLanguageTag("en-IN")
        assertEquals(UserRegion.OTHER, RegionUtils.detectUserRegion(india))

        val japan = Locale.JAPAN
        assertEquals(UserRegion.OTHER, RegionUtils.detectUserRegion(japan))
    }

    @Test
    fun testGetPrivacyPolicyUrl_SamePolicyForAllRegions() {
        val germany = Locale.GERMANY
        val lightUrl = RegionUtils.getPrivacyPolicyUrl(germany, isDarkMode = false)
        assertEquals("https://uniquator.github.io/public/policies/filenest", lightUrl)

        val darkUrl = RegionUtils.getPrivacyPolicyUrl(germany, isDarkMode = true)
        assertEquals("https://uniquator.github.io/public/policies/filenest?dark=1", darkUrl)

        val us = Locale.US
        val usUrl = RegionUtils.getPrivacyPolicyUrl(us, isDarkMode = false)
        assertEquals("https://uniquator.github.io/public/policies/filenest", usUrl)
    }

    @Test
    fun testUSStatesListContainsCalifornia() {
        assertTrue(RegionUtils.US_STATES.contains("California"))
        assertEquals(51, RegionUtils.US_STATES.size)
    }

    @Test
    fun testIsCalifornia() {
        assertTrue(RegionUtils.isCalifornia("California"))
        assertTrue(RegionUtils.isCalifornia("california"))
        assertFalse(RegionUtils.isCalifornia("New York"))
        assertFalse(RegionUtils.isCalifornia(null))
    }
}
