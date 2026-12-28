package com.fbflow.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val FBFlowLightColorScheme =
  lightColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7F3FF),
    onPrimaryContainer = AccentBlue,
    secondary = SecondaryTextGray,
    onSecondary = Color.White,
    secondaryContainer = SecondarySurfaceDark,
    onSecondaryContainer = PrimaryTextWhite,
    tertiary = SuccessGreen,
    onTertiary = Color.White,
    background = AmoledBlack,
    onBackground = PrimaryTextWhite,
    surface = SurfaceDark,
    onSurface = PrimaryTextWhite,
    surfaceVariant = SecondarySurfaceDark,
    onSurfaceVariant = SecondaryTextGray,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = HeaderBackground,
    surfaceContainer = SurfaceDark,
    surfaceContainerHigh = SecondarySurfaceDark,
    outline = DividerSubtle,
    outlineVariant = DividerSubtle,
    error = ErrorRed,
    onError = Color.White,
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
    colorScheme = FBFlowLightColorScheme,
    typography = XFlowTypography,
    shapes = XFlowShapes,
    content = content,
  )
}
