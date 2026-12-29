package com.nexcontrol.core.domain.backup

import com.nexcontrol.core.model.Capability
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionEnvironment
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.Credential
import com.nexcontrol.core.model.CredentialId
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.DeviceEndpoint
import com.nexcontrol.core.model.DeviceId
import com.nexcontrol.core.model.DeviceState
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.model.IotProviderType
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.Room
import com.nexcontrol.core.model.RoomId
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.RoutineDefinition
import com.nexcontrol.core.model.RoutineId
import com.nexcontrol.core.model.Snippet
import com.nexcontrol.core.model.SnippetId
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * The JSON document inside an encrypted NXBK container. Versioned independently of the app so old
 * backups stay importable. Device runtime state and session data are intentionally not included.
 */
@Serializable
data class BackupDocument(
    val formatVersion: Int = CURRENT_VERSION,
    val createdAtEpochMillis: Long,
    val appVersion: String,
    val connections: List<ConnectionDto> = emptyList(),
    val folders: List<FolderDto> = emptyList(),
    val credentials: List<CredentialDto> = emptyList(),
    val knownHosts: List<KnownHostDto> = emptyList(),
    val rooms: List<RoomDto> = emptyList(),
    val devices: List<DeviceDto> = emptyList(),
    val routines: List<RoutineDto> = emptyList(),
    val snippets: List<SnippetDto> = emptyList(),
    /** Vault storage key -> secret. Present only when the user chose to include credentials. */
    val secrets: Map<String, String> = emptyMap(),
) {
    companion object { const val CURRENT_VERSION = 1 }
}

@Serializable
data class ConnectionDto(
    val id: String,
    val name: String,
    val description: String,
    val folderId: String?,
    val tags: Set<String>,
    val favorite: Boolean,
    val environment: ConnectionEnvironment,
    val config: ConnectionConfig,
    val createdAt: Long,
    val updatedAt: Long,
    val lastConnectedAt: Long?,
)

@Serializable
data class FolderDto(val id: String, val name: String, val parentId: String?, val sortOrder: Int)

@Serializable
data class CredentialDto(val id: String, val kind: CredentialKind, val label: String, val publicInfo: String, val createdAt: Long)

@Serializable
data class KnownHostDto(
    val host: String,
    val port: Int,
    val kind: KnownHostKind,
    val keyType: String,
    val fingerprint: String,
    val addedAt: Long,
)

@Serializable
data class RoomDto(val id: String, val name: String, val home: String, val sortOrder: Int)

@Serializable
data class DeviceDto(
    val id: String,
    val name: String,
    val type: DeviceType,
    val roomId: String?,
    val provider: IotProviderType,
    val hubConnectionId: String?,
    val endpoint: DeviceEndpoint,
    val capabilities: List<Capability>,
    val favorite: Boolean,
    val credentialId: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class RoutineDto(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val favorite: Boolean,
    val definition: RoutineDefinition,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class SnippetDto(val id: String, val name: String, val command: String, val description: String)

internal fun Connection.toDto() = ConnectionDto(
    id.value, name, description, folderId?.value, tags, favorite, environment, config,
    createdAt.toEpochMilli(), updatedAt.toEpochMilli(), lastConnectedAt?.toEpochMilli(),
)

internal fun ConnectionDto.toModel() = Connection(
    ConnectionId(id), name, description, folderId?.let(::FolderId), tags, favorite, environment, config,
    Instant.ofEpochMilli(createdAt), Instant.ofEpochMilli(updatedAt), lastConnectedAt?.let(Instant::ofEpochMilli),
)

internal fun Folder.toDto() = FolderDto(id.value, name, parentId?.value, sortOrder)
internal fun FolderDto.toModel() = Folder(FolderId(id), name, parentId?.let(::FolderId), sortOrder)

internal fun Credential.toDto() = CredentialDto(id.value, kind, label, publicInfo, createdAt.toEpochMilli())
internal fun CredentialDto.toModel() = Credential(CredentialId(id), kind, label, publicInfo, Instant.ofEpochMilli(createdAt))

internal fun KnownHost.toDto() = KnownHostDto(host, port, kind, keyType, fingerprint, addedAt.toEpochMilli())
internal fun KnownHostDto.toModel() = KnownHost(host, port, kind, keyType, fingerprint, Instant.ofEpochMilli(addedAt))

internal fun Room.toDto() = RoomDto(id.value, name, home, sortOrder)
internal fun RoomDto.toModel() = Room(RoomId(id), name, home, sortOrder)

internal fun Device.toDto() = DeviceDto(
    id.value, name, type, roomId?.value, provider, hubConnectionId?.value, endpoint, capabilities, favorite,
    credentialId?.value, createdAt.toEpochMilli(), updatedAt.toEpochMilli(),
)

internal fun DeviceDto.toModel() = Device(
    DeviceId(id), name, type, roomId?.let(::RoomId), provider, hubConnectionId?.let(::ConnectionId), endpoint,
    capabilities, favorite, credentialId?.let(::CredentialId), DeviceState.Unknown,
    Instant.ofEpochMilli(createdAt), Instant.ofEpochMilli(updatedAt),
)

internal fun Routine.toDto() = RoutineDto(
    id.value, name, enabled, favorite, definition, createdAt.toEpochMilli(), updatedAt.toEpochMilli(),
)

internal fun RoutineDto.toModel() = Routine(
    RoutineId(id), name, enabled, favorite, definition, Instant.ofEpochMilli(createdAt), Instant.ofEpochMilli(updatedAt),
)

internal fun Snippet.toDto() = SnippetDto(id.value, name, command, description)
internal fun SnippetDto.toModel() = Snippet(SnippetId(id), name, command, description)
