package com.chanuka.fitch.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private fun scheme(c: TallyColors) = if (c.isDark) darkColorScheme(
    primary = c.ember, onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = c.iconTint, onPrimaryContainer = c.accent,
    secondary = c.soft, background = c.page, onBackground = c.ink,
    surface = c.page, onSurface = c.ink, surfaceVariant = c.iconTint, onSurfaceVariant = c.soft,
    surfaceContainerLowest = c.page, surfaceContainerLow = c.page, surfaceContainer = c.page,
    surfaceContainerHigh = c.page, surfaceContainerHighest = c.page,
    outline = c.soft, outlineVariant = c.hairline, error = Negative, tertiary = c.accent,
) else lightColorScheme(
    primary = c.ember, onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = c.iconTint, onPrimaryContainer = c.accent,
    secondary = c.soft, background = c.page, onBackground = c.ink,
    surface = c.page, onSurface = c.ink, surfaceVariant = c.iconTint, onSurfaceVariant = c.soft,
    surfaceContainerLowest = c.page, surfaceContainerLow = c.page, surfaceContainer = c.page,
    surfaceContainerHigh = c.page, surfaceContainerHighest = c.page,
    outline = c.soft, outlineVariant = c.hairline, error = Negative, tertiary = c.accent,
)

val TallyShapes = Shapes(
    small = RoundedCornerShape(13.dp),
    medium = RoundedCornerShape(17.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(27.dp),
)

/** True when the phone asks for less motion (Remove animations, or animation scale off). */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun FitchTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reduce = remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val colors = if (darkTheme) NightColors else DayColors
    CompositionLocalProvider(LocalTallyColors provides colors, LocalReduceMotion provides reduce) {
        val scheme = remember(darkTheme) { scheme(colors) }
        MaterialTheme(colorScheme = scheme, typography = TallyTypography, shapes = TallyShapes) {
            // Text with no colour of its own follows the theme, so it stays readable at night.
            CompositionLocalProvider(LocalContentColor provides colors.ink, content = content)
        }
    }
}

/** Shortcut for the design colours inside composables. */
val tc: TallyColors @Composable get() = LocalTallyColors.current
