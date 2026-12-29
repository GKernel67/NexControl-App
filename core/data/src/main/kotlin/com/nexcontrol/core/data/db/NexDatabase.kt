package com.nexcontrol.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        FolderEntity::class,
        ConnectionEntity::class,
        ConnectionTagEntity::class,
        CredentialEntity::class,
        SecretEntity::class,
        KnownHostEntity::class,
        RoomEntity::class,
        DeviceEntity::class,
        RoutineEntity::class,
        RoutineRunEntity::class,
        SnippetEntity::class,
        QueryHistoryEntity::class,
        CommandHistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class NexDatabase : RoomDatabase() {
    abstract fun connectionDao(): ConnectionDao
    abstract fun folderDao(): FolderDao
    abstract fun credentialDao(): CredentialDao
    abstract fun secretDao(): SecretDao
    abstract fun knownHostDao(): KnownHostDao
    abstract fun roomDao(): RoomDao
    abstract fun deviceDao(): DeviceDao
    abstract fun routineDao(): RoutineDao
    abstract fun snippetDao(): SnippetDao
    abstract fun historyDao(): HistoryDao

    companion object {
        const val NAME = "nexcontrol.db"
    }
}
