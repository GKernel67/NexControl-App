package com.nexcontrol.feature.iot.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.RoomRepository
import com.nexcontrol.core.model.Availability
import com.nexcontrol.core.model.Capability
import com.nexcontrol.core.model.CapabilityValue
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.DeviceCommand
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.IotProviderType
import com.nexcontrol.core.ui.components.AvailabilityIndicator
import com.nexcontrol.core.ui.components.ConnectionKindTile
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.FavoriteToggle
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.SectionHeader
import com.nexcontrol.core.ui.components.icon
import com.nexcontrol.core.ui.components.rememberHaptics
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.iot.R
import com.nexcontrol.feature.iot.hub.formatNumber
import com.nexcontrol.feature.iot.session.HomeAssistantSessionManager
import com.nexcontrol.protocol.iot.homeassistant.HomeAssistantMapper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RoomGroup(val name: String?, val devices: List<Device>)

data class DevicesUiState(
    val loading: Boolean = true,
    val rooms: List<RoomGroup> = emptyList(),
    val hubs: List<Connection> = emptyList(),
) {
    val isEmpty: Boolean get() = rooms.isEmpty()
}

@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val devices: DeviceRepository,
    rooms: RoomRepository,
    connections: ConnectionRepository,
    private val manager: HomeAssistantSessionManager,
) : ViewModel() {
    private val failures = Channel<String>(Channel.BUFFERED)
    val failureFlow = failures.receiveAsFlow()

    val state: StateFlow<DevicesUiState> = combine(devices.observeAll(), rooms.observeAll(), connections.observeAll()) { all, roomList, conns ->
        val names = roomList.associate { it.id to it.name }
        DevicesUiState(
            loading = false,
            rooms = all.groupBy { it.roomId?.let(names::get) }
                .map { (room, list) -> RoomGroup(room, list.sortedBy { it.name.lowercase() }) }
                .sortedWith(compareBy<RoomGroup> { it.name == null }.thenBy { it.name?.lowercase() }),
            hubs = conns.filter { (it.config as? IotHubConfig)?.provider == IotHubType.HOME_ASSISTANT }.sortedBy { it.name.lowercase() },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), DevicesUiState())

    /** Power from the list, through the device's hub (connecting it if needed). */
    fun setPower(device: Device, on: Boolean) {
        viewModelScope.launch {
            try {
                manager.command(device, DeviceCommand(Capability.POWER, CapabilityValue.Bool(on)))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                failures.send(device.name)
            }
        }
    }

    fun setFavorite(device: Device, favorite: Boolean) {
        viewModelScope.launch { devices.setFavorite(device.id, favorite) }
    }

    private companion object { const val STOP_MS = 5_000L }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesRoute(
    onBack: () -> Unit,
    onOpenHub: (ConnectionId, String?) -> Unit,
    onAddHub: () -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val failed = stringResource(com.nexcontrol.feature.iot.R.string.iot_action_failed)
    val haptics = rememberHaptics()
    LaunchedEffect(viewModel) { viewModel.failureFlow.collect { snackbar.showSnackbar(failed.format(it)) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.devices_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> LoadingState(Modifier.padding(padding))
            state.isEmpty && state.hubs.isEmpty() -> EmptyState(
                icon = Icons.Outlined.Devices,
                title = stringResource(R.string.devices_empty_title),
                message = stringResource(R.string.devices_empty_message),
                actionLabel = stringResource(R.string.devices_add_hub),
                onAction = onAddHub,
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                if (state.isEmpty) {
                    item {
                        Text(
                            stringResource(R.string.devices_empty_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.lg),
                        )
                    }
                }
                state.rooms.forEach { room ->
                    item(key = "room:${room.name}") {
                        SectionHeader(room.name ?: stringResource(R.string.devices_other_room))
                    }
                    items(room.devices, key = { it.id.value }) { device ->
                        DeviceRow(
                            device = device,
                            onOpen = { device.hubConnectionId?.let { onOpenHub(it, (device.endpoint as? com.nexcontrol.core.model.DeviceEndpoint.HomeAssistant)?.entityId) } },
                            onPower = { on ->
                                haptics.toggle(on)
                                viewModel.setPower(device, on)
                            },
                            onFavorite = { viewModel.setFavorite(device, it) },
                        )
                    }
                }
                if (state.hubs.isNotEmpty()) {
                    item(key = "hubs") { SectionHeader(stringResource(R.string.devices_hubs)) }
                    items(state.hubs, key = { "hub:${it.id.value}" }) { hub ->
                        ItemRow(
                            title = hub.name,
                            icon = ConnectionKind.IOT_HUB.icon,
                            subtitle = hub.endpointSummary,
                            leading = { ConnectionKindTile(ConnectionKind.IOT_HUB) },
                            onClick = { onOpenHub(hub.id, null) },
                        )
                    }
                }
            }
        }
    }
}

/** Name, room-free state line and, for devices with power, a switch that acts through the hub. */
@Composable
private fun DeviceRow(device: Device, onOpen: () -> Unit, onPower: (Boolean) -> Unit, onFavorite: (Boolean) -> Unit) {
    val supported = device.provider == IotProviderType.HOME_ASSISTANT
    val power = device.lastKnownState.bool(Capability.POWER)
    val canSwitch = supported && device.capabilities.any { it is Capability.OnOff } && device.lastKnownState.availability != Availability.OFFLINE
    val sensor = device.lastKnownState.values[HomeAssistantMapper.SENSOR_VALUE]
    val unit = device.capabilities.filterIsInstance<Capability.Sensor>().firstOrNull()?.unit
    val subtitle = when {
        !supported -> stringResource(R.string.devices_no_adapter, device.provider.displayName)
        sensor is CapabilityValue.Number -> formatNumber(sensor.value, unit)
        sensor is CapabilityValue.Text -> sensor.value
        else -> null
    }
    val powerLabel = stringResource(com.nexcontrol.feature.iot.R.string.iot_power)
    ItemRow(
        title = device.name,
        icon = device.type.icon,
        subtitle = subtitle,
        monospaceSubtitle = false,
        onClick = if (device.hubConnectionId != null) onOpen else null,
        meta = { AvailabilityIndicator(device.lastKnownState.availability) },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FavoriteToggle(device.favorite, onFavorite)
                if (canSwitch) {
                    Switch(
                        checked = power == true,
                        onCheckedChange = onPower,
                        modifier = Modifier.semantics { contentDescription = "$powerLabel, ${device.name}" },
                    )
                }
            }
        },
    )
}
