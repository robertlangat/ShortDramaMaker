package com.shortdramamaker.ai.core.designsystem

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

object SdmColors {
    val MidnightBlack = Color(0xFF0D0D12)
    val ElectricPurple = Color(0xFF8B5CF6)
    val VibrantPink = Color(0xFFEC4899)
    val Cyan = Color(0xFF22D3EE)
    val White = Color(0xFFFFFFFF)
    val Card = Color(0xFF1C1C26)
    val CardElevated = Color(0xFF262634)
    val Muted = Color(0xFFA1A1B5)
    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
    val LightBackground = Color(0xFFF7F5FF)
    val LightCard = Color(0xFFFFFFFF)

    val PrimaryGradient = Brush.linearGradient(listOf(ElectricPurple, VibrantPink))
    val CoolGradient = Brush.linearGradient(listOf(ElectricPurple, Cyan))
}

private val DarkScheme = darkColorScheme(
    primary = SdmColors.ElectricPurple,
    onPrimary = SdmColors.White,
    secondary = SdmColors.VibrantPink,
    onSecondary = SdmColors.White,
    tertiary = SdmColors.Cyan,
    background = SdmColors.MidnightBlack,
    onBackground = SdmColors.White,
    surface = SdmColors.MidnightBlack,
    onSurface = SdmColors.White,
    surfaceVariant = SdmColors.Card,
    onSurfaceVariant = SdmColors.Muted,
    surfaceContainer = SdmColors.Card,
    surfaceContainerHigh = SdmColors.CardElevated,
    error = SdmColors.Error,
    outline = Color(0xFF3A3A4A),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF7C3AED),
    onPrimary = SdmColors.White,
    secondary = Color(0xFFDB2777),
    tertiary = Color(0xFF0891B2),
    background = SdmColors.LightBackground,
    onBackground = Color(0xFF15131F),
    surface = SdmColors.LightBackground,
    onSurface = Color(0xFF15131F),
    surfaceVariant = SdmColors.LightCard,
    onSurfaceVariant = Color(0xFF5B5870),
    surfaceContainer = SdmColors.LightCard,
    surfaceContainerHigh = Color(0xFFEDE9FE),
    outline = Color(0xFFD4D0E4),
)

private val Base = FontFamily.SansSerif

val SdmTypography = Typography(
    displaySmall = TextStyle(fontFamily = Base, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = Base, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Base, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Base, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Base, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Base, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Base, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = Base, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Base, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

val SdmShapes = Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
)

@Composable
fun SdmTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = SdmTypography,
        shapes = SdmShapes,
        content = content,
    )
}
