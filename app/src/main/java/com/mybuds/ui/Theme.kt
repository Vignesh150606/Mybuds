package com.mybuds.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Petrol on cool neutrals. The accent marks actions and the current selection only.
private val Light = lightColorScheme(
    primary = Color(0xFF0B5F6E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC2E9F0),
    onPrimaryContainer = Color(0xFF003640),
    secondaryContainer = Color(0xFFC2E9F0),
    onSecondaryContainer = Color(0xFF003640),
    background = Color(0xFFF4F7F7),
    onBackground = Color(0xFF151D1F),
    surface = Color(0xFFF4F7F7),
    onSurface = Color(0xFF151D1F),
    onSurfaceVariant = Color(0xFF475558),
    surfaceContainer = Color(0xFFE8EEEF),
    surfaceContainerHighest = Color(0xFFDCE4E6),
    outline = Color(0xFF6E7D80),
    outlineVariant = Color(0xFFC6D0D2),
    error = Color(0xFFAB2B23),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF86D2E0),
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF0D4D59),
    onPrimaryContainer = Color(0xFFC2E9F0),
    secondaryContainer = Color(0xFF0D4D59),
    onSecondaryContainer = Color(0xFFC2E9F0),
    background = Color(0xFF0F1517),
    onBackground = Color(0xFFDEE5E6),
    surface = Color(0xFF0F1517),
    onSurface = Color(0xFFDEE5E6),
    onSurfaceVariant = Color(0xFFAAB8BB),
    surfaceContainer = Color(0xFF1A2326),
    surfaceContainerHighest = Color(0xFF2A3539),
    outline = Color(0xFF85959A),
    outlineVariant = Color(0xFF364347),
    error = Color(0xFFFFB4A9),
)

@Composable
fun MybudsTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
