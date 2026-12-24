package com.devsstream.pos.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devsstream.pos.R

/*
 * The look of the app: colors, type scale and corner radii.
 * Hex values are written only in this file.
 */

/** The colors that Material's ColorScheme has no slot for. */
object PosColors {
    val successContainer = Color(0xFFE8F5E9)
    val onSuccessContainer = Color(0xFF1B5E20)
    val warningContainer = Color(0xFFFEF3C7)
    val onWarningContainer = Color(0xFF78350F)
    val hero = Color(0xFF453BD2)
    val onHero = Color.White
    val onHeroVariant = Color(0xFFE2DFFF)
}

private val colorScheme = lightColorScheme(
    primary = Color(0xFF453BD2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2DFFF),
    onPrimaryContainer = Color(0xFF1E00A5),
    secondary = Color(0xFF595896),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF2EFFF),
    onSecondaryContainer = Color(0xFF484683),
    tertiary = Color(0xFF6F2600),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBCD),
    onTertiaryContainer = Color(0xFF591D00),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color.White,
    onBackground = Color(0xFF1B1B23),
    surface = Color.White,
    onSurface = Color(0xFF1B1B23),
    onSurfaceVariant = Color(0xFF464555),
    outline = Color(0xFF777586),
    outlineVariant = Color(0xFFC7C4D7),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F2FF),
    surfaceContainer = Color(0xFFF0ECF9),
    surfaceContainerHigh = Color(0xFFEAE6F3),
    surfaceContainerHighest = Color(0xFFE4E1ED),
)

private val redHat = FontFamily(
    Font(R.font.red_hat_text_semibold, FontWeight.SemiBold),
    Font(R.font.red_hat_text_bold, FontWeight.Bold),
)
private val radioCanada = FontFamily(
    Font(R.font.radio_canada_big_regular, FontWeight.Normal),
    Font(R.font.radio_canada_big_semibold, FontWeight.SemiBold),
)

private fun style(family: FontFamily, weight: FontWeight, size: Int, line: Int, spacing: Double = 0.0) =
    TextStyle(fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

private val typography = Typography(
    displayLarge = style(redHat, FontWeight.Bold, 28, 34, -0.25),
    headlineLarge = style(redHat, FontWeight.Bold, 24, 30, -0.25),
    headlineMedium = style(redHat, FontWeight.Bold, 20, 26, -0.15),
    titleLarge = style(redHat, FontWeight.SemiBold, 18, 24),
    titleMedium = style(redHat, FontWeight.SemiBold, 16, 22),
    titleSmall = style(redHat, FontWeight.SemiBold, 15, 20),
    bodyLarge = style(radioCanada, FontWeight.Normal, 16, 24),
    bodyMedium = style(radioCanada, FontWeight.Normal, 14, 20),
    bodySmall = style(radioCanada, FontWeight.Normal, 12, 18, 0.1),
    labelLarge = style(radioCanada, FontWeight.SemiBold, 15, 20),
    labelMedium = style(radioCanada, FontWeight.SemiBold, 13, 18, 0.1),
    labelSmall = style(radioCanada, FontWeight.SemiBold, 11, 16, 0.2),
)

private val shapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

/** White only: the app looks the same when the phone is in dark mode. */
@Composable
fun PosTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme, shapes, typography, content)
