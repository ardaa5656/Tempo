package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = NeonYellow,
    secondary = LavaSurfaceVariant,
    tertiary = SunsetCoral,
    background = DeepLavaBg,
    surface = LavaSurface,
    surfaceVariant = LavaSurfaceVariant,
    onPrimary = Color.Black,
    onSecondary = CrispWhite,
    onTertiary = Color.White,
    onBackground = CrispWhite,
    onSurface = CrispWhite,
    onSurfaceVariant = MutedSlate
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Force premium dark mode for standard music-playing interface
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
