package com.smfta.appsbuild.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val SmftaDarkColorScheme = darkColorScheme(
    primary = NeonOrange,
    onPrimary = GraphiteBlack,
    secondary = ElectricPurple,
    onSecondary = TextPrimary,
    tertiary = CyanBlue,
    background = GraphiteBlack,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = CardDark,
    onSurfaceVariant = TextSecondary,
    error = CrimsonError,
    outline = BorderSubtle
)

private val SmftaTypography = Typography(
    headlineLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextPrimary),
    headlineMedium = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary),
    bodyLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, color = TextPrimary),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = TextSecondary),
    labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = TextSecondary)
)

@Composable
fun SmftaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SmftaDarkColorScheme,
        typography = SmftaTypography,
        content = content
    )
}
