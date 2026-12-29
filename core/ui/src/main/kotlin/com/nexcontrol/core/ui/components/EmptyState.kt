package com.nexcontrol.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.theme.Spacing

/** Friendly, actionable empty state used by every module. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionIcon: ImageVector? = Icons.Filled.Add,
    secondaryContent: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = Spacing.xl), contentAlignment = Alignment.Center) {
        // Where height is scarce the illustration goes first, then the rest scrolls: the button is never squeezed.
        val bounded = constraints.hasBoundedHeight
        val showIllustration = !bounded || maxHeight >= ILLUSTRATION_MIN_HEIGHT
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .then(if (bounded) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(vertical = if (showIllustration) Spacing.xl else Spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (showIllustration) EmptyIllustration(icon)
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction) {
                    if (actionIcon != null) Icon(actionIcon, contentDescription = null, modifier = Modifier.padding(end = Spacing.sm))
                    Text(actionLabel)
                }
            }
            secondaryContent?.invoke()
        }
    }
}

/** Decorative: the icon on a tonal disc inside two faint orbit rings with accent dots. Hidden from TalkBack. */
@Composable
private fun EmptyIllustration(icon: ImageVector) {
    val ring = MaterialTheme.colorScheme.outlineVariant
    val dotA = MaterialTheme.colorScheme.primary
    val dotB = MaterialTheme.colorScheme.secondary
    Box(Modifier.size(ILLUSTRATION_SIZE), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 1.dp.toPx())
            val outer = size.minDimension / 2 - 4.dp.toPx()
            val inner = outer * INNER_RING
            drawCircle(ring, radius = outer, style = stroke)
            drawCircle(ring.copy(alpha = 0.6f), radius = inner, style = stroke)
            drawCircle(dotA, radius = 4.dp.toPx(), center = center + Offset(outer * 0.71f, -outer * 0.71f))
            drawCircle(dotB, radius = 3.dp.toPx(), center = center + Offset(-inner, inner * 0.2f))
            drawCircle(dotB.copy(alpha = 0.5f), radius = 2.dp.toPx(), center = center + Offset(-outer * 0.35f, outer * 0.94f))
        }
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.padding(Spacing.lg).size(40.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

private val ILLUSTRATION_SIZE = 148.dp
private val ILLUSTRATION_MIN_HEIGHT = 400.dp
private const val INNER_RING = 0.74f
