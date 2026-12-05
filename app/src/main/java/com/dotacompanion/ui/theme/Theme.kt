package com.dotacompanion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val DotaBlack = Color(0xFF0B0B0D)
val DotaPanel = Color(0xFF16131A)
val DotaPanelElevated = Color(0xFF1E1824)
val DotaCrimson = Color(0xFFB91C1C)
val DotaCrimsonSoft = Color(0xFF7F1D1D)
val DotaGold = Color(0xFFC9A227)
val DotaCream = Color(0xFFE8DCC8)
val DotaMuted = Color(0xFF9A9085)
val DotaRadiant = Color(0xFF3D9B5F)
val DotaDire = Color(0xFFC23B3B)

private val DarkColors = darkColorScheme(
    primary = DotaCrimson,
    onPrimary = DotaCream,
    secondary = DotaGold,
    onSecondary = DotaBlack,
    background = DotaBlack,
    onBackground = DotaCream,
    surface = DotaPanel,
    onSurface = DotaCream,
    surfaceVariant = DotaPanelElevated,
    onSurfaceVariant = DotaMuted,
    outline = DotaCrimsonSoft,
)

private val AppTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        color = DotaCream,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        color = DotaCream,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        color = DotaCream,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        color = DotaCream,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        color = DotaCream,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        color = DotaMuted,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        color = DotaGold,
    ),
)

val DotaBackgroundBrush = Brush.verticalGradient(
    colors = listOf(Color(0xFF1A0A0C), DotaBlack, Color(0xFF0D1018)),
)

@Composable
fun DotaCompanionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = AppTypography,
        content = content,
    )
}
