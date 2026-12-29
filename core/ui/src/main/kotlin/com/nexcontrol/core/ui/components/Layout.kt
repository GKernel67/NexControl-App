package com.nexcontrol.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.theme.Spacing

/** Width classes following Material window size breakpoints. */
enum class WidthClass { COMPACT, MEDIUM, EXPANDED }

fun widthClassOf(width: Dp): WidthClass = when {
    width < 600.dp -> WidthClass.COMPACT
    width < 840.dp -> WidthClass.MEDIUM
    else -> WidthClass.EXPANDED
}

/** Exposes the available width class to [content] so screens can switch to multi-pane layouts. */
@Composable
fun AdaptiveContainer(modifier: Modifier = Modifier, content: @Composable (WidthClass) -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) { content(widthClassOf(maxWidth)) }
}

/** Centres forms and reading content on wide screens instead of stretching them edge to edge. */
@Composable
fun ConstrainedContent(modifier: Modifier = Modifier, maxWidth: Dp = Spacing.maxContentWidth, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}
