import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.GlobalSearch
import com.nexcontrol.core.domain.SearchResult
import com.nexcontrol.core.domain.backup.BackupService
import com.nexcontrol.core.domain.testing.FakeRepositories
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.Room
import com.nexcontrol.core.model.RoomId
import com.nexcontrol.core.model.SshAuth
import com.nexcontrol.core.model.SshConfig
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.BackupCrypto
import com.nexcontrol.core.security.InMemorySecretStore
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.security.SecretVault
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import java.time.Clock
import java.time.ZoneOffset
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DomainTest {
    private val repos = FakeRepositories()
    private val clock = Clock.fixed(Fixtures.epoch, ZoneOffset.UTC)
    private val store = InMemorySecretStore()
    private val vault = SecretVault(
        AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()),
        store,
    )
    private val credentialService = CredentialService(repos.credentials, vault, repos.connections, repos.devices, repos.routines, clock)
    private val connectionService = ConnectionService(repos.connections, credentialService, clock)

    @Test
    fun `validation catches missing fields`() {
        val errors = connectionService.validate("", SshConfig(host = "bad host", port = 0, username = ""))
        assertEquals(
            listOf(
                ConnectionService.ValidationError.NameRequired,
                ConnectionService.ValidationError.HostInvalid,
                ConnectionService.ValidationError.PortInvalid,
                ConnectionService.ValidationError.UsernameRequired,
            ),
            errors,
        )
        assertTrue(
            ConnectionService.ValidationError.EngineNotSupported in
                connectionService.validate("x", DatabaseConfig(DatabaseEngine.ORACLE, host = "h")),
        )
    }

    @Test
    fun `save rejects invalid connections`() = runTest {
        assertFailsWith<NexException> { connectionService.save(Fixtures.connection(name = " ")) }
    }

    @Test
    fun `deleting a connection removes orphaned credentials from the vault`() = runTest {
        val credential = credentialService.create(CredentialKind.PASSWORD, "admin", Secret.of("pw"))
        val a = connectionService.save(Fixtures.connection("A", SshConfig("h", username = "u", auth = SshAuth.Password(credential.id))))
        val b = connectionService.save(Fixtures.connection("B", SshConfig("h2", username = "u", auth = SshAuth.Password(credential.id))))

        connectionService.delete(a.id)
        assertNotNull(credentialService.secret(credential.id), "still used by B")

        connectionService.delete(b.id)
        assertNull(credentialService.secret(credential.id))
        assertNull(repos.credentials.get(credential.id))
        assertTrue(store.keys().isEmpty())
    }

    @Test
    fun `duplicate shares credentials and resets favourite`() = runTest {
        val original = connectionService.save(Fixtures.connection().copy(favorite = true))
        val copy = connectionService.duplicate(original.id, "(copy)")!!
        assertEquals("Production (copy)", copy.name)
        assertFalse(copy.favorite)
        assertEquals(original.config, copy.config)
    }

    @Test
    fun `global search matches names, hosts and type words`() = runTest {
        val room = Room(RoomId.random(), "Living Room")
        repos.rooms.upsert(room)
        repos.connections.upsert(Fixtures.connection("Production Server"))
        repos.connections.upsert(Fixtures.connection("Orders", DatabaseConfig(DatabaseEngine.POSTGRESQL, host = "prod-db", database = "orders")))
        repos.devices.upsert(Fixtures.plug("TV Plug", room.id))
        val search = GlobalSearch(repos.connections, repos.devices, repos.rooms, repos.routines, repos.snippets)

        suspend fun titles(q: String) = search.search(flowOf(q)).first().map { it.title }
        assertEquals(listOf("Orders"), titles("postgres"))
        assertEquals(listOf("Production Server"), titles("ssh 192.168"))
        assertEquals(listOf("TV Plug"), titles("living"))
        assertTrue(titles("").isEmpty())
        assertTrue(search.search(flowOf("plug")).first().single() is SearchResult.DeviceResult)
    }

    @Test
    fun `backup roundtrip restores configuration and secrets`() = runTest {
        val credential = credentialService.create(CredentialKind.PASSWORD, "db", Secret.of("s3cret"))
        repos.connections.upsert(
            Fixtures.connection("DB", DatabaseConfig(DatabaseEngine.MYSQL, host = "db", credentialId = credential.id)),
        )
        repos.devices.upsert(Fixtures.plug())
        val crypto = BackupCrypto(BackupCrypto.KdfParams(1024, 1, 1))
        val backup = BackupService(
            repos.connections, repos.folders, repos.credentials, repos.knownHosts, repos.rooms, repos.devices,
            repos.routines, repos.snippets, vault, crypto, clock,
        )
        val passphrase = Secret.of("correct horse battery")
        val bytes = backup.export(passphrase, includeSecrets = true, appVersion = "test")
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("s3cret"))
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("DB"))

        // Restore into an empty installation.
        val target = FakeRepositories()
        val targetStore = InMemorySecretStore()
        val targetVault = SecretVault(AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()), targetStore)
        val restore = BackupService(
            target.connections, target.folders, target.credentials, target.knownHosts, target.rooms, target.devices,
            target.routines, target.snippets, targetVault, crypto, clock,
        )
        val summary = restore.import(bytes, passphrase)
        assertEquals(1, summary.connections)
        assertEquals(1, summary.devices)
        assertEquals(1, summary.credentialsWithSecrets)
        assertEquals("DB", target.connections.observeAll().first().single().name)
        assertEquals(
            "s3cret",
            targetVault.get(com.nexcontrol.core.security.SecretRef(credential.id))?.reveal(),
        )
    }

    @Test
    fun `backup without secrets contains none`() = runTest {
        credentialService.create(CredentialKind.PASSWORD, "db", Secret.of("s3cret"))
        val crypto = BackupCrypto(BackupCrypto.KdfParams(1024, 1, 1))
        val backup = BackupService(
            repos.connections, repos.folders, repos.credentials, repos.knownHosts, repos.rooms, repos.devices,
            repos.routines, repos.snippets, vault, crypto, clock,
        )
        val passphrase = Secret.of("correct horse battery")
        val summary = backup.inspect(backup.export(passphrase, includeSecrets = false, appVersion = "t"), passphrase)
        assertEquals(0, summary.credentialsWithSecrets)
    }
}

class NetworkProbeTest {
    @Test
    fun `reachable and refused ports`() = runTest {
        val probe = com.nexcontrol.core.domain.NetworkProbe()
        java.net.ServerSocket(0).use { server ->
            val ok = probe.probe("127.0.0.1", server.localPort)
            assertTrue(ok is com.nexcontrol.core.domain.ProbeResult.Reachable)
        }
        val freePort = java.net.ServerSocket(0).use { it.localPort }
        val refused = probe.probe("127.0.0.1", freePort)
        assertTrue(refused is com.nexcontrol.core.domain.ProbeResult.Unreachable)
        assertEquals(com.nexcontrol.core.common.ErrorKind.CONNECTION_REFUSED, refused.error.kind)
    }
}
