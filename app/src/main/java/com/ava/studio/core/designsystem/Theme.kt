package com.ava.studio.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ava.studio.R

/**
 * AVA Design System — "Premium Modern Audio Studio".
 * Palette extracted from the official AVA concept (dark navy studio look).
 */
@Immutable
data class AvaColors(
    val background: Color,
    val panel: Color,
    val panel2: Color,
    val outline: Color,
    val text: Color,
    val muted: Color,
    val blue: Color,
    val cyan: Color,
    val violet: Color,
    val gold: Color,
    val green: Color,
    val red: Color,
    val orbGradient: List<Color>,
    val recordingOrbGradient: List<Color>,
    val isDark: Boolean
)

val DarkAvaColors = AvaColors(
    background = Color(0xFF071326),
    panel = Color(0xFF0D1D35),
    panel2 = Color(0xFF102541),
    outline = Color(0xFF1B3C61),
    text = Color(0xFFF4F8FF),
    muted = Color(0xFF91A8C4),
    blue = Color(0xFF168CFF),
    cyan = Color(0xFF16D9E7),
    violet = Color(0xFFA78BFA),
    gold = Color(0xFFFFBF47),
    green = Color(0xFF32D6A0),
    red = Color(0xFFFF4E69),
    orbGradient = listOf(Color(0xFF40C5FF), Color(0xFF0873E8), Color(0xFF06449E)),
    recordingOrbGradient = listOf(Color(0xFFFF8B8B), Color(0xFFE8335D), Color(0xFF941D4C)),
    isDark = true
)

val LightAvaColors = AvaColors(
    background = Color(0xFFEDF3FC),
    panel = Color(0xFFFFFFFF),
    panel2 = Color(0xFFF5F8FE),
    outline = Color(0xFFDCE6F3),
    text = Color(0xFF10213D),
    muted = Color(0xFF70819B),
    blue = Color(0xFF0B74E5),
    cyan = Color(0xFF0FB4C9),
    violet = Color(0xFF7C5CFF),
    gold = Color(0xFFEE9C24),
    green = Color(0xFF17A673),
    red = Color(0xFFE8335D),
    orbGradient = listOf(Color(0xFF40C5FF), Color(0xFF0873E8), Color(0xFF06449E)),
    recordingOrbGradient = listOf(Color(0xFFFF8B8B), Color(0xFFE8335D), Color(0xFF941D4C)),
    isDark = false
)

val LocalAvaColors = staticCompositionLocalOf { DarkAvaColors }

@Composable
fun avaColors(): AvaColors = LocalAvaColors.current

private val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold)
)

val AvaTypography = Typography(
    displayLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 52.sp),
    displayMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 44.sp),
    headlineLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 30.sp),
    headlineMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 25.sp),
    headlineSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 21.sp),
    titleLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Bold, fontSize = 19.sp),
    titleMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    titleSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 15.sp),
    bodyMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 13.5.sp),
    bodySmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Normal, fontSize = 11.5.sp),
    labelLarge = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontFamily = Vazirmatn, fontWeight = FontWeight.Medium, fontSize = 10.5.sp)
)

val AvaShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(25.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private fun AvaColors.toMaterial(): ColorScheme {
    val base = if (isDark) androidx.compose.material3.darkColorScheme()
    else androidx.compose.material3.lightColorScheme()
    return base.copy(
        primary = blue,
        onPrimary = Color.White,
        primaryContainer = blue.copy(alpha = 0.18f),
        onPrimaryContainer = if (isDark) Color(0xFFBFE0FF) else Color(0xFF063D77),
        secondary = cyan,
        onSecondary = Color(0xFF05202A),
        secondaryContainer = cyan.copy(alpha = 0.16f),
        onSecondaryContainer = if (isDark) Color(0xFFBDF4FF) else Color(0xFF04424A),
        tertiary = violet,
        onTertiary = Color(0xFF180A3A),
        tertiaryContainer = violet.copy(alpha = 0.16f),
        onTertiaryContainer = if (isDark) Color(0xFFE3DBFF) else Color(0xFF2D1660),
        background = background,
        onBackground = text,
        surface = panel,
        onSurface = text,
        surfaceVariant = panel2,
        onSurfaceVariant = muted,
        outline = outline,
        outlineVariant = outline.copy(alpha = 0.6f),
        error = red,
        onError = Color.White,
        errorContainer = red.copy(alpha = 0.16f),
        onErrorContainer = if (isDark) Color(0xFFFFC2CD) else Color(0xFF5C0A1E),
        inverseSurface = text,
        inverseOnSurface = background,
        surfaceDim = background,
        surfaceBright = panel,
        surfaceContainerLowest = panel2,
        surfaceContainerLow = panel,
        surfaceContainer = panel,
        surfaceContainerHigh = panel,
        surfaceContainerHighest = panel2,
        surfaceTint = blue,
        scrim = Color.Black.copy(alpha = 0.55f)
    )
}

@Composable
fun AvaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val avaColors = if (darkTheme) DarkAvaColors else LightAvaColors
    CompositionLocalProvider(LocalAvaColors provides avaColors) {
        MaterialTheme(
            colorScheme = avaColors.toMaterial(),
            typography = AvaTypography,
            shapes = AvaShapes
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                content()
            }
        }
    }
}
