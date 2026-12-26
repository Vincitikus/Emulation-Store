package com.vincitikus.emulationstore.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colours taken from the app logo: deep violet night, cyan and magenta neon. */
object Neon {
    val Night = Color(0xFF0A0612)
    val Panel = Color(0xFF150D24)
    val PanelHigh = Color(0xFF211437)
    val Cyan = Color(0xFF22E5FF)
    val Magenta = Color(0xFFFF2BD6)
    val Violet = Color(0xFF8B5CF6)
    val Text = Color(0xFFF1ECFF)
    val TextDim = Color(0xFFA79BC4)
    val Success = Color(0xFF3DF5A0)
    val Error = Color(0xFFFF5470)

    val Stripe = Brush.horizontalGradient(listOf(Cyan, Magenta))
}

private val Scheme = darkColorScheme(
    primary = Neon.Cyan,
    onPrimary = Neon.Night,
    secondary = Neon.Magenta,
    onSecondary = Neon.Night,
    tertiary = Neon.Violet,
    background = Neon.Night,
    onBackground = Neon.Text,
    surface = Neon.Panel,
    onSurface = Neon.Text,
    surfaceVariant = Neon.PanelHigh,
    onSurfaceVariant = Neon.TextDim,
    surfaceContainer = Neon.Panel,
    surfaceContainerHigh = Neon.PanelHigh,
    surfaceContainerHighest = Neon.PanelHigh,
    error = Neon.Error,
    outline = Color(0xFF3B2A5C),
)

private val Base = Typography()
private val Display = FontFamily.SansSerif

private val AppTypography = Base.copy(
    headlineLarge = Base.headlineLarge.copy(fontFamily = Display, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp),
    headlineMedium = Base.headlineMedium.copy(fontFamily = Display, fontWeight = FontWeight.Bold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
)

val CaptionStyle = TextStyle(fontSize = 12.sp, color = Neon.TextDim)

@Composable
fun EmulationStoreTheme(textPercent: Int = 100, content: @Composable () -> Unit) {
    val typography = remember(textPercent) { AppTypography.scaled(textPercent.coerceIn(70, 160) / 100f) }
    MaterialTheme(colorScheme = Scheme, typography = typography) {
        // Screens draw straight onto the night background, so text defaults to the light colour.
        CompositionLocalProvider(LocalContentColor provides Neon.Text, content = content)
    }
}

/** Every text style of the app, larger or smaller by [factor]. Popups follow, since they read the same styles. */
private fun Typography.scaled(factor: Float): Typography {
    if (factor == 1f) return this
    fun TextStyle.sized() = copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
    return copy(
        displayLarge = displayLarge.sized(), displayMedium = displayMedium.sized(), displaySmall = displaySmall.sized(),
        headlineLarge = headlineLarge.sized(), headlineMedium = headlineMedium.sized(), headlineSmall = headlineSmall.sized(),
        titleLarge = titleLarge.sized(), titleMedium = titleMedium.sized(), titleSmall = titleSmall.sized(),
        bodyLarge = bodyLarge.sized(), bodyMedium = bodyMedium.sized(), bodySmall = bodySmall.sized(),
        labelLarge = labelLarge.sized(), labelMedium = labelMedium.sized(), labelSmall = labelSmall.sized(),
    )
}
