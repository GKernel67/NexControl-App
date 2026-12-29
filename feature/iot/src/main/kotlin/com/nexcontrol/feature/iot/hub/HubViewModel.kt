package com.nexcontrol.feature.iot.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.common.matchesQuery
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.Device
import com.nexcontrol.feature.iot.session.HomeAssistantSessionManager
import com.nexcontrol.feature.iot.session.HubDirectory
import com.nexcontrol.feature.iot.session.HubSession
import com.nexcontrol.feature.iot.session.entityIdOrNull
import com.nexcontrol.protocol.iot.homeassistant.HaAction
import com.nexcontrol.protocol.iot.homeassistant.HaConnectionState
import com.nexcontrol.protocol.iot.homeassistant.HaDomains
import com.nexcontrol.protocol.iot.homeassistant.HaEntity
import com.nexcontrol.protocol.iot.homeassistant.PresentedCertificate
import com.nexcontrol.protocol.iot.homeassistant.tapAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Entities of one area (null = no area), sorted by name. */
data class AreaSection(val areaName: String?, val entities: List<HaEntity>)

data class HubUiState(
    val name: String = "",
    val connection: HaConnectionState = HaConnectionState.Connecting,
    /** Why the hub cannot be shown (cleartext policy, no token, …) before a session exists. */
    val openError: NexException? = null,
    val certificate: PresentedCertificate? = null,
    val latencyMillis: Long? = null,
    val sections: List<AreaSection> = emptyList(),
    val totalEntities: Int = 0,
    val filter: DomainFilter = DomainFilter.ALL,
    val query: String = "",
    val imported: Map<String, Device> = emptyMap(),
    val directory: HubDirectory = HubDirectory(),
) {
    val error: NexException? get() = openError ?: (connection as? HaConnectionState.Failed)?.error
}

sealed interface HubEvent {
    data class ActionFailed(val entityName: String, val error: NexException) : HubEvent
    data class Imported(val entityName: String) : HubEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HubViewModel @Inject constructor(
    private val manager: HomeAssistantSessionManager,
    devices: DeviceRepository,
) : ViewModel() {
    private val session = MutableStateFlow<HubSession?>(null)
    private val openError = MutableStateFlow<NexException?>(null)
    private val filter = MutableStateFlow(DomainFilter.ALL)
    private val query = MutableStateFlow("")

    /** Optimistic states: shown at once, replaced by the server's next update or rolled back on failure. */
    private val optimistic = MutableStateFlow<Map<String, Optimistic>>(emptyMap())
    private val events = Channel<HubEvent>(Channel.BUFFERED)
    val eventFlow: Flow<HubEvent> = events.receiveAsFlow()
    private var connectionId: ConnectionId? = null

    private data class Optimistic(val state: String, val basedOn: java.time.Instant)

    val state: StateFlow<HubUiState> = session.flatMapLatest { s ->
        if (s == null) {
            openError.flatMapLatest { flowOf(HubUiState(openError = it)) }
        } else {
            combine(
                combine(s.state, s.entities, s.latencyMillis, s.directory) { st, en, lat, dir -> Live(st, en, lat, dir) },
                combine(filter, query, optimistic) { f, q, o -> Triple(f, q, o) },
                devices.observeAll(),
            ) { live, (f, q, o), allDevices ->
                val entities = live.entities.values.map { entity ->
                    o[entity.entityId]?.takeIf { it.basedOn == entity.lastUpdated }?.let { entity.copy(state = it.state) } ?: entity
                }
                val visible = entities.filter { live.directory.isEveryday(it.entityId) && f.matches(it.domain) && it.matches(q, live.directory) }
                HubUiState(
                    name = s.name,
                    connection = live.state,
                    certificate = s.presentedCertificate.takeIf { live.state is HaConnectionState.Failed },
                    latencyMillis = live.latency,
                    sections = sections(visible, live.directory),
                    totalEntities = entities.size,
                    filter = f,
                    query = q,
                    imported = allDevices.filter { it.hubConnectionId == s.connectionId }.mapNotNull { d -> d.entityIdOrNull()?.let { it to d } }.toMap(),
                    directory = live.directory,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), HubUiState())

    private data class Live(
        val state: HaConnectionState,
        val entities: Map<String, HaEntity>,
        val latency: Long?,
        val directory: HubDirectory,
    )

    fun load(id: ConnectionId) {
        if (connectionId == id) return
        connectionId = id
        viewModelScope.launch { open { manager.open(id) } }
    }

    fun retry() {
        val id = connectionId ?: return
        viewModelScope.launch { open { manager.reconnect(id) } }
    }

    fun trust(fingerprint: String) {
        val id = connectionId ?: return
        viewModelScope.launch { open { manager.trustAndReconnect(id, fingerprint) } }
    }

    fun disconnect() {
        connectionId?.let(manager::close)
    }

    fun setFilter(value: DomainFilter) {
        filter.value = value
    }

    fun setQuery(value: String) {
        query.value = value
    }

    fun clearFilters() {
        filter.value = DomainFilter.ALL
        query.value = ""
    }

    /** A tap on a tile: the entity's natural action, shown at once. */
    fun tap(entity: HaEntity) {
        val action = entity.tapAction() ?: return
        perform(entity, action, optimisticState(entity, action))
    }

    /** Any control in the details sheet. */
    fun perform(entity: HaEntity, action: HaAction, expectedState: String? = null) {
        val id = connectionId ?: return
        if (expectedState != null) {
            optimistic.update { it + (entity.entityId to Optimistic(expectedState, entity.lastUpdated)) }
        }
        viewModelScope.launch {
            try {
                manager.call(id, action)
                // If the server never reports a change (an integration that ignores the call), drop the guess.
                delay(OPTIMISTIC_TIMEOUT_MS)
                optimistic.update { it - entity.entityId }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                optimistic.update { it - entity.entityId }
                events.send(HubEvent.ActionFailed(entity.friendlyName, ErrorClassifier.classify(e)))
            }
        }
    }

    fun import(entity: HaEntity) {
        val id = connectionId ?: return
        viewModelScope.launch {
            manager.import(id, entity, state.value.directory.areaOf(entity.entityId))
            events.send(HubEvent.Imported(entity.friendlyName))
        }
    }

    fun removeImport(device: Device) {
        viewModelScope.launch { manager.removeImport(device.id) }
    }

    private suspend fun open(block: suspend () -> HubSession) {
        openError.value = null
        try {
            session.value = block()
        } catch (e: NexException) {
            session.value = null
            openError.value = e
        }
    }

    private fun optimisticState(entity: HaEntity, action: HaAction): String? = when (action.service) {
        "turn_on" -> if (entity.domain == HaDomains.SCENE || entity.domain == HaDomains.SCRIPT) null else "on"
        "turn_off" -> "off"
        "toggle" -> when (entity.state) {
            "on" -> "off"
            "off" -> "on"
            "open" -> "closing"
            "closed" -> "opening"
            else -> null
        }
        "lock" -> "locking"
        "unlock" -> "unlocking"
        else -> null
    }

    private fun HaEntity.matches(query: String, directory: HubDirectory): Boolean =
        matchesQuery(query, friendlyName, entityId, directory.areaOf(entityId)?.name)

    private fun sections(entities: List<HaEntity>, directory: HubDirectory): List<AreaSection> =
        entities.groupBy { directory.areaOf(it.entityId)?.name }
            .map { (area, list) -> AreaSection(area, list.sortedBy { it.friendlyName.lowercase() }) }
            .sortedWith(compareBy<AreaSection> { it.areaName == null }.thenBy { it.areaName?.lowercase() })

    private companion object {
        const val STOP_MS = 5_000L
        const val OPTIMISTIC_TIMEOUT_MS = 8_000L
    }
}
