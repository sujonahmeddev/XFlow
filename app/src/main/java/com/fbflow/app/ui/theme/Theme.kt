package com.fbflow.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val XFlowDarkColorScheme =
  darkColorScheme(
    primary = AccentBlue,
    onPrimary = PrimaryTextWhite,
    primaryContainer = SecondarySurfaceDark,
    onPrimaryContainer = PrimaryTextWhite,
    secondary = SecondaryTextGray,
    onSecondary = AmoledBlack,
    secondaryContainer = SecondarySurfaceDark,
    onSecondaryContainer = PrimaryTextWhite,
    tertiary = SuccessGreen,
    onTertiary = PrimaryTextWhite,
    background = AmoledBlack,
    onBackground = PrimaryTextWhite,
    surface = SurfaceDark,
    onSurface = PrimaryTextWhite,
    surfaceVariant = SecondarySurfaceDark,
    onSurfaceVariant = SecondaryTextGray,
    surfaceContainerLowest = AmoledBlack,
    surfaceContainerLow = HeaderBackground,
    surfaceContainer = SurfaceDark,
    surfaceContainerHigh = SecondarySurfaceDark,
    outline = DividerSubtle,
    outlineVariant = DividerSubtle,
    error = ErrorRed,
    onError = PrimaryTextWhite,
  )

private val XFlowShapes =
  Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
  )

@Composable
fun XFlowTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = XFlowDarkColorScheme,
    typography = XFlowTypography,
    shapes = XFlowShapes,
    content = content,
  )
}
