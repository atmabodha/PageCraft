package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val PageCraftLightColors = lightColorScheme(
    primary = InkNavy,
    onPrimary = Color.White,
    primaryContainer = InkNavyContainer,
    onPrimaryContainer = OnInkNavyContainer,
    secondary = VermilionStamp,
    onSecondary = Color.White,
    secondaryContainer = VermilionContainer,
    onSecondaryContainer = OnVermilionContainer,
    tertiary = SageEmerald,
    onTertiary = Color.White,
    tertiaryContainer = SageContainer,
    onTertiaryContainer = OnSageContainer,
    background = ArchivalPaper,
    onBackground = InkCharcoal,
    surface = ArchivalPaper,
    onSurface = InkCharcoal,
    surfaceVariant = ArchivalPaperVariant,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = PureSheet,
    surfaceContainerLow = Color(0xFFFDFCF9),
    surfaceContainer = Color(0xFFF4F1EA),
    surfaceContainerHigh = Color(0xFFECE7DD),
    surfaceContainerHighest = Color(0xFFE4DED1),
    outline = ArchivalOutline,
    outlineVariant = ArchivalOutlineVariant
)

private val PageCraftDarkColors = darkColorScheme(
    primary = DarkInkPrimary,
    onPrimary = DarkOnInkPrimary,
    primaryContainer = DarkInkContainer,
    onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = DarkVermilion,
    onSecondary = DarkOnVermilion,
    secondaryContainer = DarkVermilionContainer,
    onSecondaryContainer = Color(0xFFFFDAD2),
    tertiary = DarkSage,
    onTertiary = DarkOnSage,
    tertiaryContainer = DarkSageContainer,
    onTertiaryContainer = Color(0xFFC8EFE3),
    background = DarkStudioBg,
    onBackground = DarkTextPrimary,
    surface = DarkStudioBg,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkStudioSurface,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = Color(0xFF0C1016),
    surfaceContainerLow = DarkStudioSurface,
    surfaceContainer = Color(0xFF1D2430),
    surfaceContainerHigh = DarkStudioSurfaceHigh,
    surfaceContainerHighest = Color(0xFF2B3444),
    outline = DarkOutline,
    outlineVariant = Color(0xFF27303E)
)

val PageCraftShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PageCraftTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PageCraftDarkColors else PageCraftLightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = PageCraftTypography,
        shapes = PageCraftShapes,
        content = content
    )
}
