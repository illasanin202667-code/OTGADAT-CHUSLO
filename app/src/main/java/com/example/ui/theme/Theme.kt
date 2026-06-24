package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NeonGameColorScheme = darkColorScheme(
    primary = NeonCyan,
    secondary = NeonViolet,
    tertiary = NeonPink,
    background = NeonBackground,
    surface = NeonSurface,
    surfaceVariant = NeonSurfaceVariant,
    onPrimary = Color(0xFF0F0C20),
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFE2E2E2)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Force dark theme for arcade experience
    dynamicColor: Boolean = false, // Use our custom color tokens for consistent theme branding
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = NeonGameColorScheme,
        typography = Typography,
        content = content
    )
}
