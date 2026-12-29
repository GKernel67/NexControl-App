package com.nexcontrol.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.ThemeMode
import com.nexcontrol.core.model.ThemePalette
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Restrained corner radii: a tool, not a toy. */
internal val NexShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

/** When true, components skip non-essential animation (user setting or system "remove animations"). */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Whether the active theme is dark; terminal and SQL editors pick matching palettes. */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

@Composable
fun NexControlTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    themePalette: ThemePalette = ThemePalette.BLUE,
    dynamicColor: Boolean = false,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val context = LocalContext.current
    val baseColors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        themeMode == ThemeMode.AMOLED -> AmoledColors
        dark -> DarkColors
        else -> LightColors
    }.let { scheme ->
        if (themeMode == ThemeMode.AMOLED && dynamicColor) scheme.copy(background = AmoledColors.background, surface = AmoledColors.surface) else scheme
    }
    val accents = paletteAccents(themePalette)
    val colors = if (dark) baseColors.copy(
        primary = accents.dark.primary, onPrimary = accents.dark.onPrimary, primaryContainer = accents.dark.container,
        onPrimaryContainer = accents.dark.onContainer,
    ) else baseColors.copy(
        primary = accents.light.primary, onPrimary = Color.White, primaryContainer = accents.light.container,
        onPrimaryContainer = accents.light.onContainer,
    )
    CompositionLocalProvider(
        LocalStatusColors provides if (dark) DarkStatusColors else LightStatusColors,
        LocalReducedMotion provides reducedMotion,
        LocalIsDarkTheme provides dark,
        LocalKindColors provides if (dark) DarkKindColors else LightKindColors,
        LocalGradients provides remember(colors) { NexGradients.from(colors) },
    ) {
        MaterialTheme(colorScheme = colors, typography = NexTypography, shapes = NexShapes, content = content)
    }
}

object NexTheme {
    val status: StatusColors
        @Composable get() = LocalStatusColors.current

    /** Tonal container per connection kind. */
    val kind: KindColors
        @Composable get() = LocalKindColors.current

    /** The signature blue→teal accent: Home hero, primary FAB and onboarding only. */
    val gradients: NexGradients
        @Composable get() = LocalGradients.current
}

/** Primary accent tones of a [ThemePalette] for one brightness. */
@Immutable
data class AccentTones(val primary: Color, val onPrimary: Color, val container: Color, val onContainer: Color)

@Immutable
data class PaletteAccents(val light: AccentTones, val dark: AccentTones)

/** The accent tones each palette swaps in for the brand blue; also drawn as swatches in Settings. */
fun paletteAccents(palette: ThemePalette): PaletteAccents = when (palette) {
    ThemePalette.BLUE -> PaletteAccents(
        AccentTones(Color(0xFF2C5FCC), Color.White, Color(0xFFD9E2FF), Color(0xFF001A43)),
        AccentTones(Color(0xFFB0C6FF), Color(0xFF002E6B), Color(0xFF0B4396), Color(0xFFD9E2FF)),
    )
    ThemePalette.AMBER -> PaletteAccents(
        AccentTones(Color(0xFF805600), Color.White, Color(0xFFFFDEA6), Color(0xFF2A1A00)),
        AccentTones(Color(0xFFFFD27A), Color(0xFF442C00), Color(0xFF624000), Color(0xFFFFDEA6)),
    )
    ThemePalette.GREEN -> PaletteAccents(
        AccentTones(Color(0xFF356B30), Color.White, Color(0xFFBDF0B1), Color(0xFF092207)),
        AccentTones(Color(0xFFA1D397), Color(0xFF12380F), Color(0xFF1F521A), Color(0xFFBDF0B1)),
    )
    ThemePalette.VIOLET -> PaletteAccents(
        AccentTones(Color(0xFF6750A4), Color.White, Color(0xFFE9DDFF), Color(0xFF22005D)),
        AccentTones(Color(0xFFD0BCFF), Color(0xFF381E72), Color(0xFF4F378B), Color(0xFFE9DDFF)),
    )
}

/**
 * The one decorative flourish: a primary→secondary sweep (blue→teal with the default palette). [accent] is
 * for filled elements (primary FAB, onboarding mark), [subtle] for large backgrounds (Home hero).
 */
@Immutable
data class NexGradients(val accent: Brush, val subtle: Brush, val onAccent: Color) {
    companion object {
        fun from(scheme: ColorScheme) = NexGradients(
            accent = Brush.linearGradient(listOf(scheme.primary, scheme.secondary)),
            subtle = Brush.linearGradient(
                listOf(scheme.primaryContainer.copy(alpha = SUBTLE_ALPHA), scheme.secondaryContainer.copy(alpha = SUBTLE_ALPHA)),
            ),
            onAccent = scheme.onPrimary,
        )

        private const val SUBTLE_ALPHA = 0.55f
    }
}

val LocalGradients = staticCompositionLocalOf { NexGradients.from(LightColors) }

/** Spacing scale used across all screens. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** Minimum touch target (Material/WCAG guidance). */
    val touchTarget = 48.dp

    /** Max width for forms and reading content on large screens. */
    val maxContentWidth = 720.dp
}
