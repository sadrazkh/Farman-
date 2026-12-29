package app.farman.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farman.R

/*
 * Turquoise glaze on mist (light) or on night blue-green (dark). Saffron means one thing only: the microphone is open.
 * Pomegranate is for refusals and failures.
 */
private val Light = lightColorScheme(
    primary = Color(0xFF0B6470),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDE9E8),
    onPrimaryContainer = Color(0xFF05343B),
    inversePrimary = Color(0xFF6ED3D0),
    secondary = Color(0xFF456068),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDE9E9),
    onSecondaryContainer = Color(0xFF1C363D),
    tertiary = Color(0xFFF2B84B),
    onTertiary = Color(0xFF3A2600),
    tertiaryContainer = Color(0xFFFFE8BF),
    onTertiaryContainer = Color(0xFF4A3100),
    background = Color(0xFFEEF4F3),
    onBackground = Color(0xFF10262B),
    surface = Color(0xFFEEF4F3),
    onSurface = Color(0xFF10262B),
    surfaceVariant = Color(0xFFDFE9E8),
    onSurfaceVariant = Color(0xFF45595E),
    surfaceTint = Color(0xFF0B6470),
    inverseSurface = Color(0xFF1C3238),
    inverseOnSurface = Color(0xFFEAF3F2),
    error = Color(0xFFA31D3A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DCE0),
    onErrorContainer = Color(0xFF5A0A1C),
    outline = Color(0xFF6D8388),
    outlineVariant = Color(0xFFC5D4D4),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD6E1E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFDFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE3ECEB),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF6ED3D0),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF0F4A53),
    onPrimaryContainer = Color(0xFFC9F0EE),
    inversePrimary = Color(0xFF0B6470),
    secondary = Color(0xFFA9C4C8),
    onSecondary = Color(0xFF14323A),
    secondaryContainer = Color(0xFF1E3B43),
    onSecondaryContainer = Color(0xFFD3E6E8),
    tertiary = Color(0xFFF2B84B),
    onTertiary = Color(0xFF3A2600),
    tertiaryContainer = Color(0xFF553B05),
    onTertiaryContainer = Color(0xFFFFE3B0),
    background = Color(0xFF0A1B20),
    onBackground = Color(0xFFE2EFEE),
    surface = Color(0xFF0A1B20),
    onSurface = Color(0xFFE2EFEE),
    surfaceVariant = Color(0xFF1B3238),
    onSurfaceVariant = Color(0xFFA9BFC2),
    surfaceTint = Color(0xFF6ED3D0),
    inverseSurface = Color(0xFFE2EFEE),
    inverseOnSurface = Color(0xFF14282D),
    error = Color(0xFFFF9DAA),
    onError = Color(0xFF5B0A1C),
    errorContainer = Color(0xFF5E1828),
    onErrorContainer = Color(0xFFFFDADF),
    outline = Color(0xFF7D9599),
    outlineVariant = Color(0xFF2C464C),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF223B42),
    surfaceDim = Color(0xFF0A1B20),
    surfaceContainerLowest = Color(0xFF07151A),
    surfaceContainerLow = Color(0xFF0E2227),
    surfaceContainer = Color(0xFF12282E),
    surfaceContainerHigh = Color(0xFF183138),
    surfaceContainerHighest = Color(0xFF203B42),
)

private val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

/** Persian needs more line height than Latin; [LocaleList] makes TalkBack read the text with a Persian voice. */
private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = Vazirmatn,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    localeList = LocaleList("fa-IR"),
    textDirection = TextDirection.ContentOrRtl,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

private val Type = Typography(
    displayLarge = style(40, 60, FontWeight.Bold),
    displayMedium = style(34, 52, FontWeight.Bold),
    displaySmall = style(30, 46, FontWeight.Bold),
    headlineLarge = style(28, 44, FontWeight.Bold),
    headlineMedium = style(24, 38, FontWeight.Bold),
    headlineSmall = style(21, 34, FontWeight.Bold),
    titleLarge = style(19, 32, FontWeight.Bold),
    titleMedium = style(16, 28, FontWeight.Medium),
    titleSmall = style(14, 24, FontWeight.Medium),
    bodyLarge = style(16, 28),
    bodyMedium = style(14, 25),
    bodySmall = style(13, 22),
    labelLarge = style(15, 24, FontWeight.Medium),
    labelMedium = style(13, 22, FontWeight.Medium),
    labelSmall = style(12, 20, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** The interface is Persian and right to left whatever the phone's language is. */
@Composable
fun FarmanTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors: ColorScheme = if (dark) Dark else Light
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = colors, typography = Type, shapes = Corners) {
            CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
        }
    }
}
