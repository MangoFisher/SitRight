package com.sitright.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SitRightColors = darkColorScheme(
    primary = Color(0xFF5B9BFF),
    onPrimary = Color(0xFF04162E),
    primaryContainer = Color(0xFF1C3658),
    onPrimaryContainer = Color(0xFFDCE9FF),
    secondary = Color(0xFF5AD1F0),
    onSecondary = Color(0xFF04212B),
    secondaryContainer = Color(0xFF123543),
    onSecondaryContainer = Color(0xFFD3F3FC),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF06210F),
    background = Color(0xFF0B1016),
    onBackground = Color(0xFFE8EDF4),
    surface = Color(0xFF121923),
    onSurface = Color(0xFFE8EDF4),
    surfaceVariant = Color(0xFF1A2330),
    onSurfaceVariant = Color(0xFF9AA8BA),
    surfaceContainerLowest = Color(0xFF0B1016),
    surfaceContainerLow = Color(0xFF101822),
    surfaceContainer = Color(0xFF141D28),
    surfaceContainerHigh = Color(0xFF1A2432),
    surfaceContainerHighest = Color(0xFF202B3A),
    outline = Color(0xFF3A4759),
    outlineVariant = Color(0xFF222D3B),
    error = Color(0xFFF87171),
    onError = Color(0xFF2A0707),
    errorContainer = Color(0xFF3B1515),
    onErrorContainer = Color(0xFFFECACA),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val BaseTypography = Typography()
private val AppTypography = BaseTypography.copy(
    headlineSmall = BaseTypography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp),
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    titleSmall = BaseTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyLarge = BaseTypography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = BaseTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
)

@Composable
fun SitRightTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SitRightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}