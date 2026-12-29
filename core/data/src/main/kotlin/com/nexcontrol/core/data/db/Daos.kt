package com.nexcontrol.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ConnectionDao {
    @Transaction
    @Query("SELECT * FROM connections ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<ConnectionWithTags>>

    @Transaction
    @Query("SELECT * FROM connections WHERE id = :id")
    fun observe(id: String): Flow<ConnectionWithTags?>

    @Transaction
    @Query("SELECT * FROM connections WHERE id = :id")
    suspend fun get(id: String): ConnectionWithTags?

    @Upsert
    suspend fun upsert(entity: ConnectionEntity)

    @Query("DELETE FROM connection_tags WHERE connection_id = :id")
    suspend fun clearTags(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<ConnectionTagEntity>)

    @Transaction
    suspend fun upsertWithTags(entity: ConnectionEntity, tags: List<ConnectionTagEntity>) {
        upsert(entity)
        clearTags(entity.id)
        insertTags(tags)
    }

    @Query("DELETE FROM connections WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE connections SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE connections SET last_connected_at = :at WHERE id = :id")
    suspend fun markConnected(id: String, at: Long)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY sort_order, name COLLATE NOCASE")
    fun observeAll(): Flow<List<FolderEntity>>

    @Upsert
    suspend fun upsert(entity: FolderEntity)

    @Query("SELECT parent_id FROM folders WHERE id = :id")
    suspend fun parentOf(id: String): String?

    @Query("UPDATE connections SET folder_id = :parent WHERE folder_id = :id")
    suspend fun reparentConnections(id: String, parent: String?)

    @Query("UPDATE folders SET parent_id = :parent WHERE parent_id = :id")
    suspend fun reparentFolders(id: String, parent: String?)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteRow(id: String)

    @Transaction
    suspend fun deleteAndReparent(id: String) {
        val parent = parentOf(id)
        reparentConnections(id, parent)
        reparentFolders(id, parent)
        deleteRow(id)
    }
}

@Dao
interface CredentialDao {
    @Query("SELECT * FROM credentials ORDER BY label COLLATE NOCASE")
    fun observeAll(): Flow<List<CredentialEntity>>

    @Query("SELECT * FROM credentials WHERE id = :id")
    suspend fun get(id: String): CredentialEntity?

    @Upsert
    suspend fun upsert(entity: CredentialEntity)

    @Query("DELETE FROM credentials WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SecretDao {
    @Upsert
    suspend fun upsert(entity: SecretEntity)

    @Query("SELECT * FROM secrets WHERE storage_key = :key")
    suspend fun get(key: String): SecretEntity?

    @Query("DELETE FROM secrets WHERE storage_key = :key")
    suspend fun delete(key: String)

    @Query("SELECT storage_key FROM secrets")
    suspend fun keys(): List<String>
}

@Dao
interface KnownHostDao {
    @Query("SELECT * FROM known_hosts ORDER BY host")
    fun observeAll(): Flow<List<KnownHostEntity>>

    @Query("SELECT * FROM known_hosts WHERE host = :host AND port = :port AND kind = :kind")
    suspend fun find(host: String, port: Int, kind: String): KnownHostEntity?

    @Upsert
    suspend fun upsert(entity: KnownHostEntity)

    @Query("DELETE FROM known_hosts WHERE host = :host AND port = :port AND kind = :kind")
    suspend fun delete(host: String, port: Int, kind: String)
}

@Dao
interface RoomDao {
    @Query("SELECT * FROM rooms ORDER BY home COLLATE NOCASE, sort_order, name COLLATE NOCASE")
    fun observeAll(): Flow<List<RoomEntity>>

    @Upsert
    suspend fun upsert(entity: RoomEntity)

    @Query("DELETE FROM rooms WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices WHERE id = :id")
    fun observe(id: String): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices WHERE id = :id")
    suspend fun get(id: String): DeviceEntity?

    @Upsert
    suspend fun upsert(entity: DeviceEntity)

    @Query("DELETE FROM devices WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE devices SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE devices SET state_json = :stateJson, last_seen = :lastSeen WHERE id = :id")
    suspend fun updateState(id: String, stateJson: String, lastSeen: Long?)
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM routines ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<RoutineEntity>>

    @Query("SELECT * FROM routines WHERE id = :id")
    fun observe(id: String): Flow<RoutineEntity?>

    @Query("SELECT * FROM routines WHERE id = :id")
    suspend fun get(id: String): RoutineEntity?

    @Upsert
    suspend fun upsert(entity: RoutineEntity)

    @Query("DELETE FROM routines WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE routines SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE routines SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("SELECT * FROM routine_runs ORDER BY started_at DESC")
    fun observeRuns(): Flow<List<RoutineRunEntity>>

    @Insert
    suspend fun insertRun(run: RoutineRunEntity)

    /** Keeps the newest [keep] runs per routine. */
    @Query(
        "DELETE FROM routine_runs WHERE routine_id = :routineId AND id NOT IN " +
            "(SELECT id FROM routine_runs WHERE routine_id = :routineId ORDER BY started_at DESC LIMIT :keep)",
    )
    suspend fun pruneRuns(routineId: String, keep: Int)
}

@Dao
interface SnippetDao {
    @Query("SELECT * FROM snippets ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<SnippetEntity>>

    @Query("SELECT * FROM snippets WHERE id = :id")
    suspend fun get(id: String): SnippetEntity?

    @Upsert
    suspend fun upsert(entity: SnippetEntity)

    @Query("DELETE FROM snippets WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM query_history WHERE connection_id = :connectionId ORDER BY executed_at DESC LIMIT :limit")
    fun observeQueries(connectionId: String, limit: Int): Flow<List<QueryHistoryEntity>>

    @Insert
    suspend fun insertQuery(entity: QueryHistoryEntity)

    @Query("DELETE FROM query_history WHERE connection_id = :connectionId")
    suspend fun clearQueries(connectionId: String)

    @Query(
        "DELETE FROM query_history WHERE connection_id = :connectionId AND id NOT IN " +
            "(SELECT id FROM query_history WHERE connection_id = :connectionId ORDER BY executed_at DESC LIMIT :keep)",
    )
    suspend fun pruneQueries(connectionId: String, keep: Int)

    @Query(
        "SELECT command FROM command_history WHERE (:connectionId IS NULL OR connection_id = :connectionId) " +
            "GROUP BY command ORDER BY MAX(executed_at) DESC LIMIT :limit",
    )
    suspend fun recentCommands(connectionId: String?, limit: Int): List<String>

    @Insert
    suspend fun insertCommand(entity: CommandHistoryEntity)

    @Query("DELETE FROM command_history")
    suspend fun clearCommands()

    @Query("DELETE FROM command_history WHERE id NOT IN (SELECT id FROM command_history ORDER BY executed_at DESC LIMIT :keep)")
    suspend fun pruneCommands(keep: Int)
}
