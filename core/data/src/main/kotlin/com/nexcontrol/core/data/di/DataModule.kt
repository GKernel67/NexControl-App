package com.nexcontrol.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.nexcontrol.core.common.DefaultDispatcherProvider
import com.nexcontrol.core.common.DispatcherProvider
import com.nexcontrol.core.data.db.NexDatabase
import com.nexcontrol.core.data.repository.DataStoreSettingsRepository
import com.nexcontrol.core.data.repository.RoomCommandHistoryRepository
import com.nexcontrol.core.data.repository.RoomConnectionRepository
import com.nexcontrol.core.data.repository.RoomCredentialRepository
import com.nexcontrol.core.data.repository.RoomDeviceRepository
import com.nexcontrol.core.data.repository.RoomFolderRepository
import com.nexcontrol.core.data.repository.RoomKnownHostRepository
import com.nexcontrol.core.data.repository.RoomQueryHistoryRepository
import com.nexcontrol.core.data.repository.RoomRoomRepository
import com.nexcontrol.core.data.repository.RoomRoutineRepository
import com.nexcontrol.core.data.repository.RoomSecretStore
import com.nexcontrol.core.data.repository.RoomSnippetRepository
import com.nexcontrol.core.data.security.KeystoreSecretCipher
import com.nexcontrol.core.data.security.KeystoreSecurityInfo
import com.nexcontrol.core.domain.SecurityInfo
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
import com.nexcontrol.core.security.BackupCrypto
import com.nexcontrol.core.security.PinHasher
import com.nexcontrol.core.security.SecretStore
import com.nexcontrol.core.security.SecretVault
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindings {
    @Binds abstract fun connections(impl: RoomConnectionRepository): ConnectionRepository
    @Binds abstract fun folders(impl: RoomFolderRepository): FolderRepository
    @Binds abstract fun credentials(impl: RoomCredentialRepository): CredentialRepository
    @Binds abstract fun knownHosts(impl: RoomKnownHostRepository): KnownHostRepository
    @Binds abstract fun rooms(impl: RoomRoomRepository): RoomRepository
    @Binds abstract fun devices(impl: RoomDeviceRepository): DeviceRepository
    @Binds abstract fun routines(impl: RoomRoutineRepository): RoutineRepository
    @Binds abstract fun snippets(impl: RoomSnippetRepository): SnippetRepository
    @Binds abstract fun queryHistory(impl: RoomQueryHistoryRepository): QueryHistoryRepository
    @Binds abstract fun commandHistory(impl: RoomCommandHistoryRepository): CommandHistoryRepository
    @Binds abstract fun settings(impl: DataStoreSettingsRepository): SettingsRepository
    @Binds abstract fun secretStore(impl: RoomSecretStore): SecretStore
    @Binds abstract fun securityInfo(impl: KeystoreSecurityInfo): SecurityInfo
}

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): NexDatabase =
        Room.databaseBuilder(context, NexDatabase::class.java, NexDatabase.NAME).build()

    @Provides fun connectionDao(db: NexDatabase) = db.connectionDao()
    @Provides fun folderDao(db: NexDatabase) = db.folderDao()
    @Provides fun credentialDao(db: NexDatabase) = db.credentialDao()
    @Provides fun secretDao(db: NexDatabase) = db.secretDao()
    @Provides fun knownHostDao(db: NexDatabase) = db.knownHostDao()
    @Provides fun roomDao(db: NexDatabase) = db.roomDao()
    @Provides fun deviceDao(db: NexDatabase) = db.deviceDao()
    @Provides fun routineDao(db: NexDatabase) = db.routineDao()
    @Provides fun snippetDao(db: NexDatabase) = db.snippetDao()
    @Provides fun historyDao(db: NexDatabase) = db.historyDao()

    @Provides
    @Singleton
    fun preferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("nexcontrol_settings") }

    @Provides @Singleton fun keystoreCipher(): KeystoreSecretCipher = KeystoreSecretCipher()

    @Provides
    @Singleton
    fun vault(cipher: KeystoreSecretCipher, store: SecretStore): SecretVault = SecretVault(cipher, store)

    @Provides @Singleton fun backupCrypto(): BackupCrypto = BackupCrypto()
    @Provides @Singleton fun pinHasher(): PinHasher = PinHasher()
    // Only instants are read from it; the UTC clock avoids loading the time-zone database on the main thread.
    @Provides @Singleton fun clock(): Clock = Clock.systemUTC()
    @Provides fun dispatchers(): DispatcherProvider = DefaultDispatcherProvider
}
