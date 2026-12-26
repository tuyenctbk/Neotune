package com.easeaudio.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
fun TuneveTheme(
    content: @Composable () -> Unit
) {
    val animSpec = tween<androidx.compose.ui.graphics.Color>(durationMillis = 360, easing = FastOutSlowInEasing)
    val animatedPrimary by animateColorAsState(NeonCyan, animSpec, label = "theme_primary")
    val animatedSecondary by animateColorAsState(NeonPurple, animSpec, label = "theme_secondary")
    val animatedTertiary by animateColorAsState(NeonPink, animSpec, label = "theme_tertiary")
    val animatedBackground by animateColorAsState(DarkBackground, animSpec, label = "theme_background")
    val animatedSurface by animateColorAsState(DarkSurface, animSpec, label = "theme_surface")
    val animatedSurfaceVariant by animateColorAsState(DarkSurfaceVariant, animSpec, label = "theme_surface_variant")

    // App is always dark. Smooth color crossfade across theme studio presets.
    val colorScheme = darkColorScheme(
        primary = animatedPrimary,
        onPrimary = animatedBackground,
        primaryContainer = ActivePill,
        onPrimaryContainer = animatedPrimary,
        secondary = animatedSecondary,
        onSecondary = TextPrimary,
        tertiary = animatedTertiary,
        background = animatedBackground,
        onBackground = TextPrimary,
        surface = animatedSurface,
        onSurface = TextPrimary,
        surfaceVariant = animatedSurfaceVariant,
        onSurfaceVariant = TextSecondary,
        outline = CardBorder
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                // Always dark — light icon tints on bars
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

@Composable
fun EaseAudioTheme(content: @Composable () -> Unit) = TuneveTheme(content = content)

@Suppress("DEPRECATION")
@Composable
fun rememberIsTv(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) {
        val uiModeManager = context.getSystemService(android.content.Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        val isTvMode = uiModeManager?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
        val hasTvHardware = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEVISION)
        isTvMode || hasLeanback || hasTvHardware
    }
}
