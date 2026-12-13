package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorTokenHighest = androidx.compose.ui.graphics.Color(0xFF2F2924)
private val ColorTokenOutlineSubtle = androidx.compose.ui.graphics.Color(0xFF28221E)

private val LongplayDarkColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = OnAmberGold,
    primaryContainer = AmberGoldContainer,
    onPrimaryContainer = AmberGold,
    secondary = CopperAccent,
    onSecondary = OnAmberGold,
    secondaryContainer = SmokedCardElevated,
    onSecondaryContainer = AlabasterText,
    tertiary = SageAccent,
    onTertiary = OnAmberGold,
    background = ObsidianCanvas,
    onBackground = AlabasterText,
    surface = SmokedCard,
    onSurface = AlabasterText,
    surfaceVariant = SmokedCardElevated,
    onSurfaceVariant = WarmStoneText,
    surfaceContainerLowest = EspressoSidebar,
    surfaceContainerLow = ObsidianCanvas,
    surfaceContainer = SmokedCard,
    surfaceContainerHigh = SmokedCardElevated,
    surfaceContainerHighest = ColorTokenHighest,
    outline = WarmBorder,
    outlineVariant = ColorTokenOutlineSubtle,
    error = CrimsonError,
    onError = AlabasterText,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonError
)

private val LongplayShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LongplayTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LongplayDarkColorScheme,
        typography = LongplayTypography,
        shapes = LongplayShapes,
        content = content
    )
}
