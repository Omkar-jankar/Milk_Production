package com.omkar.dairy.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.ThemeMode

object OmkarColors {
    val TealPrimary = Color(0xFF0D7377)
    val TealDark = Color(0xFF095356)
    val TealAccent = Color(0xFF14919B)
    val NavyInk = Color(0xFF0F2942)
    val NavyMuted = Color(0xFF475E75)
    val MintSurface = Color(0xFFE6F4F1)
    val MintSoftBackground = Color(0xFFF6FAF9)
    val PureWhite = Color(0xFFFFFFFF)
    val PureBlack = Color(0xFF000000)
    val DividerStroke = Color(0xFFD8E6E3)

    val CowCardBg = Color(0xFFFFF8EC)
    val CowAccent = Color(0xFFC27803)
    val BuffaloCardBg = Color(0xFFEFF6FF)
    val BuffaloAccent = Color(0xFF1E4E8C)

    val SuccessGreen = Color(0xFF15803D)
    val SuccessBg = Color(0xFFDCFCE7)
    val WarningAmber = Color(0xFFB45309)
    val WarningBg = Color(0xFFFEF3C7)
    val ErrorRed = Color(0xFFB91C1C)
    val ErrorBg = Color(0xFFFEE2E2)
    val VariationNormalBlack = Color(0xFF111827)
    val VariationNormalBg = Color(0xFFF3F4F6)
}

private val LightColors = lightColorScheme(
    primary = OmkarColors.TealPrimary,
    onPrimary = OmkarColors.PureWhite,
    primaryContainer = OmkarColors.MintSurface,
    onPrimaryContainer = OmkarColors.NavyInk,
    secondary = OmkarColors.TealAccent,
    onSecondary = OmkarColors.PureWhite,
    secondaryContainer = OmkarColors.MintSurface,
    onSecondaryContainer = OmkarColors.TealDark,
    tertiary = OmkarColors.NavyInk,
    onTertiary = OmkarColors.PureWhite,
    background = OmkarColors.PureWhite,
    onBackground = OmkarColors.PureBlack,
    surface = OmkarColors.PureWhite,
    onSurface = OmkarColors.PureBlack,
    surfaceVariant = OmkarColors.MintSoftBackground,
    onSurfaceVariant = Color(0xFF334155),
    outline = OmkarColors.DividerStroke,
    error = OmkarColors.ErrorRed,
    onError = OmkarColors.PureWhite,
    errorContainer = OmkarColors.ErrorBg,
    onErrorContainer = OmkarColors.ErrorRed
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4DB6AC),
    onPrimary = Color(0xFF002527),
    primaryContainer = Color(0xFF0F4C50),
    onPrimaryContainer = Color(0xFFD5F2EE),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF002527),
    secondaryContainer = Color(0xFF173A3D),
    onSecondaryContainer = Color(0xFFD5F2EE),
    tertiary = Color(0xFF93C5FD),
    onTertiary = Color(0xFF0B1F33),
    background = Color(0xFF0D1518),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF131E22),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1A282D),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF2B4147),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

private val PlusJakartaFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal)
)

private val NotoDevanagariFontFamily = FontFamily(
    Font(R.font.noto_sans_devanagari, FontWeight.Normal)
)

private fun buildTypography(fontFamily: FontFamily) = Typography(
    headlineMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private val OmkarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun OmkarDairyTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    language: AppLanguage = AppLanguage.MARATHI,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (useDark) DarkColors else LightColors
    val activeFont = when (language) {
        AppLanguage.MARATHI -> NotoDevanagariFontFamily
        AppLanguage.ENGLISH -> PlusJakartaFontFamily
    }

    MaterialTheme(
        colorScheme = colors,
        typography = buildTypography(activeFont),
        shapes = OmkarShapes,
        content = content
    )
}
