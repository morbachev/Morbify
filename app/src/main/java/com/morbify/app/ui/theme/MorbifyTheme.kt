package com.morbify.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MorbifyColors = darkColorScheme(
    primary = Color(0xFF7DE2D1),
    onPrimary = Color(0xFF00201B),
    primaryContainer = Color(0xFF123B35),
    onPrimaryContainer = Color(0xFFB8F5E9),
    secondary = Color(0xFFAEC9C3),
    background = Color(0xFF050505),
    onBackground = Color(0xFFF1F1F1),
    surface = Color(0xFF101010),
    onSurface = Color(0xFFF1F1F1),
    surfaceVariant = Color(0xFF1B1B1B),
    onSurfaceVariant = Color(0xFFC5C5C5),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun MorbifyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MorbifyColors,
        content = content,
    )
}
