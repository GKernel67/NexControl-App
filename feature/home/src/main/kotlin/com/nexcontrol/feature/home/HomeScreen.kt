package com.nexcontrol.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.NetworkCell
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionEnvironment
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.platform.NetworkStatus
import com.nexcontrol.core.platform.Transport
import com.nexcontrol.core.ui.components.ActionTile
import com.nexcontrol.core.ui.components.ActiveSessionsBar
import com.nexcontrol.core.ui.components.AdaptiveContainer
import com.nexcontrol.core.ui.components.AvailabilityIndicator
import com.nexcontrol.core.ui.components.ConnectionKindTile
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.EnvironmentBadge
import com.nexcontrol.core.ui.components.HAIRLINE_ALPHA
import com.nexcontrol.core.ui.components.InfoChip
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.PressableSurface
import com.nexcontrol.core.ui.components.StatTile
import com.nexcontrol.core.ui.components.WidthClass
import com.nexcontrol.core.ui.components.icon
import com.nexcontrol.core.ui.components.label
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.theme.Tone
import com.nexcontrol.core.ui.util.relativeTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

enum class QuickAction { SSH, RDP, SQL, WEB, DEVICES, ADD_CONNECTION }

@Composable
fun HomeRoute(
    onQuickAction: (QuickAction) -> Unit,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: ((Routine) -> Unit)?,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSession: (SessionInfo) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreen(state, onQuickAction, onOpenConnection, onOpenDevice, onOpenRoutine, onOpenSearch, onOpenSettings, onOpenSession)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(
    state: HomeUiState,
    onQuickAction: (QuickAction) -> Unit,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: ((Routine) -> Unit)?,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSession: (SessionInfo) -> Unit = {},
) {
    val reduced = LocalReducedMotion.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    IconButton(onClick = onOpenSearch) { Icon(Icons.Outlined.Search, stringResource(R.string.home_search)) }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, stringResource(R.string.home_settings)) }
                },
            )
        },
    ) { padding ->
        AnimatedContent(
            targetState = state.loading,
            transitionSpec = {
                val spec = if (reduced) snap<Float>() else tween(CROSSFADE_MS)
                fadeIn(spec) togetherWith fadeOut(spec)
            },
            label = "home content",
            modifier = Modifier.padding(padding),
        ) { loading ->
            if (loading) {
                LoadingState()
            } else {
                HomeContent(state, onQuickAction, onOpenConnection, onOpenDevice, onOpenRoutine, onOpenSession)
            }
        }
    }
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    onQuickAction: (QuickAction) -> Unit,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: ((Routine) -> Unit)?,
    onOpenSession: (SessionInfo) -> Unit,
) {
    AdaptiveContainer { width ->
        val primary: @Composable () -> Unit = {
            Hero(state, onOpenSession)
            OfflineBanner(state.network)
            QuickActions(onQuickAction)
            StatusSection(state.stats)
        }
        val secondary: @Composable () -> Unit = {
            if (state.isEmpty) {
                EmptyState(
                    icon = Icons.Outlined.Hub,
                    title = stringResource(R.string.home_welcome_title),
                    message = stringResource(R.string.home_welcome_message),
                    actionLabel = stringResource(R.string.quick_add),
                    onAction = { onQuickAction(QuickAction.ADD_CONNECTION) },
                    modifier = Modifier.heightIn(max = 460.dp),
                )
            } else {
                FavoritesSection(state, onOpenConnection, onOpenDevice, onOpenRoutine)
                RecentSection(state.recent, onOpenConnection)
            }
        }
        if (width == WidthClass.EXPANDED) {
            Row(Modifier.fillMaxSize().padding(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.xl)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) { primary() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) { secondary() }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg).padding(bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                primary()
                secondary()
            }
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(top = Spacing.sm).semantics { heading() },
    )
}

/**
 * Greeting, network state and live sessions on the signature gradient: the one decorative surface on Home.
 */
@Composable
private fun Hero(state: HomeUiState, onOpenSession: (SessionInfo) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.background(NexTheme.gradients.subtle).padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(greeting()),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (state.connectionCount > 0) {
                        Text(
                            pluralStringResource(R.plurals.home_hero_summary, state.connectionCount, state.connectionCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                NetworkChip(state.network)
            }
            if (state.activeSessions.isNotEmpty()) {
                ActiveSessionsBar(
                    count = state.activeSessions.size,
                    onClick = { onOpenSession(state.activeSessions.first()) },
                    modifier = Modifier.padding(top = Spacing.xs),
                )
            }
        }
    }
}

private fun greeting(): Int {
    val hour = LocalTime.now().hour
    return when {
        hour < NOON -> R.string.home_greeting_morning
        hour < EVENING -> R.string.home_greeting_afternoon
        else -> R.string.home_greeting_evening
    }
}

@Composable
private fun NetworkChip(network: NetworkStatus) {
    val c = NexTheme.status
    val (icon, label, tint) = when {
        !network.online -> Triple(Icons.Outlined.CloudOff, R.string.home_network_offline, c.offline)
        network.transport == Transport.VPN -> Triple(Icons.Outlined.VpnLock, R.string.home_network_vpn, c.online)
        network.transport == Transport.WIFI -> Triple(Icons.Outlined.Wifi, R.string.home_network_wifi, c.online)
        network.transport == Transport.CELLULAR -> Triple(Icons.Outlined.NetworkCell, R.string.home_network_cellular, c.online)
        network.transport == Transport.ETHERNET -> Triple(Icons.Outlined.SettingsEthernet, R.string.home_network_ethernet, c.online)
        else -> Triple(Icons.Outlined.Public, R.string.home_network_other, c.online)
    }
    InfoChip(icon, stringResource(label), tint = tint)
}

@Composable
private fun OfflineBanner(network: NetworkStatus) {
    if (network.online) return
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Row(Modifier.padding(Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(Icons.Outlined.CloudOff, contentDescription = null)
            Column {
                Text(stringResource(R.string.home_offline_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.home_offline_message), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Three equal columns of tiles, whatever the label lengths (was a ragged FlowRow). */
@Composable
private fun QuickActions(onQuickAction: (QuickAction) -> Unit) {
    Heading(stringResource(R.string.home_quick_actions))
    val kinds = NexTheme.kind
    val accent = Tone(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        QuickAction.entries.chunked(GRID_COLUMNS).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { action ->
                    val (icon, label, tone) = when (action) {
                        QuickAction.SSH -> Triple(ConnectionKind.SSH.icon, R.string.quick_ssh, kinds.ssh)
                        QuickAction.RDP -> Triple(ConnectionKind.RDP.icon, R.string.quick_rdp, kinds.rdp)
                        QuickAction.SQL -> Triple(ConnectionKind.DATABASE.icon, R.string.quick_sql, kinds.database)
                        QuickAction.WEB -> Triple(ConnectionKind.WEB.icon, R.string.quick_web, kinds.web)
                        QuickAction.DEVICES -> Triple(Icons.Outlined.Devices, R.string.quick_devices, kinds.iotHub)
                        QuickAction.ADD_CONNECTION -> Triple(Icons.Outlined.AddCircleOutline, R.string.quick_add, accent)
                    }
                    ActionTile(icon, stringResource(label), tone, onClick = { onQuickAction(action) }, modifier = Modifier.weight(1f).fillMaxHeight())
                }
                repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Only what is actually running gets a tile; when nothing is, one quiet line says so. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusSection(stats: DashboardStats) {
    Heading(stringResource(R.string.home_status))
    val online = NexTheme.status.online
    val tiles = buildList<@Composable () -> Unit> {
        if (stats.sshSessions > 0) add { StatTile(ConnectionKind.SSH.icon, stringResource(R.string.stat_ssh), stats.sshSessions.toString(), emphasis = online) }
        if (stats.rdpSessions > 0) add { StatTile(ConnectionKind.RDP.icon, stringResource(R.string.stat_rdp), stats.rdpSessions.toString(), emphasis = online) }
        if (stats.databaseSessions > 0) {
            add { StatTile(ConnectionKind.DATABASE.icon, stringResource(R.string.stat_db), stats.databaseSessions.toString(), emphasis = online) }
        }
        if (stats.devicesTotal > 0) {
            add {
                StatTile(
                    Icons.Outlined.Devices,
                    stringResource(R.string.stat_devices),
                    stringResource(R.string.stat_devices_value, stats.devicesOnline, stats.devicesTotal),
                    emphasis = if (stats.devicesOnline > 0) online else null,
                )
            }
        }
        if (stats.routinesEnabled > 0) add { StatTile(Icons.Outlined.AutoMode, stringResource(R.string.stat_routines), stats.routinesEnabled.toString()) }
    }
    if (tiles.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.home_nothing_running), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            tiles.forEach { it() }
        }
    }
}

@Composable
private fun FavoritesSection(
    state: HomeUiState,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: ((Routine) -> Unit)?,
) {
    if (state.favoriteConnections.isNotEmpty()) {
        Heading(stringResource(R.string.home_favorites))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), contentPadding = PaddingValues(end = Spacing.lg)) {
            items(state.favoriteConnections, key = { it.id.value }) { c -> FavoriteCard(c) { onOpenConnection(c) } }
        }
    }
    if (state.favoriteDevices.isEmpty() && state.favoriteRoutines.isEmpty()) return
    Heading(stringResource(R.string.home_favorite_devices))
    GroupCard {
        state.favoriteDevices.forEach { d ->
            ItemRow(
                title = d.name,
                icon = d.type.icon,
                subtitle = d.provider.displayName,
                monospaceSubtitle = false,
                onClick = { onOpenDevice(d) },
                trailing = { AvailabilityIndicator(d.lastKnownState.availability) },
            )
        }
        state.favoriteRoutines.forEach { r ->
            ItemRow(
                title = r.name,
                icon = Icons.Outlined.AutoMode,
                subtitle = r.lastRun?.let { relativeTime(it.finishedAt) },
                monospaceSubtitle = false,
                onClick = onOpenRoutine?.let { open -> { open(r) } },
            )
        }
    }
}

/** One-tap connect: the whole card connects; the arrow button is a visible affordance for the same action. */
@Composable
private fun FavoriteCard(connection: Connection, onConnect: () -> Unit) {
    val connectLabel = stringResource(R.string.home_connect_to, connection.name)
    PressableSurface(
        onClick = onConnect,
        modifier = Modifier.width(FAVORITE_WIDTH),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = HAIRLINE_ALPHA)),
    ) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ConnectionKindTile(connection.kind)
                Spacer(Modifier.weight(1f))
                FilledTonalIconButton(onClick = onConnect) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = connectLabel)
                }
            }
            Text(connection.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                connection.endpointSummary,
                style = CodeTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (connection.environment != ConnectionEnvironment.NONE) EnvironmentBadge(connection.environment)
        }
    }
}

/** Recent connections under "Today", "Yesterday" or a date. */
@Composable
private fun RecentSection(recent: List<Connection>, onOpenConnection: (Connection) -> Unit) {
    Heading(stringResource(R.string.home_recent))
    if (recent.isEmpty()) {
        Text(stringResource(R.string.home_no_recent), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    recent.groupBy { it.lastConnectedAt?.atZone(zone)?.toLocalDate() }.forEach { (day, connections) ->
        Text(
            dayLabel(day, today),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        GroupCard {
            connections.forEach { c ->
                ItemRow(
                    title = c.name,
                    icon = c.kind.icon,
                    subtitle = c.endpointSummary,
                    leading = { ConnectionKindTile(c.kind) },
                    onClick = { onOpenConnection(c) },
                    meta = { c.lastConnectedAt?.let { RelativeTime(it) } },
                    trailing = { EnvironmentBadge(c.environment) },
                )
            }
        }
    }
}

@Composable
private fun dayLabel(day: LocalDate?, today: LocalDate): String = when (day) {
    null -> ""
    today -> stringResource(R.string.home_today)
    today.minusDays(1) -> stringResource(R.string.home_yesterday)
    else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}

@Composable
private fun RelativeTime(at: Instant) {
    Text(relativeTime(at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Tonal card with a hairline: the one card style on Home. */
@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = HAIRLINE_ALPHA)),
        modifier = Modifier.fillMaxWidth(),
    ) { Column { content() } }
}

private val FAVORITE_WIDTH = 220.dp
private const val GRID_COLUMNS = 3
private const val NOON = 12
private const val EVENING = 18
private const val CROSSFADE_MS = 220
