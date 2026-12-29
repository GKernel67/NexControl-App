package com.nexcontrol.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.ThemeMode
import com.nexcontrol.core.model.ThemePalette
import com.nexcontrol.core.ui.theme.AmoledColors
import com.nexcontrol.core.ui.theme.DarkColors
import com.nexcontrol.core.ui.theme.LightColors
import com.nexcontrol.core.ui.theme.LocalIsDarkTheme
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.theme.paletteAccents

/**
 * Up to four mutually exclusive options shown as equal cards with a visual [preview] each, e.g. theme modes.
 * A radio group for TalkBack; the selected card gets a primary border and check.
 */
@Composable
fun <T> ChoiceCards(
    label: String?,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable (T) -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (label != null) Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Cards are as tall as the tallest one, whichever labels wrap.
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (isSelected) {
                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option) }),
                ) {
                    Column(
                        Modifier.padding(Spacing.sm).heightIn(min = Spacing.touchTarget),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Box(Modifier.fillMaxWidth().height(PREVIEW_HEIGHT).clip(MaterialTheme.shapes.medium)) { preview(option) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                            if (isSelected) Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(optionLabel(option), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

/** A miniature screen in the colours of [mode]; "system" is split diagonally between light and dark. */
@Composable
fun ThemeModeSwatch(mode: ThemeMode, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        when (mode) {
            ThemeMode.LIGHT -> drawMiniScreen(LightColors)
            ThemeMode.DARK -> drawMiniScreen(DarkColors)
            ThemeMode.AMOLED -> drawMiniScreen(AmoledColors)
            ThemeMode.SYSTEM -> {
                drawMiniScreen(LightColors)
                val darkHalf = Path().apply {
                    moveTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                clipPath(darkHalf) { drawMiniScreen(DarkColors) }
            }
        }
    }
}

private fun DrawScope.drawMiniScreen(scheme: ColorScheme) {
    val pad = 6.dp.toPx()
    val radius = CornerRadius(3.dp.toPx())
    drawRect(scheme.background)
    drawRoundRect(scheme.surfaceContainerHigh, Offset(pad, pad), Size(size.width - 2 * pad, 8.dp.toPx()), radius)
    val cardTop = pad + 12.dp.toPx()
    drawRoundRect(scheme.surfaceContainerLow, Offset(pad, cardTop), Size(size.width - 2 * pad, size.height - cardTop - pad), radius)
    drawCircle(scheme.primary, 4.dp.toPx(), Offset(pad + 9.dp.toPx(), cardTop + 9.dp.toPx()))
    drawRoundRect(scheme.onSurfaceVariant.copy(alpha = 0.5f), Offset(pad + 17.dp.toPx(), cardTop + 7.dp.toPx()), Size(size.width * 0.4f, 4.dp.toPx()), radius)
}

/** Palette choice as colour discs (primary on its container), with a check on the current one. */
@Composable
fun PaletteChoice(
    label: String?,
    options: List<ThemePalette>,
    selected: ThemePalette,
    optionLabel: @Composable (ThemePalette) -> String,
    onSelect: (ThemePalette) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalIsDarkTheme.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (label != null) Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            options.forEach { palette ->
                val tones = paletteAccents(palette).let { if (dark) it.dark else it.light }
                val isSelected = palette == selected
                Column(
                    Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(palette) })
                        .padding(vertical = Spacing.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Box(
                        Modifier
                            .size(SWATCH)
                            .border(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                CircleShape,
                            )
                            .padding(4.dp)
                            .background(tones.container, CircleShape)
                            .padding(6.dp)
                            .background(tones.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) Icon(Icons.Filled.Check, contentDescription = null, tint = tones.onPrimary, modifier = Modifier.size(16.dp))
                    }
                    Text(optionLabel(palette), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
}

private val PREVIEW_HEIGHT = 56.dp
private val SWATCH = 44.dp
