package com.example.protonvpn.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Official Proton brand purple (#6D4AFF) — the single accent colour of the
// app, used here in its brighter dark-mode form.
private val ProtonPurpleDark = Color(0xFFA394FF)
private val ProtonPurpleContainerDark = Color(0xFF43307F)

// DARK ONLY — Amin does not like light mode at all, so the app is always
// dark, whatever the phone's system setting is. There is no light scheme.
// This is the luxury dark Proton look (sample 3, "پروتون تیره لوکس"):
// very deep, near-black surfaces with a subtle purple tint, crisp
// lavender-white text, and a brighter purple accent that reads as a soft
// glow around the status card and the connect button.
private val DarkBackground = Color(0xFF0C0913)
private val DarkSurface = Color(0xFF171224)
private val DarkSurfaceVariant = Color(0xFF251D3A)
private val DarkSurfaceContainerLow = Color(0xFF110D1B)
private val DarkSurfaceContainerHigh = Color(0xFF2C2344)
private val DarkOnSurface = Color(0xFFF6F3FF)
private val DarkOnSurfaceVariant = Color(0xFFC8C1DE)
private val DarkOutline = Color(0xFF50476B)

private val DarkColors = darkColorScheme(
    primary = ProtonPurpleDark,
    onPrimary = Color(0xFF1B103F),
    primaryContainer = ProtonPurpleContainerDark,
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = ProtonPurpleDark,
    onSecondary = Color(0xFF1B103F),
    secondaryContainer = ProtonPurpleContainerDark,
    onSecondaryContainer = Color(0xFFE7DEFF),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    outline = DarkOutline,
    error = Color(0xFFFFB4AB)
)

// Generous, official-Proton rounding used by every card and button
// through MaterialTheme.shapes — no per-component corner values.
private val ProtonShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ProtonTheme(
    content: @Composable () -> Unit
) {
    // Always the luxury dark scheme — never follows the system setting.
    MaterialTheme(
        colorScheme = DarkColors,
        shapes = ProtonShapes,
        content = content
    )
}
