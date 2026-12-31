package me.uq.filenest

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.Mt3PrefKeys

class SetupActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Programmatically disable Force Dark to prevent unwanted image artifacts
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.decorView.isForceDarkAllowed = false
        }

        enableEdgeToEdge()

        setContent {
            val themeMode = Mt3PrefKeys.getThemeMode(this)
            val themeColor = Mt3PrefKeys.getThemeColor(this)
            val themeFont = Mt3PrefKeys.getThemeFont(this)

            FilenestTheme(
                themeMode = themeMode,
                themeColor = themeColor,
                themeFont = themeFont,
            ) {
                SetupScreen {
                    val intent = Intent(this@SetupActivity, PermsActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    startActivity(intent)
                    finish()
                }
            }
        }
    }
}
