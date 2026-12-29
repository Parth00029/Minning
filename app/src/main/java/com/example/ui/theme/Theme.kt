package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SatoshiDarkColorScheme = darkColorScheme(
    primary = BitcoinAmber,
    onPrimary = ObsidianBlack,
    primaryContainer = BitcoinAmberDim,
    onPrimaryContainer = BitcoinAmberBright,
    secondary = BitcoinGold,
    onSecondary = ObsidianBlack,
    secondaryContainer = CharcoalElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = StatusEmerald,
    onTertiary = ObsidianBlack,
    tertiaryContainer = StatusEmeraldContainer,
    onTertiaryContainer = StatusEmerald,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = CharcoalSurface,
    onSurface = TextPrimary,
    surfaceVariant = CharcoalElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = CharcoalDeep,
    surfaceContainer = CharcoalSurface,
    surfaceContainerHigh = CharcoalElevated,
    surfaceContainerHighest = CharcoalHighest,
    outline = HairlineBorder,
    outlineVariant = CharcoalHighest,
    error = StatusCrimson,
    onError = ObsidianBlack,
    errorContainer = StatusCrimsonContainer,
    onErrorContainer = StatusCrimson
)

val SatoshiMinerShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SatoshiMinerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SatoshiDarkColorScheme,
        typography = SatoshiMinerTypography,
        shapes = SatoshiMinerShapes,
        content = content
    )
}
