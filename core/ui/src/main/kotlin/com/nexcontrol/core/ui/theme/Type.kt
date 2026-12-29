package com.nexcontrol.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nexcontrol.core.ui.R

/** Bundled JetBrains Mono (SIL OFL 1.1): clear 0/O and 1/l/I distinction for hosts, keys and SQL. */
val MonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

/**
 * Bundled Space Grotesk (SIL OFL 1.1, variable weight 300–700) for display, headline and screen titles only:
 * it gives the app its voice. Lists, forms and body copy stay on the system sans for legibility.
 */
val DisplayFontFamily = FontFamily(
    displayFont(FontWeight.Medium),
    displayFont(FontWeight.SemiBold),
    displayFont(FontWeight.Bold),
)

private fun displayFont(weight: FontWeight) = Font(
    R.font.space_grotesk,
    weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private val base = Typography()

private fun TextStyle.display(weight: FontWeight = FontWeight.SemiBold, tracking: Float) =
    copy(fontFamily = DisplayFontFamily, fontWeight = weight, letterSpacing = tracking.sp)

/*
 * Type roles. Display/headline/titleLarge: Space Grotesk with tightened tracking (large sizes read loose
 * otherwise). titleMedium/titleSmall: system sans SemiBold, used in rows and section headers. Body and
 * labels: Material defaults. Technical text uses [CodeTextStyle].
 */
internal val NexTypography = Typography(
    displayLarge = base.displayLarge.display(tracking = -1.0f),
    displayMedium = base.displayMedium.display(tracking = -0.75f),
    displaySmall = base.displaySmall.display(tracking = -0.5f),
    headlineLarge = base.headlineLarge.display(tracking = -0.5f),
    headlineMedium = base.headlineMedium.display(tracking = -0.4f),
    headlineSmall = base.headlineSmall.display(tracking = -0.25f),
    titleLarge = base.titleLarge.display(tracking = -0.15f),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge,
    bodyMedium = base.bodyMedium,
    bodySmall = base.bodySmall,
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium),
    labelSmall = base.labelSmall,
)

/** Monospace style for addresses, fingerprints and inline code. */
val CodeTextStyle = TextStyle(fontFamily = MonoFontFamily, fontSize = 13.sp, lineHeight = 18.sp)
