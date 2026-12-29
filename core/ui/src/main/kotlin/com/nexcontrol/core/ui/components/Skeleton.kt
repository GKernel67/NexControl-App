package com.nexcontrol.core.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.R
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.Spacing

/** Shared sweep position (0…1) so every placeholder on screen shimmers in step. Static under reduced motion. */
@Composable
private fun rememberShimmerProgress(): State<Float> {
    if (LocalReducedMotion.current) return remember { mutableFloatStateOf(STATIC_PROGRESS) }
    return rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SHIMMER_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer progress",
    )
}

/** A placeholder block for content that is still loading. */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small, progress: State<Float> = rememberShimmerProgress()) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        modifier
            .clip(shape)
            .drawBehind {
                val sweep = size.width
                val x = -sweep + 2 * sweep * progress.value
                drawRect(Brush.linearGradient(listOf(base, highlight, base), start = Offset(x, 0f), end = Offset(x + sweep, size.height)))
            },
    )
}

/** The shape of an [ItemRow] while its data loads. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier, progress: State<Float> = rememberShimmerProgress()) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        SkeletonBlock(Modifier.size(40.dp), MaterialTheme.shapes.medium, progress)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SkeletonBlock(Modifier.fillMaxWidth(TITLE_FRACTION).height(14.dp), progress = progress)
            SkeletonBlock(Modifier.fillMaxWidth(SUBTITLE_FRACTION).height(10.dp), progress = progress)
        }
    }
}

/**
 * Loading placeholder: skeleton rows in the shape of the list that is coming, instead of a spinner, so the
 * layout does not jump when data arrives. Announced once as "Loading" by TalkBack.
 */
@Composable
fun LoadingState(modifier: Modifier = Modifier, rows: Int = DEFAULT_ROWS) {
    val description = stringResource(R.string.ui_loading)
    val progress = rememberShimmerProgress()
    Column(
        modifier.fillMaxSize().padding(top = Spacing.sm).clearAndSetSemantics { contentDescription = description },
    ) {
        repeat(rows) { SkeletonRow(progress = progress) }
    }
}

private const val SHIMMER_MS = 1_200
private const val STATIC_PROGRESS = 0.5f
private const val TITLE_FRACTION = 0.55f
private const val SUBTITLE_FRACTION = 0.8f
private const val DEFAULT_ROWS = 6
