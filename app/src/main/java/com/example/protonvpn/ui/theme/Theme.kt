package com.example.protonvpn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ProtonPurple = Color(0xFF6D4AFF)
private val ProtonPurpleDark = Color(0xFF9D8CFF)
private val ProtonPurpleContainer = Color(0xFFE7DEFF)
private val ProtonPurpleContainerDark = Color(0xFF3B2A7A)
private val Teal = Color(0xFF0F766E)
private val LightBackground = Color(0xFFF7F5FA)
private val DarkBackground = Color(0xFF12101A)
private val DarkSurface = Color(0xFF1C1926)

private val LightColors = lightColorScheme(
    primary = ProtonPurple,
    onPrimary = Color.White,
    primaryContainer = ProtonPurpleContainer,
    onPrimaryContainer = Color(0xFF2A1A66),
    secondary = Teal,
    background = LightBackground,
    surface = Color.White,
    onBackground = Color(0xFF1B1820),
    onSurface = Color(0xFF1B1820),
    error = Color(0xFFB3261E)
)

private val DarkColors = darkColorScheme(
    primary = ProtonPurpleDark,
    onPrimary = Color(0xFF1B103F),
    primaryContainer = ProtonPurpleContainerDark,
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = Color(0xFF5EEAD4),
    background = DarkBackground,
    surface = DarkSurface,
    onBackground = Color(0xFFF2EFF7),
    onSurface = Color(0xFFF2EFF7),
    error = Color(0xFFFFB4AB)
)

@Composable
fun ProtonTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
