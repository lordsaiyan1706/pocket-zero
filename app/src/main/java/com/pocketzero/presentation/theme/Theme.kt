package com.pocketzero.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Monochrome palette. Red and green are reserved for money direction and a single accent. */
@Immutable
data class PzColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val divider: Color,
    /** Empty part of bars and tracks. */
    val track: Color,
    val expense: Color,
    val income: Color,
    val accent: Color,
    val isDark: Boolean,
)

val DarkPz = PzColors(
    background = Color(0xFF000000),
    surface = Color(0xFF0D0D0D),
    surfaceRaised = Color(0xFF1A1A1A),
    primary = Color(0xFFFFFFFF),
    secondary = Color(0xFF9A9A9A),
    tertiary = Color(0xFF5C5C5C),
    divider = Color(0xFF242424),
    track = Color(0xFF1C1C1C),
    expense = Color(0xFFE5484D),
    income = Color(0xFF4CC38A),
    accent = Color(0xFFFF4B4B),
    isDark = true,
)

val LightPz = PzColors(
    background = Color(0xFFF5F5F3),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFEDEDEA),
    primary = Color(0xFF000000),
    secondary = Color(0xFF6B6B6B),
    tertiary = Color(0xFFA3A3A3),
    divider = Color(0xFFDDDDDA),
    track = Color(0xFFE6E6E3),
    expense = Color(0xFFC6282E),
    income = Color(0xFF1F8A5B),
    accent = Color(0xFFFF4B4B),
    isDark = false,
)

@Immutable
data class PzType(
    /** Serif display for the hero figure and screen titles. */
    val hero: TextStyle,
    val display: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    /** Small uppercase caption. */
    val label: TextStyle,
    /** Tabular figures for amounts and times. */
    val mono: TextStyle,
    val monoLarge: TextStyle,
)

private val Serif = FontFamily.Serif
private val Sans = FontFamily.SansSerif

val DefaultPzType = PzType(
    hero = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Normal, fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-1).sp, fontFeatureSettings = "lnum, tnum"),
    display = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Normal, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp),
    title = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 22.sp),
    body = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    label = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.1.sp),
    mono = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum"),
    monoLarge = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Normal, fontSize = 24.sp, lineHeight = 28.sp, fontFeatureSettings = "lnum, tnum"),
)

object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 48.dp
    val screen = 20.dp
}

object Radii {
    val sm = 4.dp
    val md = 8.dp
    val pill = 100.dp
}

val LocalPzColors = staticCompositionLocalOf { DarkPz }
val LocalPzType = staticCompositionLocalOf { DefaultPzType }

object Pz {
    val colors: PzColors @Composable get() = LocalPzColors.current
    val type: PzType @Composable get() = LocalPzType.current
    val materials: PzMaterials @Composable get() = LocalPzMaterials.current
}

@Composable
fun PocketZeroTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (darkTheme) DarkPz else LightPz
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.background, secondary = c.secondary, onSecondary = c.background,
            background = c.background, onBackground = c.primary, surface = c.background, onSurface = c.primary,
            surfaceVariant = c.surfaceRaised, onSurfaceVariant = c.secondary, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surfaceRaised, surfaceContainerHighest = c.surfaceRaised, surfaceContainerLow = c.surface,
            outline = c.divider, outlineVariant = c.divider, error = c.expense, onError = c.primary,
            primaryContainer = c.surfaceRaised, onPrimaryContainer = c.primary, secondaryContainer = c.surfaceRaised,
            onSecondaryContainer = c.primary,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.surface, secondary = c.secondary, onSecondary = c.surface,
            background = c.background, onBackground = c.primary, surface = c.background, onSurface = c.primary,
            surfaceVariant = c.surfaceRaised, onSurfaceVariant = c.secondary, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surfaceRaised, surfaceContainerLow = c.surface,
            outline = c.divider, outlineVariant = c.divider, error = c.expense, onError = c.surface,
            primaryContainer = c.surfaceRaised, onPrimaryContainer = c.primary, secondaryContainer = c.surfaceRaised,
            onSecondaryContainer = c.primary,
        )
    }
    CompositionLocalProvider(LocalPzColors provides c, LocalPzType provides DefaultPzType, LocalPzMaterials provides if (darkTheme) DarkMaterials else LightMaterials) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
