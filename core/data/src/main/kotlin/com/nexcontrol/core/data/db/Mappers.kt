package com.nexcontrol.core.data.db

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
import com.nexcontrol.core.model.DeviceStateSnapshot
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.model.IotProviderType
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.ModelJson
import com.nexcontrol.core.model.QueryHistoryEntry
import com.nexcontrol.core.model.Room
import com.nexcontrol.core.model.RoomId
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.RoutineDefinition
import com.nexcontrol.core.model.RoutineId
import com.nexcontrol.core.model.RoutineRun
import com.nexcontrol.core.model.RoutineRunOutcome
import com.nexcontrol.core.model.Snippet
import com.nexcontrol.core.model.SnippetId
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant

private val capabilityList = ListSerializer(Capability.serializer())
private val logLines = ListSerializer(String.serializer())

/** Enum columns are stored by name; unknown values (from a newer app version) fall back safely. */
private inline fun <reified E : Enum<E>> enumOr(value: String, fallback: E): E =
    runCatching { enumValueOf<E>(value) }.getOrDefault(fallback)

fun ConnectionWithTags.toModel(): Connection = Connection(
    id = ConnectionId(connection.id),
    name = connection.name,
    description = connection.description,
    folderId = connection.folderId?.let(::FolderId),
    tags = tags.map { it.tag }.toSortedSet(),
    favorite = connection.favorite,
    environment = enumOr(connection.environment, ConnectionEnvironment.NONE),
    config = ModelJson.decodeFromString(ConnectionConfig.serializer(), connection.configJson),
    createdAt = Instant.ofEpochMilli(connection.createdAt),
    updatedAt = Instant.ofEpochMilli(connection.updatedAt),
    lastConnectedAt = connection.lastConnectedAt?.let(Instant::ofEpochMilli),
)

fun Connection.toEntity() = ConnectionEntity(
    id = id.value,
    name = name,
    description = description,
    folderId = folderId?.value,
    kind = kind.name,
    favorite = favorite,
    environment = environment.name,
    configJson = ModelJson.encodeToString(ConnectionConfig.serializer(), config),
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    lastConnectedAt = lastConnectedAt?.toEpochMilli(),
)

fun Connection.tagEntities() = tags.map { ConnectionTagEntity(id.value, it) }

fun FolderEntity.toModel() = Folder(FolderId(id), name, parentId?.let(::FolderId), sortOrder)
fun Folder.toEntity() = FolderEntity(id.value, name, parentId?.value, sortOrder)

fun CredentialEntity.toModel() =
    Credential(CredentialId(id), enumOr(kind, CredentialKind.PASSWORD), label, publicInfo, Instant.ofEpochMilli(createdAt))

fun Credential.toEntity() = CredentialEntity(id.value, kind.name, label, publicInfo, createdAt.toEpochMilli())

fun KnownHostEntity.toModel() =
    KnownHost(host, port, enumOr(kind, KnownHostKind.SSH), keyType, fingerprint, Instant.ofEpochMilli(addedAt))

fun KnownHost.toEntity() = KnownHostEntity(host.lowercase(), port, kind.name, keyType, fingerprint, addedAt.toEpochMilli())

fun RoomEntity.toModel() = Room(RoomId(id), name, home, sortOrder)
fun Room.toEntity() = RoomEntity(id.value, name, home, sortOrder)

fun DeviceEntity.toModel(): Device {
    val snapshot = ModelJson.decodeFromString(DeviceStateSnapshot.serializer(), stateJson)
    return Device(
        id = DeviceId(id),
        name = name,
        type = enumOr(type, DeviceType.OTHER),
        roomId = roomId?.let(::RoomId),
        provider = enumOr(provider, IotProviderType.HTTP_GENERIC),
        hubConnectionId = hubConnectionId?.let(::ConnectionId),
        endpoint = ModelJson.decodeFromString(DeviceEndpoint.serializer(), endpointJson),
        capabilities = ModelJson.decodeFromString(capabilityList, capabilitiesJson),
        favorite = favorite,
        credentialId = credentialId?.let(::CredentialId),
        lastKnownState = DeviceState(snapshot.values, snapshot.availability, lastSeen?.let(Instant::ofEpochMilli)),
        createdAt = Instant.ofEpochMilli(createdAt),
        updatedAt = Instant.ofEpochMilli(updatedAt),
    )
}

fun Device.toEntity() = DeviceEntity(
    id = id.value,
    name = name,
    type = type.name,
    roomId = roomId?.value,
    provider = provider.name,
    hubConnectionId = hubConnectionId?.value,
    endpointJson = ModelJson.encodeToString(DeviceEndpoint.serializer(), endpoint),
    capabilitiesJson = ModelJson.encodeToString(capabilityList, capabilities),
    favorite = favorite,
    credentialId = credentialId?.value,
    stateJson = lastKnownState.toJson(),
    lastSeen = lastKnownState.lastSeen?.toEpochMilli(),
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

fun DeviceState.toJson(): String =
    ModelJson.encodeToString(DeviceStateSnapshot.serializer(), DeviceStateSnapshot(values, availability))

fun RoutineEntity.toModel(lastRun: RoutineRun?) = Routine(
    id = RoutineId(id),
    name = name,
    enabled = enabled,
    favorite = favorite,
    definition = ModelJson.decodeFromString(RoutineDefinition.serializer(), definitionJson),
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    lastRun = lastRun,
)

fun Routine.toEntity() = RoutineEntity(
    id = id.value,
    name = name,
    enabled = enabled,
    favorite = favorite,
    definitionJson = ModelJson.encodeToString(RoutineDefinition.serializer(), definition),
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

fun RoutineRunEntity.toModel() = RoutineRun(
    startedAt = Instant.ofEpochMilli(startedAt),
    finishedAt = Instant.ofEpochMilli(finishedAt),
    outcome = enumOr(outcome, RoutineRunOutcome.FAILURE),
    trigger = trigger,
    log = ModelJson.decodeFromString(logLines, logJson),
)

fun RoutineRun.toEntity(routineId: RoutineId) = RoutineRunEntity(
    routineId = routineId.value,
    startedAt = startedAt.toEpochMilli(),
    finishedAt = finishedAt.toEpochMilli(),
    outcome = outcome.name,
    trigger = trigger,
    logJson = ModelJson.encodeToString(logLines, log),
)

fun SnippetEntity.toModel() = Snippet(SnippetId(id), name, command, description)
fun Snippet.toEntity() = SnippetEntity(id.value, name, command, description)

fun QueryHistoryEntity.toModel() = QueryHistoryEntry(
    id, ConnectionId(connectionId), sql, Instant.ofEpochMilli(executedAt), durationMillis, rowCount, success,
)
