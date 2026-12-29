package com.twentyminutes.supervisor.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D5C4A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB8EBD7),
    onPrimaryContainer = Color(0xFF052117),
    secondary = Color(0xFF8A5B00),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDFA1),
    onSecondaryContainer = Color(0xFF2C1A00),
    background = Color(0xFFF8F8F2),
    surface = Color(0xFFF8F8F2),
    surfaceVariant = Color(0xFFE5E9E1),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CD5BE),
    onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF07513F),
    onPrimaryContainer = Color(0xFFB8EBD7),
    secondary = Color(0xFFF6BE58),
    onSecondary = Color(0xFF472A00),
    secondaryContainer = Color(0xFF644000),
    onSecondaryContainer = Color(0xFFFFDFA1),
    background = Color(0xFF111410),
    surface = Color(0xFF111410),
    surfaceVariant = Color(0xFF343A34),
)

@Composable
fun ClearMomentTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
