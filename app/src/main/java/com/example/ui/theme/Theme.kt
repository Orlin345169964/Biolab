package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LabDarkColorScheme = darkColorScheme(
    primary = SignalMint,
    onPrimary = LabVoid,
    primaryContainer = SignalMintDim,
    onPrimaryContainer = SignalMint,
    secondary = SignalCyan,
    onSecondary = LabVoid,
    secondaryContainer = SignalCyanDim,
    onSecondaryContainer = SignalCyan,
    tertiary = SignalViolet,
    onTertiary = LabVoid,
    tertiaryContainer = SignalVioletDim,
    onTertiaryContainer = SignalViolet,
    error = SignalCoral,
    onError = LabVoid,
    errorContainer = SignalCoralDim,
    onErrorContainer = SignalCoral,
    background = LabVoid,
    onBackground = TextPrimary,
    surface = LabSurface,
    onSurface = TextPrimary,
    surfaceVariant = LabSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = LabVoid,
    surfaceContainerLow = LabSurface,
    surfaceContainer = LabSurfaceHigh,
    surfaceContainerHigh = LabSurfaceHighest,
    surfaceContainerHighest = LabSurfaceHighest,
    outline = LabOutline,
    outlineVariant = LabOutlineSubtle
)

private val LabShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BioSenseTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LabDarkColorScheme,
        typography = BioSenseTypography,
        shapes = LabShapes,
        content = content
    )
}
