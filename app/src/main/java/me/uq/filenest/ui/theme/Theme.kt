package me.uq.filenest.ui.theme

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

object Mt3PrefKeys {
    const val PREFS_NAME = "filenest_prefs"
    const val KEY_THEME_COLOR = "mt3_theme_color"
    const val KEY_THEME_FONT = "mt3_theme_font"
    const val KEY_THEME_MODE = "mt3_theme_mode"
    const val KEY_UPDATE_CHANNEL = "mt3_update_channel"

    const val LEGACY_COLOR = "theme_color"
    const val LEGACY_FONT = "theme_font"
    const val LEGACY_MODE = "theme_mode"

    fun getThemeColor(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_THEME_COLOR, null)
            ?: prefs.getString(LEGACY_COLOR, "GREEN")
            ?: "GREEN"
    }

    fun getThemeFont(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_THEME_FONT, null)
            ?: prefs.getString(LEGACY_FONT, "GOOGLE_SANS")
            ?: "GOOGLE_SANS"
    }

    fun getThemeMode(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_THEME_MODE, null)
            ?: prefs.getString(LEGACY_MODE, "SYSTEM")
            ?: "SYSTEM"
    }

    fun savePreferences(context: Context, color: String, font: String, mode: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_THEME_COLOR, color)
            .putString(KEY_THEME_FONT, font)
            .putString(KEY_THEME_MODE, mode)
            .putString(LEGACY_COLOR, color)
            .putString(LEGACY_FONT, font)
            .putString(LEGACY_MODE, mode)
            .apply()
    }
}

@Composable
fun FilenestTheme(
    // themeMode can be "SYSTEM", "LIGHT", or "DARK" (Optional: if null, observes live from SharedPreferences)
    themeMode: String? = null,
    // themeColor can be "GREEN", "PURPLE", or "BLUE" (Optional: if null, observes live from SharedPreferences)
    themeColor: String? = null,
    // themeFont can be "GOOGLE_SANS", "INTER", or "SYSTEM" (Optional: if null, observes live from SharedPreferences)
    themeFont: String? = null,
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current

    var currentMode by remember { mutableStateOf(themeMode ?: Mt3PrefKeys.getThemeMode(context)) }
    var currentColor by remember { mutableStateOf(themeColor ?: Mt3PrefKeys.getThemeColor(context)) }
    var currentFont by remember { mutableStateOf(themeFont ?: Mt3PrefKeys.getThemeFont(context)) }

    LaunchedEffect(themeMode, themeColor, themeFont) {
        if (themeMode != null) currentMode = themeMode
        if (themeColor != null) currentColor = themeColor
        if (themeFont != null) currentFont = themeFont
    }

    DisposableEffect(context) {
        val prefs = context.getSharedPreferences(Mt3PrefKeys.PREFS_NAME, Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == Mt3PrefKeys.KEY_THEME_MODE || key == Mt3PrefKeys.LEGACY_MODE) {
                if (themeMode == null) {
                    currentMode = Mt3PrefKeys.getThemeMode(context)
                }
            }
            if (key == Mt3PrefKeys.KEY_THEME_COLOR || key == Mt3PrefKeys.LEGACY_COLOR) {
                if (themeColor == null) {
                    currentColor = Mt3PrefKeys.getThemeColor(context)
                }
            }
            if (key == Mt3PrefKeys.KEY_THEME_FONT || key == Mt3PrefKeys.LEGACY_FONT) {
                if (themeFont == null) {
                    currentFont = Mt3PrefKeys.getThemeFont(context)
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    val darkTheme = when (currentMode.uppercase()) {
        "LIGHT" -> false
        "DARK" -> true
        else -> isSystemInDarkTheme()
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = !darkTheme
                insetsController.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val colorScheme = when {
        (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> {
            when (currentColor.uppercase()) {
                "PURPLE" -> if (darkTheme) ExpressivePurpleDarkColorScheme else ExpressivePurpleLightColorScheme
                "BLUE" -> if (darkTheme) ExpressiveBlueDarkColorScheme else ExpressiveBlueLightColorScheme
                else -> if (darkTheme) ExpressiveGreenDarkColorScheme else ExpressiveGreenLightColorScheme
            }
        }
    }

    val selectedFontFamily = when (currentFont.uppercase()) {
        "INTER" -> InterFontFamily
        "SYSTEM" -> SystemFontFamily
        else -> GoogleSansFontFamily
    }

    val typography = getExpressiveTypography(selectedFontFamily)

    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = ExpressiveShapes,
            content = content,
        )
    }
}

val LocalDarkTheme = staticCompositionLocalOf { false }
