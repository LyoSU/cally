// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Dynamic (wallpaper) colours by default; the seed palette is used only when
 * [dynamicColor] is off. Edge-to-edge insets are set up in MainActivity.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CallrecTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors: ColorScheme = when {
        dynamicColor ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> fallbackDarkScheme()

        else -> fallbackLightScheme()
    }

    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        shapes = CallrecShapes,
        typography = CallrecTypography,
        content = content,
    )
}

// Every role is set explicitly: unset surface-container roles fall back to
// library defaults that don't match the seed palette.
private fun fallbackLightScheme() = lightColorScheme(
    primary = SeedColors.PrimaryLight,
    onPrimary = SeedColors.OnPrimaryLight,
    primaryContainer = SeedColors.PrimaryContainerLight,
    onPrimaryContainer = SeedColors.OnPrimaryContainerLight,
    secondary = SeedColors.SecondaryLight,
    onSecondary = SeedColors.OnSecondaryLight,
    secondaryContainer = SeedColors.SecondaryContainerLight,
    onSecondaryContainer = SeedColors.OnSecondaryContainerLight,
    tertiary = SeedColors.TertiaryLight,
    onTertiary = SeedColors.OnTertiaryLight,
    tertiaryContainer = SeedColors.TertiaryContainerLight,
    onTertiaryContainer = SeedColors.OnTertiaryContainerLight,
    error = SeedColors.ErrorLight,
    onError = SeedColors.OnErrorLight,
    errorContainer = SeedColors.ErrorContainerLight,
    onErrorContainer = SeedColors.OnErrorContainerLight,
    background = SeedColors.BackgroundLight,
    onBackground = SeedColors.OnBackgroundLight,
    surface = SeedColors.SurfaceLight,
    onSurface = SeedColors.OnSurfaceLight,
    surfaceVariant = SeedColors.SurfaceVariantLight,
    onSurfaceVariant = SeedColors.OnSurfaceVariantLight,
    surfaceTint = SeedColors.SurfaceTintLight,
    inverseSurface = SeedColors.InverseSurfaceLight,
    inverseOnSurface = SeedColors.InverseOnSurfaceLight,
    inversePrimary = SeedColors.InversePrimaryLight,
    outline = SeedColors.OutlineLight,
    outlineVariant = SeedColors.OutlineVariantLight,
    scrim = SeedColors.ScrimLight,
    surfaceBright = SeedColors.SurfaceBrightLight,
    surfaceDim = SeedColors.SurfaceDimLight,
    surfaceContainer = SeedColors.SurfaceContainerLight,
    surfaceContainerHigh = SeedColors.SurfaceContainerHighLight,
    surfaceContainerHighest = SeedColors.SurfaceContainerHighestLight,
    surfaceContainerLow = SeedColors.SurfaceContainerLowLight,
    surfaceContainerLowest = SeedColors.SurfaceContainerLowestLight,
)

private fun fallbackDarkScheme() = darkColorScheme(
    primary = SeedColors.PrimaryDark,
    onPrimary = SeedColors.OnPrimaryDark,
    primaryContainer = SeedColors.PrimaryContainerDark,
    onPrimaryContainer = SeedColors.OnPrimaryContainerDark,
    secondary = SeedColors.SecondaryDark,
    onSecondary = SeedColors.OnSecondaryDark,
    secondaryContainer = SeedColors.SecondaryContainerDark,
    onSecondaryContainer = SeedColors.OnSecondaryContainerDark,
    tertiary = SeedColors.TertiaryDark,
    onTertiary = SeedColors.OnTertiaryDark,
    tertiaryContainer = SeedColors.TertiaryContainerDark,
    onTertiaryContainer = SeedColors.OnTertiaryContainerDark,
    error = SeedColors.ErrorDark,
    onError = SeedColors.OnErrorDark,
    errorContainer = SeedColors.ErrorContainerDark,
    onErrorContainer = SeedColors.OnErrorContainerDark,
    background = SeedColors.BackgroundDark,
    onBackground = SeedColors.OnBackgroundDark,
    surface = SeedColors.SurfaceDark,
    onSurface = SeedColors.OnSurfaceDark,
    surfaceVariant = SeedColors.SurfaceVariantDark,
    onSurfaceVariant = SeedColors.OnSurfaceVariantDark,
    surfaceTint = SeedColors.SurfaceTintDark,
    inverseSurface = SeedColors.InverseSurfaceDark,
    inverseOnSurface = SeedColors.InverseOnSurfaceDark,
    inversePrimary = SeedColors.InversePrimaryDark,
    outline = SeedColors.OutlineDark,
    outlineVariant = SeedColors.OutlineVariantDark,
    scrim = SeedColors.ScrimDark,
    surfaceBright = SeedColors.SurfaceBrightDark,
    surfaceDim = SeedColors.SurfaceDimDark,
    surfaceContainer = SeedColors.SurfaceContainerDark,
    surfaceContainerHigh = SeedColors.SurfaceContainerHighDark,
    surfaceContainerHighest = SeedColors.SurfaceContainerHighestDark,
    surfaceContainerLow = SeedColors.SurfaceContainerLowDark,
    surfaceContainerLowest = SeedColors.SurfaceContainerLowestDark,
)
