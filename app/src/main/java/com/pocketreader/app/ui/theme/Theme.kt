package com.pocketreader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3F51B5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E3F9),
    onPrimaryContainer = Color(0xFF1C2560),
    secondary = Color(0xFF5B5D72),
    surface = Color(0xFFFDF8F2),
    surfaceVariant = Color(0xFFEDE7DA),
    background = Color(0xFFFDF8F2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FA8DA),
    onPrimary = Color(0xFF1E2340),
    primaryContainer = Color(0xFF343A66),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFFC4C5D6),
    surface = Color(0xFF141218),
    surfaceVariant = Color(0xFF2A2730),
    background = Color(0xFF141218),
)

@Composable
fun PocketReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}