package com.nexcontrol.core.domain.repository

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
import java.time.Instant

/*
 * Persistence contracts. Implementations live in :core:data (Room + DataStore); in-memory fakes live in
 * this module's test fixtures. All are offline-first: they never touch the network.
 */

interface ConnectionRepository {
    fun observeAll(): Flow<List<Connection>>
    fun observe(id: ConnectionId): Flow<Connection?>
    suspend fun get(id: ConnectionId): Connection?
    suspend fun upsert(connection: Connection)
    suspend fun delete(id: ConnectionId)
    suspend fun setFavorite(id: ConnectionId, favorite: Boolean)
    suspend fun markConnected(id: ConnectionId, at: Instant)
}

interface FolderRepository {
    fun observeAll(): Flow<List<Folder>>
    suspend fun upsert(folder: Folder)

    /** Deletes the folder; its connections and sub-folders move to the folder's parent. */
    suspend fun delete(id: FolderId)
}

interface CredentialRepository {
    fun observeAll(): Flow<List<Credential>>
    suspend fun get(id: CredentialId): Credential?
    suspend fun upsert(credential: Credential)
    suspend fun delete(id: CredentialId)
}

interface KnownHostRepository {
    fun observeAll(): Flow<List<KnownHost>>
    suspend fun find(host: String, port: Int, kind: KnownHostKind): KnownHost?
    suspend fun save(knownHost: KnownHost)
    suspend fun delete(host: String, port: Int, kind: KnownHostKind)
}

interface DeviceRepository {
    fun observeAll(): Flow<List<Device>>
    fun observe(id: DeviceId): Flow<Device?>
    suspend fun get(id: DeviceId): Device?
    suspend fun upsert(device: Device)
    suspend fun delete(id: DeviceId)
    suspend fun setFavorite(id: DeviceId, favorite: Boolean)
    suspend fun updateState(id: DeviceId, state: DeviceState)
}

interface RoomRepository {
    fun observeAll(): Flow<List<Room>>
    suspend fun upsert(room: Room)

    /** Devices in the room become unassigned. */
    suspend fun delete(id: RoomId)
}

interface RoutineRepository {
    fun observeAll(): Flow<List<Routine>>
    fun observe(id: RoutineId): Flow<Routine?>
    suspend fun get(id: RoutineId): Routine?
    suspend fun upsert(routine: Routine)
    suspend fun delete(id: RoutineId)
    suspend fun setEnabled(id: RoutineId, enabled: Boolean)
    suspend fun setFavorite(id: RoutineId, favorite: Boolean)
    suspend fun recordRun(id: RoutineId, run: RoutineRun)
}

interface SnippetRepository {
    fun observeAll(): Flow<List<Snippet>>
    suspend fun get(id: SnippetId): Snippet?
    suspend fun upsert(snippet: Snippet)
    suspend fun delete(id: SnippetId)
}

interface QueryHistoryRepository {
    fun observe(connectionId: ConnectionId, limit: Int = DEFAULT_LIMIT): Flow<List<QueryHistoryEntry>>
    suspend fun add(entry: QueryHistoryEntry)
    suspend fun clear(connectionId: ConnectionId)

    companion object { const val DEFAULT_LIMIT = 200 }
}

/** Commands the user typed, used for suggestions. Lines that look like they contain secrets are skipped. */
interface CommandHistoryRepository {
    suspend fun recent(connectionId: ConnectionId?, limit: Int = DEFAULT_LIMIT): List<String>
    suspend fun add(connectionId: ConnectionId?, command: String)
    suspend fun clearAll()

    companion object { const val DEFAULT_LIMIT = 500 }
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)

    suspend fun pinHash(): String?
    suspend fun setPinHash(encoded: String?)
    suspend fun pinAttemptState(): PinAttemptState
    suspend fun setPinAttemptState(state: PinAttemptState)

    /** The encoded [com.nexcontrol.core.security.BiometricToken] of biometric unlock; null when it is off. */
    suspend fun biometricToken(): String?
    suspend fun setBiometricToken(encoded: String?)
}
