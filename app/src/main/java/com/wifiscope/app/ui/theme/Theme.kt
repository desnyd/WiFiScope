package com.wifiscope.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.wifiscope.app.core.SignalQuality

@Immutable
data class SignalColors(
    val excellent: Color,
    val good: Color,
    val fair: Color,
    val poor: Color,
    val dead: Color,
    val grid: Color,
    val dfs: Color,
    val connected: Color,
)

val LocalSignalColors = staticCompositionLocalOf {
    SignalColors(
        excellent = Palette.signalExcellent,
        good = Palette.signalGood,
        fair = Palette.signalFair,
        poor = Palette.signalPoor,
        dead = Palette.signalDead,
        grid = Palette.gridLine,
        dfs = Palette.dfsShade,
        connected = Palette.teal,
    )
}

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

@Composable
fun WiFiScopeTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> darkColorScheme(
            primary = Palette.indigoDark,
            secondary = Palette.teal,
            tertiary = Palette.amber,
            error = Palette.red,
        )

        else -> lightColorScheme(
            primary = Palette.indigo,
            secondary = Palette.teal,
            tertiary = Palette.orange,
            error = Palette.red,
        )
    }

    val signalColors = SignalColors(
        excellent = Palette.signalExcellent,
        good = if (darkTheme) Palette.signalGood else Color(0xFF7CB342),
        fair = Palette.signalFair,
        poor = Palette.signalPoor,
        dead = Palette.signalDead,
        grid = Palette.gridLine,
        dfs = Palette.dfsShade,
        connected = Palette.teal,
    )

    CompositionLocalProvider(LocalSignalColors provides signalColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

/** Maps an RSSI value onto the semantic signal palette. */
@Composable
fun signalColorFor(rssi: Int): Color {
    val colors = LocalSignalColors.current
    return when (SignalQuality.of(rssi)) {
        SignalQuality.EXCELLENT -> colors.excellent
        SignalQuality.GOOD -> colors.good
        SignalQuality.FAIR -> colors.fair
        SignalQuality.POOR -> colors.poor
        SignalQuality.UNUSABLE -> colors.dead
    }
}
