package com.nexcontrol.core.data.repository

import com.nexcontrol.core.data.db.CommandHistoryEntity
import com.nexcontrol.core.data.db.ConnectionDao
import com.nexcontrol.core.data.db.CredentialDao
import com.nexcontrol.core.data.db.DeviceDao
import com.nexcontrol.core.data.db.FolderDao
import com.nexcontrol.core.data.db.HistoryDao
import com.nexcontrol.core.data.db.KnownHostDao
import com.nexcontrol.core.data.db.QueryHistoryEntity
import com.nexcontrol.core.data.db.RoomDao
import com.nexcontrol.core.data.db.RoutineDao
import com.nexcontrol.core.data.db.SecretDao
import com.nexcontrol.core.data.db.SecretEntity
import com.nexcontrol.core.data.db.SnippetDao
import com.nexcontrol.core.data.db.tagEntities
import com.nexcontrol.core.data.db.toEntity
import com.nexcontrol.core.data.db.toJson
import com.nexcontrol.core.data.db.toModel
import com.nexcontrol.core.domain.repository.CommandHistoryRepository
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.CredentialRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.FolderRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.domain.repository.QueryHistoryRepository
import com.nexcontrol.core.domain.repository.RoomRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.domain.repository.SnippetRepository
import com.nexcontrol.core.logging.Redactor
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
import com.nexcontrol.core.security.EncryptedBlob
import com.nexcontrol.core.security.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

class RoomConnectionRepository @Inject constructor(private val dao: ConnectionDao) : ConnectionRepository {
    override fun observeAll(): Flow<List<Connection>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override fun observe(id: ConnectionId): Flow<Connection?> = dao.observe(id.value).map { it?.toModel() }
    override suspend fun get(id: ConnectionId): Connection? = dao.get(id.value)?.toModel()
    override suspend fun upsert(connection: Connection) = dao.upsertWithTags(connection.toEntity(), connection.tagEntities())
    override suspend fun delete(id: ConnectionId) = dao.delete(id.value)
    override suspend fun setFavorite(id: ConnectionId, favorite: Boolean) = dao.setFavorite(id.value, favorite)
    override suspend fun markConnected(id: ConnectionId, at: Instant) = dao.markConnected(id.value, at.toEpochMilli())
}

class RoomFolderRepository @Inject constructor(private val dao: FolderDao) : FolderRepository {
    override fun observeAll(): Flow<List<Folder>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override suspend fun upsert(folder: Folder) = dao.upsert(folder.toEntity())
    override suspend fun delete(id: FolderId) = dao.deleteAndReparent(id.value)
}

class RoomCredentialRepository @Inject constructor(private val dao: CredentialDao) : CredentialRepository {
    override fun observeAll(): Flow<List<Credential>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override suspend fun get(id: CredentialId): Credential? = dao.get(id.value)?.toModel()
    override suspend fun upsert(credential: Credential) = dao.upsert(credential.toEntity())
    override suspend fun delete(id: CredentialId) = dao.delete(id.value)
}

/** Stores only ciphertext produced by the Keystore-backed cipher. */
class RoomSecretStore @Inject constructor(private val dao: SecretDao) : SecretStore {
    override suspend fun put(key: String, blob: EncryptedBlob) =
        dao.upsert(SecretEntity(key, blob.keyVersion, blob.iv, blob.ciphertext))

    override suspend fun get(key: String): EncryptedBlob? =
        dao.get(key)?.let { EncryptedBlob(it.keyVersion, it.iv, it.ciphertext) }

    override suspend fun delete(key: String) = dao.delete(key)
    override suspend fun keys(): List<String> = dao.keys()
}

class RoomKnownHostRepository @Inject constructor(private val dao: KnownHostDao) : KnownHostRepository {
    override fun observeAll(): Flow<List<KnownHost>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override suspend fun find(host: String, port: Int, kind: KnownHostKind): KnownHost? =
        dao.find(host.lowercase(), port, kind.name)?.toModel()

    override suspend fun save(knownHost: KnownHost) = dao.upsert(knownHost.toEntity())
    override suspend fun delete(host: String, port: Int, kind: KnownHostKind) = dao.delete(host.lowercase(), port, kind.name)
}

class RoomRoomRepository @Inject constructor(private val dao: RoomDao) : RoomRepository {
    override fun observeAll(): Flow<List<Room>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override suspend fun upsert(room: Room) = dao.upsert(room.toEntity())
    override suspend fun delete(id: RoomId) = dao.delete(id.value)
}

class RoomDeviceRepository @Inject constructor(private val dao: DeviceDao) : DeviceRepository {
    override fun observeAll(): Flow<List<Device>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override fun observe(id: DeviceId): Flow<Device?> = dao.observe(id.value).map { it?.toModel() }
    override suspend fun get(id: DeviceId): Device? = dao.get(id.value)?.toModel()
    override suspend fun upsert(device: Device) = dao.upsert(device.toEntity())
    override suspend fun delete(id: DeviceId) = dao.delete(id.value)
    override suspend fun setFavorite(id: DeviceId, favorite: Boolean) = dao.setFavorite(id.value, favorite)
    override suspend fun updateState(id: DeviceId, state: DeviceState) =
        dao.updateState(id.value, state.toJson(), state.lastSeen?.toEpochMilli())
}

class RoomRoutineRepository @Inject constructor(private val dao: RoutineDao) : RoutineRepository {
    private val lastRuns: Flow<Map<String, RoutineRun>> = dao.observeRuns().map { runs ->
        runs.groupBy { it.routineId }.mapValues { (_, list) -> list.first().toModel() }
    }

    override fun observeAll(): Flow<List<Routine>> =
        combine(dao.observeAll(), lastRuns) { routines, runs -> routines.map { it.toModel(runs[it.id]) } }

    override fun observe(id: RoutineId): Flow<Routine?> =
        combine(dao.observe(id.value), lastRuns) { routine, runs -> routine?.toModel(runs[routine.id]) }

    override suspend fun get(id: RoutineId): Routine? = dao.get(id.value)?.toModel(null)
    override suspend fun upsert(routine: Routine) = dao.upsert(routine.toEntity())
    override suspend fun delete(id: RoutineId) = dao.delete(id.value)
    override suspend fun setEnabled(id: RoutineId, enabled: Boolean) = dao.setEnabled(id.value, enabled)
    override suspend fun setFavorite(id: RoutineId, favorite: Boolean) = dao.setFavorite(id.value, favorite)

    override suspend fun recordRun(id: RoutineId, run: RoutineRun) {
        dao.insertRun(run.toEntity(id))
        dao.pruneRuns(id.value, KEEP_RUNS)
    }

    private companion object { const val KEEP_RUNS = 50 }
}

class RoomSnippetRepository @Inject constructor(private val dao: SnippetDao) : SnippetRepository {
    override fun observeAll(): Flow<List<Snippet>> = dao.observeAll().map { list -> list.map { it.toModel() } }
    override suspend fun get(id: SnippetId): Snippet? = dao.get(id.value)?.toModel()
    override suspend fun upsert(snippet: Snippet) = dao.upsert(snippet.toEntity())
    override suspend fun delete(id: SnippetId) = dao.delete(id.value)
}

class RoomQueryHistoryRepository @Inject constructor(private val dao: HistoryDao) : QueryHistoryRepository {
    override fun observe(connectionId: ConnectionId, limit: Int): Flow<List<QueryHistoryEntry>> =
        dao.observeQueries(connectionId.value, limit).map { list -> list.map { it.toModel() } }

    override suspend fun add(entry: QueryHistoryEntry) {
        // Statements such as ALTER USER … PASSWORD '…' must not persist their secrets.
        dao.insertQuery(
            QueryHistoryEntity(
                connectionId = entry.connectionId.value,
                sql = Redactor.redact(entry.sql),
                executedAt = entry.executedAt.toEpochMilli(),
                durationMillis = entry.durationMillis,
                rowCount = entry.rowCount,
                success = entry.success,
            ),
        )
        dao.pruneQueries(entry.connectionId.value, QueryHistoryRepository.DEFAULT_LIMIT)
    }

    override suspend fun clear(connectionId: ConnectionId) = dao.clearQueries(connectionId.value)
}

class RoomCommandHistoryRepository @Inject constructor(private val dao: HistoryDao) : CommandHistoryRepository {
    override suspend fun recent(connectionId: ConnectionId?, limit: Int): List<String> =
        dao.recentCommands(connectionId?.value, limit)

    override suspend fun add(connectionId: ConnectionId?, command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_COMMAND_LENGTH) return
        // Skip anything the redactor would alter: it probably contains a secret (e.g. `mysql -pXYZ`).
        if (Redactor.redact(trimmed) != trimmed || SECRET_FLAG.containsMatchIn(trimmed)) return
        dao.insertCommand(CommandHistoryEntity(connectionId = connectionId?.value, command = trimmed, executedAt = System.currentTimeMillis()))
        dao.pruneCommands(CommandHistoryRepository.DEFAULT_LIMIT * 4)
    }

    override suspend fun clearAll() = dao.clearCommands()

    private companion object {
        const val MAX_COMMAND_LENGTH = 500
        val SECRET_FLAG = Regex("(^|\\s)(-p\\S+|--password(=|\\s)\\S+|sshpass\\s)")
    }
}
