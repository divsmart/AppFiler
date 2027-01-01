// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** AppFiler's accent: always with [AccentInk] on it, and never as text or a lone icon on a light background. */
internal val Accent = Color(0xFF79FF79)

/** The dark green that goes with [Accent]. */
internal val AccentInk = Color(0xFF10240F)

// Both schemes set every role, so no Material default shows anywhere (a JVM
// test checks that, and the contrast). What the roles mean here:
//
// - primaryContainer: the solid green of filled buttons and hint bars, the
//   same in both themes.
// - primary: the accent where it must be readable on the page (text buttons,
//   checkboxes, the cursor, a focused field): dark green in light, bright
//   green in dark.
// - secondaryContainer: the quiet green tint of "on" chips and selected rows.
// - inversePrimary: a snackbar's button. A snackbar is dark in the light
//   theme and light in the dark one, so it's the other way round.
// - the surfaces: greys with no tint.

internal val LightColors = lightColorScheme(
    primary = AccentInk,
    onPrimary = Accent,
    primaryContainer = Accent,
    onPrimaryContainer = AccentInk,
    inversePrimary = Accent,
    secondary = AccentInk,
    onSecondary = Accent,
    secondaryContainer = Color(0xFFD8F0D8),
    onSecondaryContainer = AccentInk,
    tertiary = AccentInk,
    onTertiary = Accent,
    tertiaryContainer = Color(0xFFD8F0D8),
    onTertiaryContainer = AccentInk,
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF1B1B1B),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF1B1B1B),
    surfaceVariant = Color(0xFFE4E4E4),
    onSurfaceVariant = Color(0xFF474747),
    surfaceTint = Color(0xFFFAFAFA),
    inverseSurface = Color(0xFF2E2E2E),
    inverseOnSurface = Color(0xFFF2F2F2),
    error = Color(0xFFB3201A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410000),
    outline = Color(0xFF707070),
    outlineVariant = Color(0xFFC6C6C6),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFAFAFA),
    surfaceDim = Color(0xFFDADADA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F5F5),
    surfaceContainer = Color(0xFFF0F0F0),
    surfaceContainerHigh = Color(0xFFEAEAEA),
    surfaceContainerHighest = Color(0xFFE4E4E4),
    primaryFixed = Accent,
    primaryFixedDim = Accent,
    onPrimaryFixed = AccentInk,
    onPrimaryFixedVariant = AccentInk,
    secondaryFixed = Color(0xFFD8F0D8),
    secondaryFixedDim = Color(0xFFD8F0D8),
    onSecondaryFixed = AccentInk,
    onSecondaryFixedVariant = AccentInk,
    tertiaryFixed = Color(0xFFD8F0D8),
    tertiaryFixedDim = Color(0xFFD8F0D8),
    onTertiaryFixed = AccentInk,
    onTertiaryFixedVariant = AccentInk,
)

internal val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = AccentInk,
    primaryContainer = Accent,
    onPrimaryContainer = AccentInk,
    inversePrimary = AccentInk,
    secondary = Accent,
    onSecondary = AccentInk,
    secondaryContainer = Color(0xFF29422A),
    onSecondaryContainer = Color(0xFFD8F5D8),
    tertiary = Accent,
    onTertiary = AccentInk,
    tertiaryContainer = Color(0xFF29422A),
    onTertiaryContainer = Color(0xFFD8F5D8),
    background = Color(0xFF1A1A1A),
    onBackground = Color(0xFFE8E8E8),
    surface = Color(0xFF1A1A1A),
    onSurface = Color(0xFFE8E8E8),
    surfaceVariant = Color(0xFF343434),
    onSurfaceVariant = Color(0xFFC4C4C4),
    surfaceTint = Color(0xFF1A1A1A),
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF1B1B1B),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5C0A06),
    errorContainer = Color(0xFF5C1A16),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF949494),
    outlineVariant = Color(0xFF4A4A4A),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3A3A3A),
    surfaceDim = Color(0xFF1A1A1A),
    surfaceContainerLowest = Color(0xFF121212),
    surfaceContainerLow = Color(0xFF202020),
    surfaceContainer = Color(0xFF242424),
    surfaceContainerHigh = Color(0xFF2C2C2C),
    surfaceContainerHighest = Color(0xFF343434),
    primaryFixed = Accent,
    primaryFixedDim = Accent,
    onPrimaryFixed = AccentInk,
    onPrimaryFixedVariant = AccentInk,
    secondaryFixed = Color(0xFFD8F0D8),
    secondaryFixedDim = Color(0xFFD8F0D8),
    onSecondaryFixed = AccentInk,
    onSecondaryFixedVariant = AccentInk,
    tertiaryFixed = Color(0xFFD8F0D8),
    tertiaryFixedDim = Color(0xFFD8F0D8),
    onTertiaryFixed = AccentInk,
    onTertiaryFixedVariant = AccentInk,
)

/**
 * The guide's cards: charcoal with green text in both themes, so they never
 * look like a button, which is solid green. No Material role is the same in
 * both, so they have their own colours. [outline] is null where the
 * charcoal stands out by itself.
 */
@Immutable
internal data class GuideCardColors(
    val container: Color,
    /** The title, icon, step count and "Skip for now". */
    val content: Color,
    /** Any smaller text. */
    val smallText: Color,
    val outline: Color?,
)

internal val LightGuideCard =
    GuideCardColors(container = Color(0xFF242424), content = Accent, smallText = Color(0xFFC4C4C4), outline = null)

internal val DarkGuideCard = LightGuideCard.copy(outline = Accent)

internal val LocalGuideCardColors = staticCompositionLocalOf { LightGuideCard }

/** Behind selected text: lighter than Material's 40%, which leaves the text too faint in dark. */
internal const val SELECTED_TEXT_ALPHA = 0.25f

/**
 * AppFiler's own colours, the same on every Android version: never the
 * wallpaper's (DESIGN.md, "Look and feel"). Light or dark follows the system.
 */
@Composable
fun AppFilerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) DarkColors else LightColors
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalTextSelectionColors provides
                TextSelectionColors(colors.primary, colors.primary.copy(alpha = SELECTED_TEXT_ALPHA)),
            LocalGuideCardColors provides if (dark) DarkGuideCard else LightGuideCard,
            content = content,
        )
    }
}
