package com.localmusic.player.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = PrimaryBlue,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = PrimaryBlueContainer,
    secondary = AccentTeal,
    surface = NeutralSurface,
)

private val DarkColors = darkColorScheme(
    primary = PrimaryBlueContainer,
    onPrimary = PrimaryBlueDark,
    primaryContainer = PrimaryBlueDark,
    secondary = AccentTeal,
    surface = NeutralSurfaceDark,
)

@Composable
fun LocalMusicPlayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content,
    )
}
