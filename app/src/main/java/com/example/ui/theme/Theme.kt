package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LibertyDarkColorScheme = darkColorScheme(
    primary = LibertyAmber,
    onPrimary = LibertyTextOnAmber,
    primaryContainer = LibertyAmberDark,
    onPrimaryContainer = LibertyTextPrimary,
    secondary = LibertyAmberGlow,
    onSecondary = LibertyTextOnAmber,
    secondaryContainer = LibertyPanelElevated,
    onSecondaryContainer = LibertyTextPrimary,
    tertiary = LibertyBlue,
    onTertiary = LibertyObsidian,
    background = LibertyObsidian,
    onBackground = LibertyTextPrimary,
    surface = LibertyCharcoal,
    onSurface = LibertyTextPrimary,
    surfaceVariant = LibertyPanelSurface,
    onSurfaceVariant = LibertyTextSecondary,
    outline = LibertyBorderSubtle,
    outlineVariant = LibertyBorderAmber,
    error = LibertyRed,
    onError = LibertyTextPrimary,
    errorContainer = LibertyRedDim,
    onErrorContainer = LibertyTextPrimary,
)

private val LibertyShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

@Composable
fun LibertyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LibertyDarkColorScheme,
        typography = LibertyTypography,
        shapes = LibertyShapes,
        content = content,
    )
}
