package com.example.protonvpn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Official Proton brand purple — the single accent colour of the app.
private val ProtonPurple = Color(0xFF6D4AFF)
private val ProtonPurpleDark = Color(0xFF9D8CFF)
private val ProtonPurpleContainer = Color(0xFFE7DEFF)
private val ProtonPurpleContainerDark = Color(0xFF3B2A7A)

// Light mode: clean white surfaces with a soft lavender-grey depth,
// like the official Proton app.
private val LightBackground = Color(0xFFFBFBFD)
private val LightSurface = Color(0xFFFFFFFF)
private val LightSurfaceVariant = Color(0xFFF1EFF7)
private val LightSurfaceContainerLow = Color(0xFFF6F4FA)
private val LightSurfaceContainerHigh = Color(0xFFEAE7F2)
private val LightOnSurface = Color(0xFF1B1820)
private val LightOnSurfaceVariant = Color(0xFF5E5A6E)
private val LightOutline = Color(0xFFD9D4E6)

// Dark mode: deep dark surfaces with a purple tint, like the official app.
private val DarkBackground = Color(0xFF17141F)
private val DarkSurface = Color(0xFF211D31)
private val DarkSurfaceVariant = Color(0xFF2E2942)
private val DarkSurfaceContainerLow = Color(0xFF1E1A2C)
private val DarkSurfaceContainerHigh = Color(0xFF322C47)
private val DarkOnSurface = Color(0xFFF0EDF7)
private val DarkOnSurfaceVariant = Color(0xFFC3BED6)
private val DarkOutline = Color(0xFF4A4362)

private val LightColors = lightColorScheme(
    primary = ProtonPurple,
    onPrimary = Color.White,
    primaryContainer = ProtonPurpleContainer,
    onPrimaryContainer = Color(0xFF2A1A66),
    secondary = ProtonPurple,
    onSecondary = Color.White,
    secondaryContainer = ProtonPurpleContainer,
    onSecondaryContainer = Color(0xFF2A1A66),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    outline = LightOutline,
    error = Color(0xFFB3261E)
)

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
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = ProtonShapes,
        content = content
    )
}
