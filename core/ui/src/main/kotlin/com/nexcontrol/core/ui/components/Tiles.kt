package com.nexcontrol.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.ui.R
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.theme.Tone

/**
 * The kind's icon on its own tonal container ([NexTheme.kind]). [live] adds a status dot on the corner; the
 * row that shows the tile also says "Connected" in text, so the dot is never the only signal.
 */
@Composable
fun ConnectionKindTile(kind: ConnectionKind, modifier: Modifier = Modifier, live: Boolean = false, size: Dp = 40.dp) {
    val tone = NexTheme.kind.of(kind)
    val label = kind.label()
    val description = if (live) stringResource(R.string.ui_kind_live, label) else label
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = description }) {
        ToneIcon(kind.icon, tone, Modifier.size(size))
        if (live) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(12.dp)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(2.dp)
                    .background(NexTheme.status.online, CircleShape),
            )
        }
    }
}

/** An icon centred on a rounded tonal square. */
@Composable
fun ToneIcon(icon: ImageVector, tone: Tone, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.medium, color = tone.container, contentColor = tone.content) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp)) }
    }
}

/**
 * An equal-size action tile for grids (Home quick actions): tinted icon container above a one- or two-line
 * label that shrinks a little rather than truncate at large font sizes. The whole tile is the touch target and
 * dips when pressed. Give it `fillMaxHeight()` in a row of `IntrinsicSize.Min` to keep a row's tiles equal.
 */
@Composable
fun ActionTile(icon: ImageVector, label: String, tone: Tone, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.labelLarge
    val color = LocalContentColor.current
    PressableSurface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 96.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = HAIRLINE_ALPHA)),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.sm, vertical = Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
        ) {
            ToneIcon(icon, tone, Modifier.size(40.dp))
            BasicText(
                label,
                style = style.copy(textAlign = TextAlign.Center),
                color = { color },
                maxLines = 2,
                autoSize = TextAutoSize.StepBased(minFontSize = MIN_LABEL_SP.sp, maxFontSize = style.fontSize),
            )
        }
    }
}

/** A number with its label, read as "label: value". [emphasis] tints the value for non-zero counts. */
@Composable
fun StatTile(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier, emphasis: Color? = null) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = HAIRLINE_ALPHA)),
        modifier = modifier.clearAndSetSemantics { contentDescription = "$label: $value" },
    ) {
        Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(icon, contentDescription = null, tint = emphasis ?: MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                Text(value, style = MaterialTheme.typography.titleLarge, color = emphasis ?: MaterialTheme.colorScheme.onSurface)
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Hairline borders: `outlineVariant` softened so cards separate without drawing heavy lines. */
const val HAIRLINE_ALPHA = 0.6f

/**
 * The primary floating action, on the signature gradient. Built on a plain surface so the label is part of the
 * button for TalkBack (Material's extended FAB in this release leaves its text out of the merged node).
 * In a short window (a phone in landscape) it is the icon alone, to cover less of the list under it.
 */
@Composable
fun NexExtendedFab(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val gradients = NexTheme.gradients
    val extended = LocalWindowInfo.current.containerDpSize.height >= EXTENDED_FAB_MIN_HEIGHT
    PressableSurface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        contentColor = gradients.onAccent,
    ) {
        Row(
            Modifier
                .background(gradients.accent)
                .heightIn(min = FAB_HEIGHT)
                .padding(start = Spacing.lg, end = if (extended) Spacing.lg + Spacing.xs else Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Icon(icon, contentDescription = if (extended) null else text)
            if (extended) Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private val FAB_HEIGHT = 56.dp
private val EXTENDED_FAB_MIN_HEIGHT = 480.dp
private const val MIN_LABEL_SP = 11
