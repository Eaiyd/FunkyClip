package com.funkyclip.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object FunkyColors {
    val Background = Color(0xFF0D0E12)
    val Surface = Color(0xFF171920)
    val SurfaceVariant = Color(0xFF222530)
    val LogBackground = Color(0xFF0A0B0E)

    val Ember = Color(0xFFFF6D3F)
    val EmberDark = Color(0xFFE05225)
    val Cyan = Color(0xFF00E5FF)

    val Success = Color(0xFF2ECC71)
    val Warning = Color(0xFFF1C40F)
    val Error = Color(0xFFFF4D4D)

    val TextPrimary = Color(0xFFF4F5F7)
    val TextSecondary = Color(0xFF9CA3AF)
    val Divider = Color(0xFF2A2D3A)
}

private val FunkyDarkColorScheme = darkColorScheme(
    primary = FunkyColors.Ember,
    onPrimary = Color.White,
    primaryContainer = FunkyColors.Ember.copy(alpha = 0.18f),
    onPrimaryContainer = FunkyColors.Ember,
    secondary = FunkyColors.Cyan,
    onSecondary = Color(0xFF061518),
    background = FunkyColors.Background,
    onBackground = FunkyColors.TextPrimary,
    surface = FunkyColors.Surface,
    onSurface = FunkyColors.TextPrimary,
    surfaceVariant = FunkyColors.SurfaceVariant,
    onSurfaceVariant = FunkyColors.TextSecondary,
    error = FunkyColors.Error,
    onError = Color.White,
    outline = FunkyColors.Divider
)

private val FunkyShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

private val FunkyTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        color = FunkyColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = FunkyColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = FunkyColors.TextSecondary
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    )
)

val TabularStyle = TextStyle(
    fontFeatureSettings = "tnum"
)

@Composable
fun FunkyClipTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FunkyDarkColorScheme,
        typography = FunkyTypography,
        shapes = FunkyShapes,
        content = content
    )
}
