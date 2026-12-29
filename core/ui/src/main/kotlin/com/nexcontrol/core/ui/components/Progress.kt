package com.nexcontrol.core.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.R
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing

/** Stepper dots: the current page is a wider pill. Read as "Page 2 of 4". */
@Composable
fun PageIndicator(count: Int, current: Int, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.ui_page_position, current + 1, count)
    val reduced = LocalReducedMotion.current
    Row(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val active = index == current
            val width by animateDpAsState(
                targetValue = if (active) ACTIVE_DOT else DOT,
                animationSpec = if (reduced) snap() else tween(DOT_MS),
                label = "page dot",
            )
            Box(
                Modifier
                    .height(DOT)
                    .width(width)
                    .background(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

/**
 * "N active sessions" bar that brings the user back to their running terminals from anywhere. Shown above the
 * bottom navigation and at the top of Home while any session is alive.
 */
@Composable
fun ActiveSessionsBar(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = pluralStringResource(R.plurals.ui_active_sessions, count, count)
    val action = stringResource(R.string.ui_return_to_sessions)
    PressableSurface(
        onClick = onClick,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = label
            role = Role.Button
            onClick(label = action) { onClick(); true }
        },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget).padding(start = Spacing.md, end = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Box(Modifier.size(10.dp).background(NexTheme.status.online, CircleShape))
            Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(action, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

private val DOT = 8.dp
private val ACTIVE_DOT = 24.dp
private const val DOT_MS = 220
