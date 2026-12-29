package com.nexcontrol.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SignalCellularAlt1Bar
import androidx.compose.material.icons.filled.SignalCellularAlt2Bar
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.Availability
import com.nexcontrol.core.model.ConnectionEnvironment
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.ui.R
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing

enum class StatusKind { ONLINE, OFFLINE, BUSY, WARNING, ERROR, UNKNOWN }

/**
 * Status shown with a distinct icon shape *and* a text label, so it is readable without colour
 * perception and announced correctly by TalkBack.
 */
@Composable
fun StatusIndicator(kind: StatusKind, label: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val (icon, color) = statusVisual(kind)
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(if (compact) 12.dp else 16.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun statusVisual(kind: StatusKind): Pair<ImageVector, Color> {
    val c = NexTheme.status
    return when (kind) {
        StatusKind.ONLINE -> Icons.Filled.CheckCircle to c.online
        StatusKind.OFFLINE -> Icons.Outlined.Circle to c.offline
        StatusKind.BUSY -> Icons.Filled.Sync to c.busy
        StatusKind.WARNING -> Icons.Filled.Warning to c.warning
        StatusKind.ERROR -> Icons.Filled.Error to c.error
        StatusKind.UNKNOWN -> Icons.Outlined.HelpOutline to c.offline
    }
}

@Composable
fun AvailabilityIndicator(availability: Availability, modifier: Modifier = Modifier) = when (availability) {
    Availability.ONLINE -> StatusIndicator(StatusKind.ONLINE, stringResource(R.string.status_online), modifier)
    Availability.OFFLINE -> StatusIndicator(StatusKind.OFFLINE, stringResource(R.string.status_offline), modifier)
    Availability.UNKNOWN -> StatusIndicator(StatusKind.UNKNOWN, stringResource(R.string.status_unknown), modifier)
}

@Composable
fun SessionStateIndicator(state: SessionState, modifier: Modifier = Modifier) = when (state) {
    SessionState.CONNECTING, SessionState.AUTHENTICATING ->
        StatusIndicator(StatusKind.BUSY, stringResource(R.string.status_connecting), modifier)
    SessionState.CONNECTED -> StatusIndicator(StatusKind.ONLINE, stringResource(R.string.status_connected), modifier)
    SessionState.RECONNECTING -> StatusIndicator(StatusKind.WARNING, stringResource(R.string.status_reconnecting), modifier)
    SessionState.DISCONNECTED -> StatusIndicator(StatusKind.OFFLINE, stringResource(R.string.status_disconnected), modifier)
    SessionState.FAILED -> StatusIndicator(StatusKind.ERROR, stringResource(R.string.status_failed), modifier)
}

@Composable
fun environmentLabel(environment: ConnectionEnvironment): String = stringResource(
    when (environment) {
        ConnectionEnvironment.PRODUCTION -> R.string.env_production
        ConnectionEnvironment.STAGING -> R.string.env_staging
        ConnectionEnvironment.TESTING -> R.string.env_testing
        ConnectionEnvironment.DEVELOPMENT -> R.string.env_development
        ConnectionEnvironment.NONE -> R.string.env_none
    },
)

/** Small outlined tag; production is emphasised so it is hard to miss. */
@Composable
fun EnvironmentBadge(environment: ConnectionEnvironment, modifier: Modifier = Modifier) {
    if (environment == ConnectionEnvironment.NONE) return
    val color = environmentColor(environment)
    val production = environment == ConnectionEnvironment.PRODUCTION
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = if (production) color else Color.Transparent,
        contentColor = if (production) MaterialTheme.colorScheme.surface else color,
        border = if (production) null else BorderStroke(1.dp, color),
    ) {
        Text(
            environmentLabel(environment).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = Spacing.xs + Spacing.xxs, vertical = Spacing.xxs),
        )
    }
}

/** Signal colour for an environment; neutral for [ConnectionEnvironment.NONE]. */
@Composable
fun environmentColor(environment: ConnectionEnvironment): Color {
    val c = NexTheme.status
    return when (environment) {
        ConnectionEnvironment.PRODUCTION -> c.production
        ConnectionEnvironment.STAGING -> c.staging
        ConnectionEnvironment.TESTING -> c.busy
        ConnectionEnvironment.DEVELOPMENT -> c.development
        ConnectionEnvironment.NONE -> MaterialTheme.colorScheme.outline
    }
}

enum class LatencyQuality { GOOD, FAIR, POOR }

fun latencyQuality(millis: Int): LatencyQuality = when {
    millis < LATENCY_GOOD_MS -> LatencyQuality.GOOD
    millis < LATENCY_FAIR_MS -> LatencyQuality.FAIR
    else -> LatencyQuality.POOR
}

/** Round-trip time as a small chip: green / amber / red with a matching signal icon and spoken quality. */
@Composable
fun LatencyChip(millis: Int, modifier: Modifier = Modifier) {
    val quality = latencyQuality(millis)
    val c = NexTheme.status
    val (icon, color, word) = when (quality) {
        LatencyQuality.GOOD -> Triple(Icons.Filled.SignalCellularAlt, c.online, R.string.ui_latency_good)
        LatencyQuality.FAIR -> Triple(Icons.Filled.SignalCellularAlt2Bar, c.warning, R.string.ui_latency_fair)
        LatencyQuality.POOR -> Triple(Icons.Filled.SignalCellularAlt1Bar, c.error, R.string.ui_latency_poor)
    }
    val description = stringResource(R.string.ui_latency_description, millis, stringResource(word))
    InfoChip(icon = icon, label = stringResource(R.string.ui_latency, millis), tint = color, modifier = modifier.clearAndSetSemantics { contentDescription = description })
}

/** A compact pill: tinted icon and label on a translucent tint of the same colour. */
@Composable
fun InfoChip(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tint.copy(alpha = CHIP_TINT_ALPHA),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xxs + 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private const val LATENCY_GOOD_MS = 100
private const val LATENCY_FAIR_MS = 300
private const val CHIP_TINT_ALPHA = 0.14f
