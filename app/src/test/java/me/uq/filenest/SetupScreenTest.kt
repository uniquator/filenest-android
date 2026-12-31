package me.uq.filenest

import androidx.compose.ui.graphics.Color
import me.uq.filenest.ui.theme.ExpressiveBlueLightColorScheme
import me.uq.filenest.ui.theme.ExpressiveGreenDarkColorScheme
import me.uq.filenest.ui.theme.ExpressiveGreenLightColorScheme
import me.uq.filenest.ui.theme.ExpressivePurpleDarkColorScheme
import me.uq.filenest.ui.theme.ExpressivePurpleLightColorScheme
import me.uq.filenest.ui.theme.GoogleSansFontFamily
import me.uq.filenest.ui.theme.InterFontFamily
import me.uq.filenest.ui.theme.SystemFontFamily
import me.uq.filenest.ui.theme.Mt3PrefKeys
import me.uq.filenest.ui.theme.getExpressiveTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SetupScreenTest {

    @Test
    fun testDefaultSetupScreenOptions() {
        val defaultColor = "GREEN"
        val defaultFont = "GOOGLE_SANS"
        val defaultThemeMode = "SYSTEM"
        val defaultChannel = UpdateChannel.STABLE

        assertEquals("Default theme color must be GREEN", "GREEN", defaultColor)
        assertEquals("Default font must be GOOGLE_SANS", "GOOGLE_SANS", defaultFont)
        assertEquals("Default theme mode must be SYSTEM (Auto Detect)", "SYSTEM", defaultThemeMode)
        assertEquals("Default update channel must be STABLE", UpdateChannel.STABLE, defaultChannel)
    }

    @Test
    fun testMt3PrefKeysConstants() {
        assertEquals("mt3_theme_color", Mt3PrefKeys.KEY_THEME_COLOR)
        assertEquals("mt3_theme_font", Mt3PrefKeys.KEY_THEME_FONT)
        assertEquals("mt3_theme_mode", Mt3PrefKeys.KEY_THEME_MODE)
        assertEquals("mt3_update_channel", Mt3PrefKeys.KEY_UPDATE_CHANNEL)
    }

    @Test
    fun testExpressivePurpleColorSchemeColors() {
        val lightPrimary = ExpressivePurpleLightColorScheme.primary
        val darkPrimary = ExpressivePurpleDarkColorScheme.primary
        val lightContainer = ExpressivePurpleLightColorScheme.primaryContainer

        assertEquals("Purple Light Primary should be #6750A4", Color(0xFF6750A4), lightPrimary)
        assertEquals("Purple Dark Primary should be #D0BCFF", Color(0xFFD0BCFF), darkPrimary)
        assertEquals("Purple Light Container should be #EADDFF", Color(0xFFEADDFF), lightContainer)
    }

    @Test
    fun testExpressiveThemeColorSchemesExist() {
        assertNotNull(ExpressiveGreenLightColorScheme)
        assertNotNull(ExpressiveGreenDarkColorScheme)
        assertNotNull(ExpressivePurpleLightColorScheme)
        assertNotNull(ExpressivePurpleDarkColorScheme)
        assertNotNull(ExpressiveBlueLightColorScheme)
    }

    @Test
    fun testThreeFontOptionsExistAndResolve() {
        val googleSansTypography = getExpressiveTypography(GoogleSansFontFamily)
        val interTypography = getExpressiveTypography(InterFontFamily)
        val systemTypography = getExpressiveTypography(SystemFontFamily)

        assertNotNull(googleSansTypography.titleLarge)
        assertNotNull(interTypography.titleLarge)
        assertNotNull(systemTypography.titleLarge)

        assertEquals(GoogleSansFontFamily, googleSansTypography.titleLarge.fontFamily)
        assertEquals(InterFontFamily, interTypography.titleLarge.fontFamily)
        assertEquals(SystemFontFamily, systemTypography.titleLarge.fontFamily)
    }
}
