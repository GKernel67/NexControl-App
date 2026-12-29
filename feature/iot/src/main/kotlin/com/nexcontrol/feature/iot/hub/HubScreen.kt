package com.nexcontrol.feature.iot.hub

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.ErrorPanel
import com.nexcontrol.core.ui.components.HAIRLINE_ALPHA
import com.nexcontrol.core.ui.components.LatencyChip
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.NexDropdownMenu
import com.nexcontrol.core.ui.components.SearchField
import com.nexcontrol.core.ui.components.SessionStateIndicator
import com.nexcontrol.core.ui.components.ToneIcon
import com.nexcontrol.core.ui.components.rememberHaptics
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.theme.Tone
import com.nexcontrol.feature.iot.R
import com.nexcontrol.feature.iot.session.toSessionState
import com.nexcontrol.protocol.iot.homeassistant.HaConnectionState
import com.nexcontrol.protocol.iot.homeassistant.HaDomains
import com.nexcontrol.protocol.iot.homeassistant.HaEntity
import com.nexcontrol.protocol.iot.homeassistant.PresentedCertificate
import com.nexcontrol.protocol.iot.homeassistant.isActive
import com.nexcontrol.protocol.iot.homeassistant.isExecuting
import com.nexcontrol.protocol.iot.homeassistant.isUsableInTile
import com.nexcontrol.protocol.iot.homeassistant.tapAction

/** A Home Assistant hub: its entities by area, with live state and one-tap control. */
@Composable
fun HubRoute(
    connectionId: ConnectionId,
    initialEntityId: String?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onEditHub: () -> Unit,
    onOpenDashboard: () -> Unit,
    viewModel: HubViewModel = hiltViewModel(),
) {
    LaunchedEffect(connectionId) { viewModel.load(connectionId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    HubScreen(
        state = state,
        events = viewModel,
        initialEntityId = initialEntityId,
        onBack = onBack,
        onHome = onHome,
        onEditHub = onEditHub,
        onOpenDashboard = onOpenDashboard,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HubScreen(
    state: HubUiState,
    events: HubViewModel,
    initialEntityId: String?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onEditHub: () -> Unit,
    onOpenDashboard: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    var detailsFor by rememberSaveable { mutableStateOf(initialEntityId) }
    var confirmUnlock by remember { mutableStateOf<HaEntity?>(null) }
    var menu by remember { mutableStateOf(false) }
    val failedTemplate = stringResource(R.string.iot_action_failed)
    val addedTemplate = stringResource(R.string.iot_added)
    LaunchedEffect(events) {
        events.eventFlow.collect { event ->
            when (event) {
                is HubEvent.ActionFailed -> {
                    haptics.reject()
                    snackbar.showSnackbar(failedTemplate.format(event.entityName))
                }
                is HubEvent.Imported -> snackbar.showSnackbar(addedTemplate.format(event.entityName))
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val latency = state.latencyMillis
                        if (state.connection is HaConnectionState.Connected && latency != null) {
                            LatencyChip(latency.toInt())
                        } else if (state.openError == null) {
                            SessionStateIndicator(state.connection.toSessionState())
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) } },
                actions = {
                    IconButton(onClick = onHome) { Icon(Icons.Filled.Home, stringResource(com.nexcontrol.core.ui.R.string.ui_home)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.iot_more)) }
                        NexDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.iot_open_dashboard)) }, onClick = { menu = false; onOpenDashboard() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.iot_edit_hub)) }, onClick = { menu = false; onEditHub() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.iot_disconnect)) }, onClick = { menu = false; events.disconnect(); onBack() })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val error = state.error
            when {
                error != null -> ErrorContent(state, error, events, onEditHub)
                state.connection is HaConnectionState.Connected || state.connection is HaConnectionState.Reconnecting -> {
                    (state.connection as? HaConnectionState.Reconnecting)?.let { ReconnectingBanner(it.attempt) }
                    EntityList(
                        state = state,
                        onQuery = events::setQuery,
                        onFilter = events::setFilter,
                        onClearFilters = events::clearFilters,
                        onTap = { entity ->
                            if (entity.domain == HaDomains.LOCK && entity.tapAction()?.service == "unlock") {
                                // A tile tap must not open a door on its own (I9): unlocking always asks first.
                                confirmUnlock = entity
                            } else if (entity.isUsableInTile()) {
                                haptics.toggle(!entity.isActive())
                                events.tap(entity)
                            } else {
                                detailsFor = entity.entityId
                            }
                        },
                        onDetails = { entity ->
                            haptics.longPress()
                            detailsFor = entity.entityId
                        },
                    )
                }
                else -> ConnectingContent()
            }
        }
    }

    confirmUnlock?.let { lock ->
        ConfirmationDialog(
            title = stringResource(R.string.iot_unlock_confirm_title, lock.friendlyName),
            message = stringResource(R.string.iot_unlock_confirm_message),
            confirmLabel = stringResource(R.string.iot_unlock),
            onConfirm = {
                confirmUnlock = null
                events.tap(lock)
            },
            onDismiss = { confirmUnlock = null },
        )
    }

    val entity = detailsFor?.let { id -> state.sections.flatMap { it.entities }.firstOrNull { it.entityId == id } }
    if (entity != null) {
        EntitySheet(
            entity = entity,
            imported = state.imported[entity.entityId],
            onAction = { action, expected -> events.perform(entity, action, expected) },
            onImport = { events.import(entity) },
            onRemoveImport = events::removeImport,
            onDismiss = { detailsFor = null },
        )
    }
}

@Composable
private fun ConnectingContent() {
    Column {
        Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.iot_connecting), style = MaterialTheme.typography.bodyLarge)
        }
        LoadingState()
    }
}

@Composable
private fun ReconnectingBanner(attempt: Int) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.iot_reconnecting, attempt.coerceAtLeast(1)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ErrorContent(state: HubUiState, error: com.nexcontrol.core.common.NexException, events: HubViewModel, onEditHub: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        val certificate = state.certificate
        if (error.kind == ErrorKind.CERTIFICATE_UNTRUSTED && certificate != null) {
            CertificateCard(certificate) { events.trust(certificate.fingerprint) }
        } else {
            ErrorPanel(
                error,
                onRetry = events::retry,
                extraAction = if (error.kind == ErrorKind.AUTHENTICATION_FAILED || error.kind == ErrorKind.CLEARTEXT_BLOCKED) {
                    { OutlinedButton(onClick = onEditHub) { Text(stringResource(R.string.iot_edit_hub)) } }
                } else {
                    null
                },
            )
            if (error.kind == ErrorKind.AUTHENTICATION_FAILED) {
                Text(stringResource(R.string.iot_auth_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The fingerprint is shown in full, in monospace, before anything is trusted. */
@Composable
private fun CertificateCard(certificate: PresentedCertificate, onTrust: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = NexTheme.status.warning)
                Text(stringResource(R.string.iot_cert_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            }
            Text(stringResource(R.string.iot_cert_message), style = MaterialTheme.typography.bodyMedium)
            Text(certificate.subject, style = CodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(certificate.fingerprint, style = CodeTextStyle)
            Button(onClick = onTrust) { Text(stringResource(R.string.iot_cert_trust)) }
        }
    }
}

@Composable
private fun EntityList(
    state: HubUiState,
    onQuery: (String) -> Unit,
    onFilter: (DomainFilter) -> Unit,
    onClearFilters: () -> Unit,
    onTap: (HaEntity) -> Unit,
    onDetails: (HaEntity) -> Unit,
) {
    SearchField(state.query, onQuery, stringResource(R.string.iot_search), Modifier.padding(horizontal = Spacing.lg))
    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items(DomainFilter.entries) { filter ->
            FilterChip(selected = filter == state.filter, onClick = { onFilter(filter) }, label = { Text(stringResource(filter.label)) })
        }
    }
    if (state.sections.isEmpty()) {
        EmptyState(
            icon = if (state.totalEntities == 0) Icons.Outlined.Hub else Icons.Outlined.SearchOff,
            title = stringResource(R.string.iot_no_entities_title),
            message = stringResource(R.string.iot_no_entities_message),
            actionLabel = stringResource(R.string.iot_clear_filters).takeIf { state.totalEntities > 0 },
            onAction = onClearFilters,
            actionIcon = Icons.Outlined.FilterAltOff,
        )
        return
    }
    val noArea = stringResource(R.string.iot_no_area)
    val grid = rememberLazyGridState()
    // Lazy grids keep the first visible item in place, so sections the server adds above it (an area assigned
    // in Home Assistant) would appear off-screen. Someone looking at the top keeps seeing the top (I7).
    var atTop by remember { mutableStateOf(true) }
    LaunchedEffect(grid) {
        snapshotFlow { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0 }.collect { atTop = it }
    }
    val sectionKeys = state.sections.map { it.areaName }
    LaunchedEffect(sectionKeys) { if (atTop) grid.scrollToItem(0) }
    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Adaptive(minSize = TILE_MIN_WIDTH),
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        state.sections.forEach { section ->
            item(key = "area:${section.areaName}", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    section.areaName ?: noArea,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.xs).semantics { heading() },
                )
            }
            items(section.entities, key = { it.entityId }) { entity ->
                EntityTile(entity, imported = entity.entityId in state.imported, onTap = { onTap(entity) }, onDetails = { onDetails(entity) })
            }
        }
    }
}

/** Icon, name and state; active entities get the IoT tone. State is always written out, never colour alone. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntityTile(entity: HaEntity, imported: Boolean, onTap: () -> Unit, onDetails: () -> Unit) {
    val active = entity.isActive()
    val tone = if (active) NexTheme.kind.iotHub else Tone(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
    val stateText = entity.friendlyState()
    val detailsLabel = stringResource(R.string.iot_details)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (imported) MaterialTheme.colorScheme.primary.copy(alpha = HAIRLINE_ALPHA) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = HAIRLINE_ALPHA)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TILE_MIN_HEIGHT)
            .combinedClickable(onClick = onTap, onLongClick = onDetails, onLongClickLabel = detailsLabel)
            .semantics { stateDescription = stateText },
    ) {
        Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(contentAlignment = Alignment.Center) {
                ToneIcon(entity.icon(), tone, Modifier.size(40.dp))
                if (entity.isExecuting()) CircularProgressIndicator(Modifier.size(44.dp), strokeWidth = 2.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(entity.friendlyName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (stateText.isNotBlank()) {
                    Text(stateText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val TILE_MIN_WIDTH = 168.dp
private val TILE_MIN_HEIGHT = 72.dp
