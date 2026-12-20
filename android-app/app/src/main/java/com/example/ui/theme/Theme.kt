package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val InstitutionalColorScheme = lightColorScheme(
    primary = GovBlue,
    onPrimary = Color.White,
    primaryContainer = GovBlueLight,
    onPrimaryContainer = Color.White,
    secondary = GovNavy,
    onSecondary = Color.White,
    secondaryContainer = GovBorder,
    onSecondaryContainer = TextPrimary,
    background = GovBgLight,
    onBackground = TextPrimary,
    surface = GovSurface,
    onSurface = TextPrimary,
    surfaceVariant = GovBgLight,
    onSurfaceVariant = TextSecondary,
    error = RiskHighColor,
    errorContainer = RiskHighContainer,
    onError = Color.White,
    outline = GovBorderStrong
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = false, // Force light institutional theme for consistency
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = InstitutionalColorScheme,
        typography = Typography,
        content = content
    )
}


