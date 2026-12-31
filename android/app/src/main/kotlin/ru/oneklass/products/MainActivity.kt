package ru.oneklass.products

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = ThemeSettings(getSharedPreferences("appearance", MODE_PRIVATE))
        lifecycleScope.launch {
            val initialMode = settings.load()
            setContent {
                var mode by remember { mutableStateOf(initialMode) }
                val dark = mode.isDark(isSystemInDarkTheme())
                LaunchedEffect(dark) {
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.isAppearanceLightStatusBars = !dark
                    bars.isAppearanceLightNavigationBars = !dark
                }
                OneKlassTheme(dark = dark) {
                    AppRoot(mode) { selected ->
                        mode = selected
                        settings.save(selected)
                    }
                }
            }
        }
    }
}
