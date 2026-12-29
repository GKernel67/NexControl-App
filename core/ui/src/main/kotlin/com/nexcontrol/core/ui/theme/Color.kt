package com.nexcontrol.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.nexcontrol.core.model.ConnectionKind

/*
 * NexControl palette: a calm "signal blue" primary on neutral graphite surfaces. Saturated colour is
 * reserved for state (online, warning, production) so it carries meaning instead of decoration.
 */
internal object Palette {
    val Blue10 = Color(0xFF001A43)
    val Blue20 = Color(0xFF002E6B)
    val Blue30 = Color(0xFF0B4396)
    val Blue40 = Color(0xFF2C5FCC)
    val Blue80 = Color(0xFFB0C6FF)
    val Blue90 = Color(0xFFD9E2FF)

    val Teal30 = Color(0xFF005048)
    val Teal40 = Color(0xFF006B60)
    val Teal80 = Color(0xFF6ED8C7)
    val Teal90 = Color(0xFF9EF2E1)

    val Graphite0 = Color(0xFF000000)
    val Graphite4 = Color(0xFF0B0D11)
    val Graphite6 = Color(0xFF0F1217)
    val Graphite10 = Color(0xFF161A21)
    val Graphite12 = Color(0xFF1B2029)
    val Graphite17 = Color(0xFF232935)
    val Graphite22 = Color(0xFF2D3442)
    val Graphite30 = Color(0xFF414A5B)
    val Graphite50 = Color(0xFF6B7487)
    val Graphite60 = Color(0xFF8790A3)
    val Graphite80 = Color(0xFFC1C7D3)
    val Graphite90 = Color(0xFFDDE2EC)
    val Graphite95 = Color(0xFFEDF0F6)
    val Graphite98 = Color(0xFFF7F8FB)
    val White = Color(0xFFFFFFFF)

    val Red40 = Color(0xFFBA1A1A)
    val Red80 = Color(0xFFFFB4AB)
    val Red90 = Color(0xFFFFDAD6)
    val Red10 = Color(0xFF410002)
    val Red30 = Color(0xFF93000A)
}

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Palette.Blue40,
    onPrimary = Palette.White,
    primaryContainer = Palette.Blue90,
    onPrimaryContainer = Palette.Blue10,
    secondary = Palette.Teal40,
    onSecondary = Palette.White,
    secondaryContainer = Palette.Teal90,
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFF6B5778),
    background = Palette.Graphite98,
    onBackground = Palette.Graphite10,
    surface = Palette.Graphite98,
    onSurface = Palette.Graphite10,
    surfaceVariant = Palette.Graphite90,
    onSurfaceVariant = Palette.Graphite30,
    surfaceBright = Palette.Graphite98,
    surfaceDim = Color(0xFFD8DCE4),
    surfaceContainerLowest = Palette.White,
    surfaceContainerLow = Color(0xFFF2F4F8),
    surfaceContainer = Palette.Graphite95,
    surfaceContainerHigh = Color(0xFFE7EAF1),
    surfaceContainerHighest = Palette.Graphite90,
    outline = Palette.Graphite50,
    outlineVariant = Palette.Graphite80,
    error = Palette.Red40,
    onError = Palette.White,
    errorContainer = Palette.Red90,
    onErrorContainer = Palette.Red10,
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Palette.Blue80,
    onPrimary = Palette.Blue20,
    primaryContainer = Palette.Blue30,
    onPrimaryContainer = Palette.Blue90,
    secondary = Palette.Teal80,
    onSecondary = Color(0xFF003731),
    secondaryContainer = Palette.Teal30,
    onSecondaryContainer = Palette.Teal90,
    tertiary = Color(0xFFD8BEE4),
    background = Palette.Graphite6,
    onBackground = Palette.Graphite90,
    surface = Palette.Graphite6,
    onSurface = Palette.Graphite90,
    surfaceVariant = Palette.Graphite22,
    onSurfaceVariant = Palette.Graphite80,
    surfaceBright = Color(0xFF353B48),
    surfaceDim = Palette.Graphite6,
    surfaceContainerLowest = Palette.Graphite4,
    surfaceContainerLow = Palette.Graphite10,
    surfaceContainer = Palette.Graphite12,
    surfaceContainerHigh = Palette.Graphite17,
    surfaceContainerHighest = Palette.Graphite22,
    outline = Palette.Graphite60,
    outlineVariant = Palette.Graphite30,
    error = Palette.Red80,
    onError = Color(0xFF690005),
    errorContainer = Palette.Red30,
    onErrorContainer = Palette.Red90,
)

/** True-black variant for OLED panels: saves power and maximises contrast for terminal work. */
internal val AmoledColors: ColorScheme = DarkColors.copy(
    background = Palette.Graphite0,
    surface = Palette.Graphite0,
    surfaceDim = Palette.Graphite0,
    surfaceBright = Palette.Graphite17,
    surfaceContainerLowest = Palette.Graphite0,
    surfaceContainerLow = Palette.Graphite4,
    surfaceContainer = Palette.Graphite6,
    surfaceContainerHigh = Palette.Graphite10,
    surfaceContainerHighest = Palette.Graphite12,
)

/** Semantic status colours. Always paired with an icon/shape and text; never the only signal. */
@Immutable
data class StatusColors(
    val online: Color,
    val offline: Color,
    val warning: Color,
    val error: Color,
    val busy: Color,
    val production: Color,
    val staging: Color,
    val development: Color,
)

internal val LightStatusColors = StatusColors(
    online = Color(0xFF1B7F4A),
    offline = Color(0xFF6B7487),
    warning = Color(0xFF9A5B00),
    error = Color(0xFFBA1A1A),
    busy = Color(0xFF2C5FCC),
    production = Color(0xFFB3261E),
    staging = Color(0xFF9A5B00),
    development = Color(0xFF1B7F4A),
)

internal val DarkStatusColors = StatusColors(
    online = Color(0xFF5DDB98),
    offline = Color(0xFF8790A3),
    warning = Color(0xFFFFB95C),
    error = Color(0xFFFFB4AB),
    busy = Color(0xFFB0C6FF),
    production = Color(0xFFFF8A80),
    staging = Color(0xFFFFB95C),
    development = Color(0xFF5DDB98),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }

/** A tonal container and the colour drawn on it. */
@Immutable
data class Tone(val container: Color, val content: Color)

/**
 * One distinct tonal container per connection kind, so SSH, RDP, databases, IoT hubs and web pages can be told
 * apart at a glance in lists. Always shown together with the kind's icon and name, never as the only cue.
 */
@Immutable
data class KindColors(val ssh: Tone, val rdp: Tone, val database: Tone, val iotHub: Tone, val web: Tone) {
    fun of(kind: ConnectionKind): Tone = when (kind) {
        ConnectionKind.SSH -> ssh
        ConnectionKind.RDP -> rdp
        ConnectionKind.DATABASE -> database
        ConnectionKind.IOT_HUB -> iotHub
        ConnectionKind.WEB -> web
    }
}

internal val LightKindColors = KindColors(
    ssh = Tone(Color(0xFFC6EEDD), Color(0xFF00513F)),
    rdp = Tone(Color(0xFFDCE4FF), Color(0xFF1B4396)),
    database = Tone(Color(0xFFFFE1B6), Color(0xFF5E3F00)),
    iotHub = Tone(Color(0xFFEBDDFF), Color(0xFF4A2F86)),
    web = Tone(Color(0xFFCCEAF6), Color(0xFF004E63)),
)

internal val DarkKindColors = KindColors(
    ssh = Tone(Color(0xFF0D4A3C), Color(0xFFA9EFD3)),
    rdp = Tone(Color(0xFF203D7A), Color(0xFFD9E2FF)),
    database = Tone(Color(0xFF553900), Color(0xFFFFDCA8)),
    iotHub = Tone(Color(0xFF45307A), Color(0xFFEBDDFF)),
    web = Tone(Color(0xFF0B475A), Color(0xFFBDE9FA)),
)

val LocalKindColors = staticCompositionLocalOf { LightKindColors }
