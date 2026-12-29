package com.wifiscope.app

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wifiscope.app.ui.MainViewModel
import com.wifiscope.app.ui.WiFiScopeRoot
import com.wifiscope.app.ui.withAppLocale
import com.wifiscope.app.ui.theme.ThemeMode
import com.wifiscope.app.ui.theme.WiFiScopeTheme

/**
 * Single-activity Compose host.
 *
 * The activity only wires the view model, the (optional) in-app language override and the theme;
 * navigation and screen state live in [WiFiScopeRoot].
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    /** Language the activity's resources were created with; a change needs a new base context. */
    private lateinit var appliedLanguage: String

    override fun attachBaseContext(newBase: Context) {
        appliedLanguage = WiFiScopeApp.from(newBase).container.settings.current.languageTag
        super.attachBaseContext(newBase.withAppLocale(appliedLanguage))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val themeMode = ThemeMode.fromKey(state.settings.themeMode)
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LaunchedEffect(state.settings.languageTag) {
                if (state.settings.languageTag != appliedLanguage) recreate()
            }
            // The system bar icons must follow the app theme, which can differ from the system's.
            LaunchedEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { darkTheme },
                )
            }
            WiFiScopeTheme(themeMode = themeMode, dynamicColor = state.settings.dynamicColor) {
                WiFiScopeRoot(viewModel = viewModel, state = state)
            }
        }
    }

    private companion object {
        /** Same navigation bar scrims as the `enableEdgeToEdge()` defaults. */
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
