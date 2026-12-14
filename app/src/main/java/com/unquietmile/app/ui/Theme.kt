package com.unquietmile.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object Palette {
    val Ink = Color(0xFF14110E)
    val Leather = Color(0xFF1F1914)
    val LeatherLight = Color(0xFF2B231B)
    val Brass = Color(0xFFC9A45C)
    val BrassDim = Color(0xFF8E7A5A)
    val Parchment = Color(0xFFE8DFCF)
    val ParchmentDim = Color(0xFFB4A994)
    val Oxblood = Color(0xFF9C3D3D)
    val Verdigris = Color(0xFF6FA58C)
    val Amber = Color(0xFFD9A441)
    val Rust = Color(0xFFD0674F)
}

private val colors = darkColorScheme(
    primary = Palette.Brass,
    onPrimary = Color(0xFF1A1408),
    primaryContainer = Color(0xFF4A3B1E),
    onPrimaryContainer = Palette.Parchment,
    secondary = Palette.BrassDim,
    onSecondary = Palette.Ink,
    secondaryContainer = Palette.LeatherLight,
    onSecondaryContainer = Palette.Parchment,
    tertiary = Palette.Oxblood,
    background = Palette.Ink,
    onBackground = Palette.Parchment,
    surface = Palette.Leather,
    onSurface = Palette.Parchment,
    surfaceVariant = Palette.LeatherLight,
    onSurfaceVariant = Palette.ParchmentDim,
    surfaceContainer = Palette.Leather,
    surfaceContainerHigh = Palette.LeatherLight,
    surfaceContainerHighest = Color(0xFF342A20),
    surfaceContainerLow = Color(0xFF1A1511),
    outline = Palette.BrassDim,
    outlineVariant = Color(0xFF4A3F33),
    error = Palette.Rust,
)

private val base = Typography()
private val typography = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = FontFamily.Serif),
    headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.Serif),
    headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Serif),
    headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif),
    titleLarge = base.titleLarge.copy(fontFamily = FontFamily.Serif),
    titleMedium = base.titleMedium.copy(fontFamily = FontFamily.Serif),
)

@Composable
fun UnquietTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
