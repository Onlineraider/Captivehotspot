package com.onlineraider.captivehotspot.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

// Fallback "Coral" scheme, used when dynamic color (Android 12+) is unavailable.
private val CoralLight = lightColorScheme(
    primary = Color(0xFF984061),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFD9E2),
    onPrimaryContainer = Color(0xFF3E001D),
    secondary = Color(0xFF74575F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF6DDE4),
    onSecondaryContainer = Color(0xFF31101D),
    tertiary = Color(0xFF7C5635),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBCA),
    onTertiaryContainer = Color(0xFF2C1600),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFFFF8F8),
    onBackground = Color(0xFF201A1B),
    surface = Color(0xFFFFF8F8),
    onSurface = Color(0xFF201A1B),
    surfaceVariant = Color(0xFFF2DDE1),
    onSurfaceVariant = Color(0xFF524346),
    outline = Color(0xFF847377),
    outlineVariant = Color(0xFFD5C2C6),
    inverseSurface = Color(0xFF352F30),
    inverseOnSurface = Color(0xFFFAEEEF),
    inversePrimary = Color(0xFFFFB0C8),
    surfaceTint = Color(0xFF984061),
    surfaceDim = Color(0xFFE3D7D9),
    surfaceBright = Color(0xFFFFF8F8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFCF0F2),
    surfaceContainer = Color(0xFFF6EBED),
    surfaceContainerHigh = Color(0xFFF3E5E9),
    surfaceContainerHighest = Color(0xFFEEE0E3),
)

private val CoralDark = darkColorScheme(
    primary = Color(0xFFFEB1C9),
    onPrimary = Color(0xFF620833),
    primaryContainer = Color(0xFF7D2649),
    onPrimaryContainer = Color(0xFFFED9E4),
    secondary = Color(0xFFDFBEC7),
    onSecondary = Color(0xFF43292F),
    secondaryContainer = Color(0xFF5B3F48),
    onSecondaryContainer = Color(0xFFFCDAE3),
    tertiary = Color(0xFFEABFA0),
    onTertiary = Color(0xFF452A1A),
    tertiaryContainer = Color(0xFF5E402C),
    onTertiaryContainer = Color(0xFFFFDBC6),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF181213),
    onBackground = Color(0xFFE8E1E3),
    surface = Color(0xFF181213),
    onSurface = Color(0xFFE8E1E3),
    surfaceVariant = Color(0xFF524346),
    onSurfaceVariant = Color(0xFFD4C2C7),
    outline = Color(0xFF9D8D91),
    outlineVariant = Color(0xFF514347),
    inverseSurface = Color(0xFFE8E1E3),
    inverseOnSurface = Color(0xFF352F30),
    inversePrimary = Color(0xFF984061),
    surfaceTint = Color(0xFFFEB1C9),
    surfaceDim = Color(0xFF181213),
    surfaceBright = Color(0xFF3F373A),
    surfaceContainerLowest = Color(0xFF130D0E),
    surfaceContainerLow = Color(0xFF201A1C),
    surfaceContainer = Color(0xFF241E20),
    surfaceContainerHigh = Color(0xFF2E282A),
    surfaceContainerHighest = Color(0xFF393335),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CaptiveTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> CoralDark
        else -> CoralLight
    }
    // Roboto is the Android system default sans-serif; the standard M3 weights apply.
    val base = Typography()
    val typography = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = FontFamily.SansSerif),
        displayMedium = base.displayMedium.copy(fontFamily = FontFamily.SansSerif),
        displaySmall = base.displaySmall.copy(fontFamily = FontFamily.SansSerif),
        headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.SansSerif),
        headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.SansSerif),
        headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.SansSerif),
        titleLarge = base.titleLarge.copy(fontFamily = FontFamily.SansSerif),
        titleMedium = base.titleMedium.copy(fontFamily = FontFamily.SansSerif),
        titleSmall = base.titleSmall.copy(fontFamily = FontFamily.SansSerif),
        bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.SansSerif),
        bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.SansSerif),
        bodySmall = base.bodySmall.copy(fontFamily = FontFamily.SansSerif),
        labelLarge = base.labelLarge.copy(fontFamily = FontFamily.SansSerif),
        labelMedium = base.labelMedium.copy(fontFamily = FontFamily.SansSerif),
        labelSmall = base.labelSmall.copy(fontFamily = FontFamily.SansSerif),
    )
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        shapes = AppShapes,
        typography = typography,
        content = content,
    )
}
