package com.nexcontrol.core.domain.testing

import com.nexcontrol.core.domain.repository.CommandHistoryRepository
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.CredentialRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.FolderRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.domain.repository.QueryHistoryRepository
import com.nexcontrol.core.domain.repository.RoomRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.domain.repository.SnippetRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.Credential
import com.nexcontrol.core.model.CredentialId
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.DeviceId
import com.nexcontrol.core.model.DeviceState
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.QueryHistoryEntry
import com.nexcontrol.core.model.Room
import com.nexcontrol.core.model.RoomId
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.RoutineId
import com.nexcontrol.core.model.RoutineRun
import com.nexcontrol.core.model.Snippet
import com.nexcontrol.core.model.SnippetId
import com.nexcontrol.core.security.PinAttemptState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Instant

/** Generic keyed in-memory table backing the fakes below. */
open class InMemoryTable<K, V>(private val keyOf: (V) -> K) {
    val state = MutableStateFlow<Map<K, V>>(linkedMapOf())
    fun all(): Flow<List<V>> = state.map { it.values.toList() }
    fun one(key: K): Flow<V?> = state.map { it[key] }
    fun get(key: K): V? = state.value[key]
    fun put(value: V) = state.update { LinkedHashMap(it).apply { put(keyOf(value), value) } }
    fun remove(key: K) = state.update { LinkedHashMap(it).apply { remove(key) } }
    fun modify(key: K, f: (V) -> V) = state.update { m -> m[key]?.let { LinkedHashMap(m).apply { put(key, f(it)) } } ?: m }
}

class InMemoryConnectionRepository : ConnectionRepository {
    val table = InMemoryTable<ConnectionId, Connection> { it.id }
    override fun observeAll() = table.all()
    override fun observe(id: ConnectionId) = table.one(id)
    override suspend fun get(id: ConnectionId) = table.get(id)
    override suspend fun upsert(connection: Connection) = table.put(connection)
    override suspend fun delete(id: ConnectionId) = table.remove(id)
    override suspend fun setFavorite(id: ConnectionId, favorite: Boolean) = table.modify(id) { it.copy(favorite = favorite) }
    override suspend fun markConnected(id: ConnectionId, at: Instant) = table.modify(id) { it.copy(lastConnectedAt = at) }
}

class InMemoryFolderRepository(private val connections: InMemoryConnectionRepository? = null) : FolderRepository {
    val table = InMemoryTable<FolderId, Folder> { it.id }
    override fun observeAll() = table.all()
    override suspend fun upsert(folder: Folder) = table.put(folder)
    override suspend fun delete(id: FolderId) {
        val parent = table.get(id)?.parentId
        table.state.value.values.filter { it.parentId == id }.forEach { table.put(it.copy(parentId = parent)) }
        connections?.table?.state?.value?.values?.filter { it.folderId == id }?.forEach {
            connections.table.put(it.copy(folderId = parent))
        }
        table.remove(id)
    }
}

class InMemoryCredentialRepository : CredentialRepository {
    val table = InMemoryTable<CredentialId, Credential> { it.id }
    override fun observeAll() = table.all()
    override suspend fun get(id: CredentialId) = table.get(id)
    override suspend fun upsert(credential: Credential) = table.put(credential)
    override suspend fun delete(id: CredentialId) = table.remove(id)
}

class InMemoryKnownHostRepository : KnownHostRepository {
    val table = InMemoryTable<Triple<String, Int, KnownHostKind>, KnownHost> { Triple(it.host.lowercase(), it.port, it.kind) }
    override fun observeAll() = table.all()
    override suspend fun find(host: String, port: Int, kind: KnownHostKind) = table.get(Triple(host.lowercase(), port, kind))
    override suspend fun save(knownHost: KnownHost) = table.put(knownHost)
    override suspend fun delete(host: String, port: Int, kind: KnownHostKind) = table.remove(Triple(host.lowercase(), port, kind))
}

class InMemoryDeviceRepository : DeviceRepository {
    val table = InMemoryTable<DeviceId, Device> { it.id }
    override fun observeAll() = table.all()
    override fun observe(id: DeviceId) = table.one(id)
    override suspend fun get(id: DeviceId) = table.get(id)
    override suspend fun upsert(device: Device) = table.put(device)
    override suspend fun delete(id: DeviceId) = table.remove(id)
    override suspend fun setFavorite(id: DeviceId, favorite: Boolean) = table.modify(id) { it.copy(favorite = favorite) }
    override suspend fun updateState(id: DeviceId, state: DeviceState) = table.modify(id) { it.copy(lastKnownState = state) }
}

class InMemoryRoomRepository : RoomRepository {
    val table = InMemoryTable<RoomId, Room> { it.id }
    override fun observeAll() = table.all()
    override suspend fun upsert(room: Room) = table.put(room)
    override suspend fun delete(id: RoomId) = table.remove(id)
}

class InMemoryRoutineRepository : RoutineRepository {
    val table = InMemoryTable<RoutineId, Routine> { it.id }
    override fun observeAll() = table.all()
    override fun observe(id: RoutineId) = table.one(id)
    override suspend fun get(id: RoutineId) = table.get(id)
    override suspend fun upsert(routine: Routine) = table.put(routine)
    override suspend fun delete(id: RoutineId) = table.remove(id)
    override suspend fun setEnabled(id: RoutineId, enabled: Boolean) = table.modify(id) { it.copy(enabled = enabled) }
    override suspend fun setFavorite(id: RoutineId, favorite: Boolean) = table.modify(id) { it.copy(favorite = favorite) }
    override suspend fun recordRun(id: RoutineId, run: RoutineRun) = table.modify(id) { it.copy(lastRun = run) }
}

class InMemorySnippetRepository : SnippetRepository {
    val table = InMemoryTable<SnippetId, Snippet> { it.id }
    override fun observeAll() = table.all()
    override suspend fun get(id: SnippetId) = table.get(id)
    override suspend fun upsert(snippet: Snippet) = table.put(snippet)
    override suspend fun delete(id: SnippetId) = table.remove(id)
}

class InMemoryQueryHistoryRepository : QueryHistoryRepository {
    private val entries = MutableStateFlow<List<QueryHistoryEntry>>(emptyList())
    override fun observe(connectionId: ConnectionId, limit: Int) =
        entries.map { list -> list.filter { it.connectionId == connectionId }.sortedByDescending { it.executedAt }.take(limit) }
    override suspend fun add(entry: QueryHistoryEntry) = entries.update { it + entry.copy(id = it.size + 1L) }
    override suspend fun clear(connectionId: ConnectionId) = entries.update { l -> l.filterNot { it.connectionId == connectionId } }
}

class InMemoryCommandHistoryRepository : CommandHistoryRepository {
    private val commands = mutableListOf<Pair<ConnectionId?, String>>()
    override suspend fun recent(connectionId: ConnectionId?, limit: Int) =
        commands.asReversed().filter { connectionId == null || it.first == connectionId }.map { it.second }.distinct().take(limit)
    override suspend fun add(connectionId: ConnectionId?, command: String) { commands += connectionId to command }
    override suspend fun clearAll() = commands.clear()
}

class InMemorySettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    private var pin: String? = null
    private var attempts = PinAttemptState()
    private var token: String? = null
    override val settings: Flow<AppSettings> = state
    override suspend fun current() = state.first()
    override suspend fun update(transform: (AppSettings) -> AppSettings) = state.update(transform)
    override suspend fun pinHash() = pin
    override suspend fun setPinHash(encoded: String?) { pin = encoded }
    override suspend fun pinAttemptState() = attempts
    override suspend fun setPinAttemptState(state: PinAttemptState) { attempts = state }
    override suspend fun biometricToken() = token
    override suspend fun setBiometricToken(encoded: String?) { token = encoded }
}

/** All fakes wired together, mirroring the production object graph. */
class FakeRepositories {
    val connections = InMemoryConnectionRepository()
    val folders = InMemoryFolderRepository(connections)
    val credentials = InMemoryCredentialRepository()
    val knownHosts = InMemoryKnownHostRepository()
    val devices = InMemoryDeviceRepository()
    val rooms = InMemoryRoomRepository()
    val routines = InMemoryRoutineRepository()
    val snippets = InMemorySnippetRepository()
    val queryHistory = InMemoryQueryHistoryRepository()
    val commandHistory = InMemoryCommandHistoryRepository()
    val settings = InMemorySettingsRepository()
}
