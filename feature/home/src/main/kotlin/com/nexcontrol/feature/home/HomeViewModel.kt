package com.nexcontrol.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.isLive
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.model.Availability
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.platform.NetworkMonitor
import com.nexcontrol.core.platform.NetworkStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class DashboardStats(
    val sshSessions: Int = 0,
    val rdpSessions: Int = 0,
    val databaseSessions: Int = 0,
    val devicesOnline: Int = 0,
    val devicesTotal: Int = 0,
    val routinesEnabled: Int = 0,
)

data class HomeUiState(
    val loading: Boolean = true,
    val favoriteConnections: List<Connection> = emptyList(),
    val favoriteDevices: List<Device> = emptyList(),
    val favoriteRoutines: List<Routine> = emptyList(),
    val recent: List<Connection> = emptyList(),
    val stats: DashboardStats = DashboardStats(),
    val network: NetworkStatus = NetworkStatus.Offline,
    val isEmpty: Boolean = false,
    /** Live sessions of any protocol, most recent first; Home offers a way back to them. */
    val activeSessions: List<SessionInfo> = emptyList(),
    val connectionCount: Int = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    connections: ConnectionRepository,
    devices: DeviceRepository,
    routines: RoutineRepository,
    sessions: SessionRegistry,
    network: NetworkMonitor,
) : ViewModel() {

    val state: StateFlow<HomeUiState> = combine(
        connections.observeAll(),
        devices.observeAll(),
        routines.observeAll(),
        sessions.sessions,
        network.status,
    ) { connectionList, deviceList, routineList, live, net ->
        val active = live.filter { it.state.isLive }
        HomeUiState(
            loading = false,
            favoriteConnections = connectionList.filter { it.favorite },
            favoriteDevices = deviceList.filter { it.favorite },
            favoriteRoutines = routineList.filter { it.favorite },
            recent = connectionList.filter { it.lastConnectedAt != null }
                .sortedByDescending { it.lastConnectedAt }
                .take(RECENT_COUNT),
            stats = DashboardStats(
                sshSessions = active.count { it.kind == ConnectionKind.SSH },
                rdpSessions = active.count { it.kind == ConnectionKind.RDP },
                databaseSessions = active.count { it.kind == ConnectionKind.DATABASE },
                devicesOnline = deviceList.count { it.lastKnownState.availability == Availability.ONLINE },
                devicesTotal = deviceList.size,
                routinesEnabled = routineList.count { it.enabled },
            ),
            network = net,
            activeSessions = active.sortedByDescending { it.startedAt },
            connectionCount = connectionList.size,
            isEmpty = connectionList.isEmpty() && deviceList.isEmpty() && routineList.isEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), HomeUiState())

    private companion object {
        const val RECENT_COUNT = 6
        const val STOP_MS = 5_000L
    }
}
