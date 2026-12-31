package com.voxleaf.reader.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = NightAccent,
    onPrimary = NightAccentInk,
    primaryContainer = NightHairline,
    onPrimaryContainer = NightInk,
    secondary = NightAccent,
    onSecondary = NightAccentInk,
    secondaryContainer = NightHairline,
    onSecondaryContainer = NightInk,
    tertiary = NightAccent,
    onTertiary = NightAccentInk,
    tertiaryContainer = NightSentenceTint,
    onTertiaryContainer = NightInk,
    background = Night,
    onBackground = NightInk,
    surface = Night,
    onSurface = NightInk,
    surfaceVariant = NightSurface,
    onSurfaceVariant = NightInkSecondary,
    outline = NightOutline,
    outlineVariant = NightHairline,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Night,
    surfaceContainerLow = NightSurface,
    surfaceContainer = NightSurface,
    surfaceContainerHigh = NightSurface,
    surfaceContainerHighest = NightHairline
)

private val LightColorScheme = lightColorScheme(
    primary = PaperAccent,
    onPrimary = PaperAccentInk,
    primaryContainer = PaperSubtle,
    onPrimaryContainer = PaperInk,
    secondary = PaperAccent,
    onSecondary = PaperAccentInk,
    secondaryContainer = PaperSubtle,
    onSecondaryContainer = PaperInk,
    tertiary = PaperAccent,
    onTertiary = PaperAccentInk,
    tertiaryContainer = PaperSentenceTint,
    onTertiaryContainer = PaperInk,
    background = Paper,
    onBackground = PaperInk,
    surface = Paper,
    onSurface = PaperInk,
    surfaceVariant = PaperSubtle,
    onSurfaceVariant = PaperInkSecondary,
    outline = PaperOutline,
    outlineVariant = PaperHairline,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = PaperSurface,
    surfaceContainerLow = PaperSurface,
    surfaceContainer = PaperSurface,
    surfaceContainerHigh = PaperSurface,
    surfaceContainerHighest = PaperHairline
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    SystemBarIcons(darkTheme)
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = VoxLeafShapes,
        content = content
    )
}

/**
 * Status and navigation bar icons follow the page behind them, not the phone's own dark setting.
 * Leaving a themed page (the reader) puts back what the surrounding theme had chosen.
 */
@Composable
private fun SystemBarIcons(darkTheme: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, darkTheme) {
        val window = view.context.findActivity()?.window
        if (window == null) {
            onDispose { }
        } else {
            val bars = WindowCompat.getInsetsController(window, view)
            val previousStatus = bars.isAppearanceLightStatusBars
            val previousNavigation = bars.isAppearanceLightNavigationBars
            bars.isAppearanceLightStatusBars = !darkTheme
            bars.isAppearanceLightNavigationBars = !darkTheme
            onDispose {
                bars.isAppearanceLightStatusBars = previousStatus
                bars.isAppearanceLightNavigationBars = previousNavigation
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
