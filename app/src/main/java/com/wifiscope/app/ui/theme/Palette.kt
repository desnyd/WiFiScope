package com.wifiscope.app.ui.theme

import androidx.compose.ui.graphics.Color

/** App palette. Kept explicit so light/dark variants stay readable on both themes. */
object Palette {
    val indigo = Color(0xFF3D5AFE)
    val indigoDark = Color(0xFF7C8CFF)
    val teal = Color(0xFF00BFA5)
    val amber = Color(0xFFFFB300)
    val orange = Color(0xFFFF6D00)
    val red = Color(0xFFE53935)
    val green = Color(0xFF2E7D32)
    val greenLight = Color(0xFF66BB6A)
    val grey = Color(0xFF9E9E9E)
    val greyDark = Color(0xFF616161)

    // Signal colours (same semantic scale used by most Wi-Fi analyzers).
    val signalExcellent = Color(0xFF00C853)
    val signalGood = Color(0xFF64DD17)
    val signalFair = Color(0xFFFFD600)
    val signalPoor = Color(0xFFFF6D00)
    val signalDead = Color(0xFFD50000)

    // Chart helpers
    val gridLine = Color(0x33808080)
    val dfsShade = Color(0x1AFF6D00)
    val bandBackground = Color(0x0D000000)
}
