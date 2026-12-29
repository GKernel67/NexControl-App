package com.nexcontrol.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/*
 * Schema notes:
 *  - No column ever contains a password, key or token. Secrets live in `secrets` as AES-GCM
 *    ciphertext produced by the Android Keystore.
 *  - Protocol specific settings are JSON documents (versioned by kotlinx.serialization) so new
 *    protocol options do not require migrations; searchable/common fields are real columns.
 */

@Entity(
    tableName = "folders",
    foreignKeys = [ForeignKey(FolderEntity::class, ["id"], ["parent_id"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("parent_id")],
)
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "connections",
    foreignKeys = [ForeignKey(FolderEntity::class, ["id"], ["folder_id"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("folder_id"), Index("kind")],
)
data class ConnectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    @ColumnInfo(name = "folder_id") val folderId: String?,
    val kind: String,
    val favorite: Boolean,
    val environment: String,
    @ColumnInfo(name = "config_json") val configJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_connected_at") val lastConnectedAt: Long?,
)

@Entity(
    tableName = "connection_tags",
    primaryKeys = ["connection_id", "tag"],
    foreignKeys = [ForeignKey(ConnectionEntity::class, ["id"], ["connection_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tag")],
)
data class ConnectionTagEntity(
    @ColumnInfo(name = "connection_id") val connectionId: String,
    val tag: String,
)

data class ConnectionWithTags(
    @Embedded val connection: ConnectionEntity,
    @Relation(parentColumn = "id", entityColumn = "connection_id")
    val tags: List<ConnectionTagEntity>,
)

@Entity(tableName = "credentials")
data class CredentialEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val label: String,
    @ColumnInfo(name = "public_info") val publicInfo: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Encrypted secret material. [storageKey] is `<credentialId>/<slot>`. */
@Entity(tableName = "secrets")
data class SecretEntity(
    @PrimaryKey @ColumnInfo(name = "storage_key") val storageKey: String,
    @ColumnInfo(name = "key_version") val keyVersion: Int,
    val iv: ByteArray,
    val ciphertext: ByteArray,
) {
    // ByteArray properties need content-based equality to be meaningful in a data class.
    override fun equals(other: Any?): Boolean =
        other is SecretEntity && other.storageKey == storageKey && other.keyVersion == keyVersion &&
            other.iv.contentEquals(iv) && other.ciphertext.contentEquals(ciphertext)

    override fun hashCode(): Int = storageKey.hashCode()
}

@Entity(tableName = "known_hosts", primaryKeys = ["host", "port", "kind"])
data class KnownHostEntity(
    val host: String,
    val port: Int,
    val kind: String,
    @ColumnInfo(name = "key_type") val keyType: String,
    val fingerprint: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

@Entity(tableName = "rooms")
data class RoomEntity(
    @PrimaryKey val id: String,
    val name: String,
    val home: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "devices",
    foreignKeys = [
        ForeignKey(RoomEntity::class, ["id"], ["room_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(ConnectionEntity::class, ["id"], ["hub_connection_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("room_id"), Index("hub_connection_id")],
)
data class DeviceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    @ColumnInfo(name = "room_id") val roomId: String?,
    val provider: String,
    @ColumnInfo(name = "hub_connection_id") val hubConnectionId: String?,
    @ColumnInfo(name = "endpoint_json") val endpointJson: String,
    @ColumnInfo(name = "capabilities_json") val capabilitiesJson: String,
    val favorite: Boolean,
    @ColumnInfo(name = "credential_id") val credentialId: String?,
    @ColumnInfo(name = "state_json") val stateJson: String,
    @ColumnInfo(name = "last_seen") val lastSeen: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey val id: String,
    val name: String,
    val enabled: Boolean,
    val favorite: Boolean,
    @ColumnInfo(name = "definition_json") val definitionJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "routine_runs",
    foreignKeys = [ForeignKey(RoutineEntity::class, ["id"], ["routine_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("routine_id")],
)
data class RoutineRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "routine_id") val routineId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long,
    val outcome: String,
    val trigger: String,
    @ColumnInfo(name = "log_json") val logJson: String,
)

@Entity(tableName = "snippets")
data class SnippetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val command: String,
    val description: String,
)

@Entity(
    tableName = "query_history",
    foreignKeys = [ForeignKey(ConnectionEntity::class, ["id"], ["connection_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("connection_id"), Index("executed_at")],
)
data class QueryHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "connection_id") val connectionId: String,
    val sql: String,
    @ColumnInfo(name = "executed_at") val executedAt: Long,
    @ColumnInfo(name = "duration_millis") val durationMillis: Long,
    @ColumnInfo(name = "row_count") val rowCount: Long?,
    val success: Boolean,
)

@Entity(
    tableName = "command_history",
    foreignKeys = [ForeignKey(ConnectionEntity::class, ["id"], ["connection_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("connection_id")],
)
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "connection_id") val connectionId: String?,
    val command: String,
    @ColumnInfo(name = "executed_at") val executedAt: Long,
)
