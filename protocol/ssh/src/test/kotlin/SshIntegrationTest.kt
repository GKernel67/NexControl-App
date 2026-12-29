import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.security.Secret
import com.nexcontrol.protocol.ssh.HostKeyPrompt
import com.nexcontrol.protocol.ssh.HostKeyRequest
import com.nexcontrol.protocol.ssh.KnownHostStore
import com.nexcontrol.protocol.ssh.PtySize
import com.nexcontrol.protocol.ssh.SshAuthentication
import com.nexcontrol.protocol.ssh.SshConnector
import com.nexcontrol.protocol.ssh.SshEndpoint
import com.nexcontrol.protocol.ssh.SshKeys
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.sshd.common.config.keys.AuthorizedKeyEntry
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.auth.pubkey.PublickeyAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.shell.InteractiveProcessShellFactory
import org.apache.sshd.server.shell.ProcessShellCommandFactory
import java.net.ServerSocket
import java.nio.file.Files
import java.security.PublicKey
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SshIntegrationTest {
    private val servers = mutableListOf<SshServer>()
    private val generated = SshKeys.generateEd25519("test@nexcontrol")
    private val authorizedKey: PublicKey =
        AuthorizedKeyEntry.parseAuthorizedKeyEntry(generated.publicKeyLine).resolvePublicKey(null, null, null)

    private fun startServer(port: Int = 0, hostKeyFile: java.nio.file.Path = Files.createTempFile("hostkey", ".ser").also(Files::delete)): SshServer =
        SshServer.setUpDefaultServer().apply {
            this.port = port
            keyPairProvider = SimpleGeneratorHostKeyProvider(hostKeyFile).apply { algorithm = KeyPairProvider.SSH_RSA.let { "RSA" } }
            passwordAuthenticator = PasswordAuthenticator { user, password, _ -> user == USER && password == PASSWORD }
            publickeyAuthenticator = PublickeyAuthenticator { user, key, _ -> user == USER && key == authorizedKey }
            commandFactory = ProcessShellCommandFactory.INSTANCE
            shellFactory = InteractiveProcessShellFactory.INSTANCE
            start()
            servers += this
        }

    private class MemoryKnownHosts : KnownHostStore {
        val entries = mutableMapOf<Pair<String, Int>, KnownHost>()
        override suspend fun find(host: String, port: Int) = entries[host to port]
        override suspend fun save(host: String, port: Int, keyType: String, fingerprint: String) {
            entries[host to port] = KnownHost(host, port, KnownHostKind.SSH, keyType, fingerprint, Instant.EPOCH)
        }
    }

    private val knownHosts = MemoryKnownHosts()
    private val prompts = mutableListOf<HostKeyRequest>()
    private val acceptUnknown = HostKeyPrompt { prompts += it; it is HostKeyRequest.Unknown }

    private fun endpoint(server: SshServer) = SshEndpoint("127.0.0.1", server.port, USER, connectTimeoutMillis = 5_000)

    @Test
    fun `password auth, trust on first use, then silent reconnect`() = runBlocking<Unit> {
        val server = startServer()
        val connector = SshConnector(knownHosts)
        connector.connect(endpoint(server), SshAuthentication.Password(Secret.of(PASSWORD)), acceptUnknown).use { c ->
            assertTrue(c.isConnected)
        }
        assertIs<HostKeyRequest.Unknown>(prompts.single())
        assertTrue(prompts.single().fingerprint.startsWith("SHA256:"))
        assertNotNull(knownHosts.find("127.0.0.1", server.port))

        connector.connect(endpoint(server), SshAuthentication.Password(Secret.of(PASSWORD)), acceptUnknown).close()
        assertEquals(1, prompts.size, "known key must not prompt again")
    }

    @Test
    fun `changed host key is rejected with HOST_KEY_CHANGED`() = runBlocking<Unit> {
        val first = startServer()
        val port = first.port
        SshConnector(knownHosts).connect(endpoint(first), SshAuthentication.Password(Secret.of(PASSWORD)), acceptUnknown).close()
        first.stop(true)

        // Same address, new host key: simulates a reinstalled server or a man in the middle.
        val second = startServer(port = port)
        val error = assertFailsWith<NexException> {
            SshConnector(knownHosts).connect(endpoint(second), SshAuthentication.Password(Secret.of(PASSWORD)), acceptUnknown)
        }
        assertEquals(ErrorKind.HOST_KEY_CHANGED, error.kind)
        assertIs<HostKeyRequest.Changed>(prompts.last())
    }

    @Test
    fun `unknown host is refused by non-interactive callers`() = runBlocking<Unit> {
        val server = startServer()
        val error = assertFailsWith<NexException> {
            SshConnector(knownHosts).connect(endpoint(server), SshAuthentication.Password(Secret.of(PASSWORD)), HostKeyPrompt.RejectUnknown)
        }
        assertEquals(ErrorKind.CERTIFICATE_UNTRUSTED, error.kind)
    }

    @Test
    fun `wrong password maps to authentication failure`() = runBlocking<Unit> {
        val server = startServer()
        val error = assertFailsWith<NexException> {
            SshConnector(knownHosts).connect(endpoint(server), SshAuthentication.Password(Secret.of("nope")), acceptUnknown)
        }
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, error.kind)
    }

    @Test
    fun `generated ed25519 key authenticates and inspects`() = runBlocking<Unit> {
        val server = startServer()
        val info = SshKeys.inspect(generated.privateKeyPem.copy(), null)
        assertEquals(generated.fingerprint, info.fingerprint)
        assertEquals("ssh-ed25519", info.type)
        SshConnector(knownHosts).connect(
            endpoint(server),
            SshAuthentication.PrivateKey(generated.privateKeyPem.copy(), null),
            acceptUnknown,
        ).use { assertTrue(it.isConnected) }
    }

    @Test
    fun `exec returns output and exit status`() = runBlocking<Unit> {
        val server = startServer()
        SshConnector(knownHosts).connect(endpoint(server), SshAuthentication.Password(Secret.of(PASSWORD)), acceptUnknown).use { c ->
            val result = c.exec("echo hello-nex; echo oops 1>&2; exit 3")
            assertEquals("hello-nex", result.stdout.trim())
            assertEquals("oops", result.stderr.trim())
            assertEquals(3, result.exitStatus)
            assertNotNull(c.measureLatency())
        }
    }

    @Test
    fun `interactive shell round trip`() = runBlocking<Unit> {
        val server = startServer()
        SshConnector(knownHosts).connect(endpoint(server), SshAuthentication.Password(Secret.of(PASSWORD)), acceptUnknown).use { c ->
            val shell = c.openShell("xterm-256color", PtySize(80, 24))
            val output = StringBuilder()
            val reader = async {
                shell.readLoop { bytes, n ->
                    synchronized(output) { output.append(String(bytes, 0, n)) }
                }
            }
            shell.write("echo shell-ok\n".toByteArray())
            withTimeout(10_000) {
                while (!synchronized(output) { output.contains("shell-ok") }) kotlinx.coroutines.delay(20)
            }
            shell.write("exit\n".toByteArray())
            withTimeout(10_000) { reader.await() }
            shell.close()
        }
    }

    @Test
    fun `connection refused is classified`() = runBlocking<Unit> {
        val freePort = ServerSocket(0).use { it.localPort }
        val error = assertFailsWith<NexException> {
            SshConnector(knownHosts).connect(
                SshEndpoint("127.0.0.1", freePort, USER, connectTimeoutMillis = 3_000),
                SshAuthentication.Password(Secret.of(PASSWORD)),
                acceptUnknown,
            )
        }
        assertEquals(ErrorKind.CONNECTION_REFUSED, error.kind)
    }

    @AfterTest
    fun stop() = servers.forEach { runCatching { it.stop(true) } }

    private companion object {
        const val USER = "nex"
        const val PASSWORD = "s3cret-pass"
    }
}
