package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AudioMaxDarkColorScheme = darkColorScheme(
    primary = HiFiEmerald,
    onPrimary = InkOnAccent,
    primaryContainer = HiFiEmeraldContainer,
    onPrimaryContainer = HiFiEmerald,
    secondary = HiFiCyan,
    onSecondary = InkOnAccent,
    secondaryContainer = HiFiCyanContainer,
    onSecondaryContainer = HiFiCyan,
    tertiary = VoipAmber,
    onTertiary = InkOnAccent,
    tertiaryContainer = VoipAmberContainer,
    onTertiaryContainer = VoipAmber,
    error = ScoAlertCoral,
    onError = InkPrimary,
    errorContainer = ScoAlertContainer,
    onErrorContainer = ScoAlertCoral,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighlight,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle
)

private val AudioMaxShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AudioMaxTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AudioMaxDarkColorScheme,
        typography = AudioMaxTypography,
        shapes = AudioMaxShapes,
        content = content
    )
}
