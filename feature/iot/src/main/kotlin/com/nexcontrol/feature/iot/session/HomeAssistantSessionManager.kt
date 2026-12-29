package com.nexcontrol.feature.iot.session

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.domain.repository.RoomRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.DeviceCommand
import com.nexcontrol.core.model.DeviceEndpoint
import com.nexcontrol.core.model.DeviceId
import com.nexcontrol.core.model.DeviceState
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.IotProviderType
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.Room
import com.nexcontrol.core.model.RoomId
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.protocol.iot.homeassistant.HaAction
import com.nexcontrol.protocol.iot.homeassistant.HaArea
import com.nexcontrol.protocol.iot.homeassistant.HaConnectionState
import com.nexcontrol.protocol.iot.homeassistant.HaDevice
import com.nexcontrol.protocol.iot.homeassistant.HaEndpoint
import com.nexcontrol.protocol.iot.homeassistant.HaEntity
import com.nexcontrol.protocol.iot.homeassistant.HaEntityRegistryEntry
import com.nexcontrol.protocol.iot.homeassistant.HaWebSocketClient
import com.nexcontrol.protocol.iot.homeassistant.HomeAssistantMapper
import com.nexcontrol.protocol.iot.homeassistant.PresentedCertificate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** What a hub screen knows about one Home Assistant server besides its entities. */
data class HubDirectory(
    val areas: List<HaArea> = emptyList(),
    val devices: List<HaDevice> = emptyList(),
    val registry: Map<String, HaEntityRegistryEntry> = emptyMap(),
    val locationName: String? = null,
) {
    /** The entity's area, directly or through its device (Home Assistant's own precedence). */
    fun areaOf(entityId: String): HaArea? {
        val entry = registry[entityId] ?: return null
        val areaId = entry.areaId ?: entry.deviceId?.let { id -> devices.firstOrNull { it.id == id }?.areaId } ?: return null
        return areas.firstOrNull { it.areaId == areaId }
    }

    /** Hidden, disabled, config and diagnostic entities stay out of the everyday list, as in Home Assistant. */
    fun isEveryday(entityId: String): Boolean {
        val entry = registry[entityId] ?: return true
        return entry.hiddenBy == null && entry.disabledBy == null && entry.entityCategory == null
    }
}

/** One live connection to a Home Assistant hub. */
class HubSession internal constructor(
    val connectionId: ConnectionId,
    val name: String,
    val endpoint: HaEndpoint,
    internal val client: HaWebSocketClient,
) {
    val id: SessionId = SessionId.random()
    val state: StateFlow<HaConnectionState> get() = client.state
    val entities: StateFlow<Map<String, HaEntity>> get() = client.entities
    val latencyMillis: StateFlow<Long?> get() = client.latencyMillis
    internal val directoryFlow = MutableStateFlow(HubDirectory())
    val directory: StateFlow<HubDirectory> = directoryFlow.asStateFlow()

    /** Set when the server's certificate was not trusted, for the "trust this server?" prompt. */
    val presentedCertificate: PresentedCertificate? get() = client.presentedCertificate
    internal var jobs: List<Job> = emptyList()
}

/**
 * Owns the Home Assistant hub sessions of the process. The access token is read from the vault only when a hub
 * connects; plain HTTP to an address outside the local network needs the hub's explicit opt-in; a self-signed
 * server certificate is trusted only after the user approved its fingerprint (shared with the web view as a
 * `WEB_TLS` known host). Live sessions appear in [SessionRegistry] (the "N active sessions" bar).
 */
@Singleton
class HomeAssistantSessionManager @Inject constructor(
    private val connections: ConnectionRepository,
    private val connectionService: ConnectionService,
    private val credentials: CredentialService,
    private val knownHosts: KnownHostRepository,
    private val devices: DeviceRepository,
    private val rooms: RoomRepository,
    private val registry: SessionRegistry,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _sessions = MutableStateFlow<Map<ConnectionId, HubSession>>(emptyMap())
    val sessions: StateFlow<Map<ConnectionId, HubSession>> = _sessions.asStateFlow()

    /**
     * The session for [connectionId], connecting if needed. A failed first connection is returned too (its state
     * is [HaConnectionState.Failed]) so the screen can explain it; [reconnect] retries.
     */
    suspend fun open(connectionId: ConnectionId): HubSession = withContext(Dispatchers.IO) { openLocked(connectionId) }

    // Off the main thread: building a client loads the platform trust store from disk (StrictMode, I10).
    private suspend fun openLocked(connectionId: ConnectionId): HubSession = mutex.withLock {
        _sessions.value[connectionId]?.takeIf { it.state.value !is HaConnectionState.Failed && it.state.value !is HaConnectionState.Closed }
            ?.let { return it }
        _sessions.value[connectionId]?.let { stop(it) }
        create(connectionId)
    }

    suspend fun reconnect(connectionId: ConnectionId): HubSession {
        close(connectionId)
        return open(connectionId)
    }

    /** Pins the certificate the user approved and connects again. */
    suspend fun trustAndReconnect(connectionId: ConnectionId, fingerprint: String): HubSession {
        val session = _sessions.value[connectionId]
        val endpoint = session?.endpoint ?: endpointOf(connectionId).first
        knownHosts.save(KnownHost(endpoint.host, endpoint.port, KnownHostKind.WEB_TLS, "x509", fingerprint, clock.instant()))
        return reconnect(connectionId)
    }

    fun close(connectionId: ConnectionId) {
        _sessions.value[connectionId]?.let(::stop)
        _sessions.update { it - connectionId }
    }

    /** Sends [action]; throws NexException on failure (the screen rolls back its optimistic state). */
    suspend fun call(connectionId: ConnectionId, action: HaAction) {
        val session = open(connectionId)
        if (session.state.value !is HaConnectionState.Connected) {
            throw NexException(ErrorKind.UNEXPECTED_DISCONNECT, "Hub not connected", session.endpoint.host)
        }
        session.client.callService(action)
    }

    /** Runs a NexControl [command] on an imported Home Assistant device. */
    suspend fun command(device: Device, command: DeviceCommand) {
        val hub = device.hubConnectionId ?: throw NexException(ErrorKind.NOT_FOUND, "Device has no hub")
        val entityId = (device.endpoint as? DeviceEndpoint.HomeAssistant)?.entityId
            ?: throw NexException(ErrorKind.UNSUPPORTED, "Not a Home Assistant device")
        val session = open(hub)
        val entity = session.entities.value[entityId]
            ?: session.entities.first { it.containsKey(entityId) }[entityId]!!
        val action = HomeAssistantMapper.action(entity, command)
            ?: throw NexException(ErrorKind.UNSUPPORTED, "${command.capabilityId} on $entityId")
        call(hub, action)
    }

    /** Adds [entity] to "my devices", in the NexControl room named like its Home Assistant area. */
    suspend fun import(connectionId: ConnectionId, entity: HaEntity, area: HaArea?): Device {
        val existing = devices.observeAll().first().firstOrNull { it.hubConnectionId == connectionId && it.entityIdOrNull() == entity.entityId }
        if (existing != null) return existing
        val now = clock.instant()
        val snapshot = HomeAssistantMapper.state(entity)
        val device = Device(
            id = DeviceId.random(),
            name = entity.friendlyName,
            type = HomeAssistantMapper.deviceType(entity),
            roomId = area?.let { roomFor(it.name) },
            provider = IotProviderType.HOME_ASSISTANT,
            hubConnectionId = connectionId,
            endpoint = DeviceEndpoint.HomeAssistant(entity.entityId),
            capabilities = HomeAssistantMapper.capabilities(entity),
            lastKnownState = DeviceState(snapshot.values, snapshot.availability, now),
            createdAt = now,
            updatedAt = now,
        )
        devices.upsert(device)
        return device
    }

    suspend fun removeImport(deviceId: DeviceId) = devices.delete(deviceId)

    private suspend fun roomFor(name: String): RoomId {
        rooms.observeAll().first().firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it.id }
        val room = Room(RoomId.random(), name)
        rooms.upsert(room)
        return room.id
    }

    private suspend fun endpointOf(connectionId: ConnectionId): Pair<HaEndpoint, String> {
        val connection = connections.get(connectionId) ?: throw NexException(ErrorKind.NOT_FOUND)
        val config = connection.config as? IotHubConfig ?: throw NexException(ErrorKind.UNSUPPORTED)
        if (config.provider != IotHubType.HOME_ASSISTANT) throw NexException(ErrorKind.UNSUPPORTED, config.provider.displayName)
        if (!config.useTls && !config.allowInsecureRemote && !HostAddress.isLocalNetworkAddress(config.host)) {
            throw NexException(ErrorKind.CLEARTEXT_BLOCKED, host = config.host)
        }
        val pinned = knownHosts.find(config.host, config.port, KnownHostKind.WEB_TLS)?.fingerprint
        return HaEndpoint(config.host, config.port, config.useTls, pinned) to connection.name
    }

    private suspend fun create(connectionId: ConnectionId): HubSession {
        val (endpoint, name) = endpointOf(connectionId)
        val config = connections.get(connectionId)?.config as IotHubConfig
        val credentialId = config.credentialId
            ?: throw NexException(ErrorKind.AUTHENTICATION_FAILED, "No access token saved for this hub", endpoint.host)
        val client = HaWebSocketClient(
            endpoint = endpoint,
            // Read from the vault only when (re)connecting; never logged.
            accessToken = {
                credentials.secret(credentialId)?.reveal()
                    ?: throw NexException(ErrorKind.AUTHENTICATION_FAILED, "Access token missing from the vault", endpoint.host)
            },
            scope = scope,
        )
        val session = HubSession(connectionId, name, endpoint, client)
        _sessions.update { it + (connectionId to session) }
        val startedAt = clock.instant()
        session.jobs = listOf(
            scope.launch {
                combine(client.state, client.latencyMillis) { state, latency -> state to latency }.collect { (state, latency) ->
                    if (state is HaConnectionState.Closed) {
                        registry.remove(session.id)
                    } else {
                        registry.upsert(
                            SessionInfo(
                                session.id, connectionId, ConnectionKind.IOT_HUB, name, state.toSessionState(), startedAt, latency,
                                (state as? HaConnectionState.Failed)?.error?.kind?.name,
                            ),
                        )
                    }
                }
            },
            scope.launch { syncImportedDevices(session) },
            // Areas / names changed on the server, or a reconnect (things may have changed meanwhile): reload.
            scope.launch {
                merge(client.registryChanges, client.state.filterIsInstance<HaConnectionState.Connected>().drop(1).map { })
                    .collectLatest {
                        delay(DIRECTORY_DEBOUNCE_MS)
                        loadDirectory(session)
                    }
            },
        )
        try {
            client.connect()
            connectionService.markConnected(connectionId)
            loadDirectory(session)
        } catch (e: NexException) {
            NexLog.w(TAG) { "Hub $connectionId failed to connect: ${e.kind}" }
        }
        return session
    }

    private suspend fun loadDirectory(session: HubSession) {
        val client = session.client
        runCatching {
            HubDirectory(
                areas = client.areas(),
                devices = client.devices(),
                registry = client.entityRegistry().associateBy { it.entityId },
                locationName = client.config().locationName,
            )
        }.onSuccess { session.directoryFlow.value = it }
            .onFailure { NexLog.w(TAG) { "Registries unavailable: ${it.javaClass.simpleName}" } }
    }

    /** Keeps the stored state of imported devices current while the hub is connected (Home, search, devices). */
    private suspend fun syncImportedDevices(session: HubSession) {
        var written = emptyMap<DeviceId, com.nexcontrol.core.model.DeviceStateSnapshot>()
        combine(session.entities, devices.observeAll()) { entities, all ->
            all.filter { it.hubConnectionId == session.connectionId }.mapNotNull { device ->
                device.entityIdOrNull()?.let(entities::get)?.let { device.id to HomeAssistantMapper.state(it) }
            }
        }.collect { snapshots ->
            snapshots.forEach { (id, snapshot) ->
                if (written[id] != snapshot) devices.updateState(id, DeviceState(snapshot.values, snapshot.availability, clock.instant()))
            }
            written = snapshots.toMap()
        }
    }

    private fun stop(session: HubSession) {
        session.client.close()
        session.jobs.forEach { it.cancel() }
        registry.remove(session.id)
    }

    private companion object {
        const val TAG = "HaSessions"
        const val DIRECTORY_DEBOUNCE_MS = 300L
    }
}

fun Device.entityIdOrNull(): String? = (endpoint as? DeviceEndpoint.HomeAssistant)?.entityId

fun HaConnectionState.toSessionState(): SessionState = when (this) {
    HaConnectionState.Idle, HaConnectionState.Connecting -> SessionState.CONNECTING
    HaConnectionState.Authenticating -> SessionState.AUTHENTICATING
    is HaConnectionState.Connected -> SessionState.CONNECTED
    is HaConnectionState.Reconnecting -> SessionState.RECONNECTING
    is HaConnectionState.Failed -> SessionState.FAILED
    HaConnectionState.Closed -> SessionState.DISCONNECTED
}
