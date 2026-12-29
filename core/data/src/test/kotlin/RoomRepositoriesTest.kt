import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.data.db.NexDatabase
import com.nexcontrol.core.data.repository.RoomCommandHistoryRepository
import com.nexcontrol.core.data.repository.RoomConnectionRepository
import com.nexcontrol.core.data.repository.RoomDeviceRepository
import com.nexcontrol.core.data.repository.RoomFolderRepository
import com.nexcontrol.core.data.repository.RoomQueryHistoryRepository
import com.nexcontrol.core.data.repository.RoomRoutineRepository
import com.nexcontrol.core.data.repository.RoomSecretStore
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.Availability
import com.nexcontrol.core.model.CapabilityValue
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.DeviceState
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.model.QueryHistoryEntry
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.RoutineAction
import com.nexcontrol.core.model.RoutineDefinition
import com.nexcontrol.core.model.RoutineId
import com.nexcontrol.core.model.RoutineRun
import com.nexcontrol.core.model.RoutineRunOutcome
import com.nexcontrol.core.model.RoutineTrigger
import com.nexcontrol.core.model.MinuteOfDay
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.security.SecretRef
import com.nexcontrol.core.security.SecretVault
import com.nexcontrol.core.model.CredentialId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.Instant
import javax.crypto.KeyGenerator
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class RoomRepositoriesTest {
    private lateinit var db: NexDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), NexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun connectionsRoundTripWithTagsAndConfig() = runTest {
        val repo = RoomConnectionRepository(db.connectionDao())
        val connection = Fixtures.connection("Orders DB", DatabaseConfig(DatabaseEngine.POSTGRESQL, host = "db", database = "orders"))
            .copy(tags = setOf("prod", "eu"))
        repo.upsert(connection)
        val loaded = repo.get(connection.id)!!
        assertEquals(connection.config, loaded.config)
        assertEquals(setOf("prod", "eu"), loaded.tags)

        repo.upsert(loaded.copy(tags = setOf("eu")))
        assertEquals(setOf("eu"), repo.get(connection.id)!!.tags)

        repo.markConnected(connection.id, Instant.ofEpochMilli(42))
        assertEquals(42, repo.get(connection.id)!!.lastConnectedAt!!.toEpochMilli())
        repo.delete(connection.id)
        assertNull(repo.get(connection.id))
        assertEquals(0, db.query("SELECT * FROM connection_tags", null).use { it.count })
    }

    @Test
    fun deletingFolderReparentsChildren() = runTest {
        val folders = RoomFolderRepository(db.folderDao())
        val connections = RoomConnectionRepository(db.connectionDao())
        val servers = Folder(FolderId("servers"), "Servers")
        val prod = Folder(FolderId("prod"), "Production", parentId = servers.id)
        val nested = Folder(FolderId("eu"), "EU", parentId = prod.id)
        listOf(servers, prod, nested).forEach { folders.upsert(it) }
        val connection = Fixtures.connection().copy(folderId = prod.id)
        connections.upsert(connection)

        folders.delete(prod.id)
        assertEquals(servers.id, connections.get(connection.id)!!.folderId)
        assertEquals(servers.id, folders.observeAll().first().single { it.id == nested.id }.parentId)
    }

    @Test
    fun deviceStateRoundTrip() = runTest {
        val repo = RoomDeviceRepository(db.deviceDao())
        val device = Fixtures.plug()
        repo.upsert(device)
        val state = DeviceState(mapOf("power" to CapabilityValue.Bool(true)), Availability.ONLINE, Instant.ofEpochMilli(5))
        repo.updateState(device.id, state)
        assertEquals(state, repo.get(device.id)!!.lastKnownState)
        assertEquals(device.capabilities, repo.get(device.id)!!.capabilities)
    }

    @Test
    fun secretsAreStoredAsCiphertextOnly() = runTest {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = SecretVault(AesGcmCipher(key), RoomSecretStore(db.secretDao()))
        val password = "Tr0ub4dor&3-production"
        vault.put(SecretRef(CredentialId("c1")), Secret.of(password))

        db.query("SELECT * FROM secrets", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            for (i in 0 until cursor.columnCount) {
                val raw = if (cursor.getType(i) == android.database.Cursor.FIELD_TYPE_BLOB) {
                    String(cursor.getBlob(i), Charsets.ISO_8859_1)
                } else {
                    cursor.getString(i).orEmpty()
                }
                assertFalse(raw.contains("Tr0ub4dor"), "column ${cursor.getColumnName(i)} leaks plaintext")
            }
        }
        assertEquals(password, vault.get(SecretRef(CredentialId("c1")))!!.reveal())
    }

    @Test
    fun queryHistoryIsRedactedAndCommandHistorySkipsSecrets() = runTest {
        val connections = RoomConnectionRepository(db.connectionDao())
        val connection = Fixtures.connection()
        connections.upsert(connection)
        val history = RoomQueryHistoryRepository(db.historyDao())
        history.add(QueryHistoryEntry(0, connection.id, "ALTER USER app PASSWORD 'hunter2'", Instant.EPOCH, 3, 0, true))
        assertFalse(history.observe(connection.id).first().single().sql.contains("hunter2"))

        val commands = RoomCommandHistoryRepository(db.historyDao())
        commands.add(connection.id, "mysql -uroot -pSecretPass db")
        commands.add(connection.id, "export TOKEN=abc123456789")
        commands.add(connection.id, "systemctl restart nginx")
        assertEquals(listOf("systemctl restart nginx"), commands.recent(connection.id))
    }

    @Test
    fun routineRunsArePrunedAndLastRunExposed() = runTest {
        val repo = RoomRoutineRepository(db.routineDao())
        val routine = Routine(
            id = RoutineId("r1"),
            name = "Good night",
            definition = RoutineDefinition(
                triggers = listOf(RoutineTrigger.TimeOfDay(MinuteOfDay.of(22, 30), setOf(DayOfWeek.MONDAY))),
                actions = listOf(RoutineAction.Notify("Night", "Lights off")),
            ),
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
        repo.upsert(routine)
        repeat(60) { i ->
            repo.recordRun(routine.id, RoutineRun(Instant.ofEpochMilli(i * 1000L), Instant.ofEpochMilli(i * 1000L + 1), RoutineRunOutcome.SUCCESS, "time", listOf("ok $i")))
        }
        assertEquals(50, db.query("SELECT * FROM routine_runs", null).use { it.count })
        val loaded = repo.observeAll().first().single()
        assertEquals(routine.definition, loaded.definition)
        assertEquals(listOf("ok 59"), loaded.lastRun!!.log)
        assertEquals(ConnectionId("x"), ConnectionId("x"))
    }
}
