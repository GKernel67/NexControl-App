import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.testing.FakeRepositories
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.Capability
import com.nexcontrol.core.model.CapabilityValue
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.model.DeviceCommand
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.InMemorySecretStore
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.security.SecretVault
import com.nexcontrol.feature.iot.session.HomeAssistantSessionManager
import com.nexcontrol.protocol.iot.homeassistant.HaConnectionState
import com.nexcontrol.protocol.iot.testing.FakeHomeAssistant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import java.time.Clock
import java.time.ZoneOffset
import javax.crypto.KeyGenerator
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HomeAssistantSessionManagerTest {
    private val repos = FakeRepositories()
    private val clock = Clock.fixed(Fixtures.epoch, ZoneOffset.UTC)
    private val vault = SecretVault(AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()), InMemorySecretStore())
    private val credentials = CredentialService(repos.credentials, vault, repos.connections, repos.devices, repos.routines, clock)
    private val registry = SessionRegistry()
    private val manager = HomeAssistantSessionManager(
        repos.connections,
        ConnectionService(repos.connections, credentials, clock),
        credentials,
        repos.knownHosts,
        repos.devices,
        repos.rooms,
        registry,
        clock,
    )
    private val fake = FakeHomeAssistant().start()

    @AfterTest
    fun tearDown() {
        manager.sessions.value.keys.forEach(manager::close)
        fake.close()
    }

    private suspend fun hub(host: String = fake.server.hostName, token: String? = FakeHomeAssistant.TOKEN) = run {
        val credential = token?.let { credentials.create(CredentialKind.TOKEN, "HA token", Secret.of(it)) }
        Fixtures.connection(
            name = "Home",
            config = IotHubConfig(IotHubType.HOME_ASSISTANT, host = host, port = fake.server.port, credentialId = credential?.id),
        ).also { repos.connections.upsert(it) }
    }

    @Test
    fun connectsPublishesTheSessionAndImportsDevicesWithLiveState() = runBlocking<Unit> {
        val hub = hub()
        val session = manager.open(hub.id)
        assertTrue(session.state.value is HaConnectionState.Connected)
        val info = withTimeout(5_000) { registry.sessions.first { list -> list.any { it.state == SessionState.CONNECTED } } }.single()
        assertEquals(ConnectionKind.IOT_HUB, info.kind)
        assertEquals(hub.id, info.connectionId)

        val light = withTimeout(5_000) { session.entities.first { it.isNotEmpty() } }.getValue("light.kitchen")
        withTimeout(5_000) { session.directory.first { it.areas.isNotEmpty() } }
        val device = manager.import(hub.id, light, session.directory.value.areaOf(light.entityId))
        assertEquals(DeviceType.LIGHT, device.type)
        assertEquals("Kitchen", repos.rooms.observeAll().first().single { it.id == device.roomId }.name, "room from the HA area")

        fake.pushChange("light.kitchen", "off")
        withTimeout(5_000) { repos.devices.observe(device.id).first { it?.lastKnownState?.bool(Capability.POWER) == false } }

        manager.command(repos.devices.get(device.id)!!, DeviceCommand(Capability.POWER, CapabilityValue.Bool(true)))
        val call = fake.serviceCalls.last()
        assertEquals("turn_on", call["service"]?.jsonPrimitive?.content)

        manager.close(hub.id)
        withTimeout(5_000) { registry.sessions.first { it.isEmpty() } }
    }

    @Test
    fun areaChangesOnTheServerReachTheHubWithoutReconnecting() = runBlocking<Unit> {
        val session = manager.open(hub().id)
        withTimeout(5_000) { session.directory.first { it.areas.any { area -> area.name == "Kitchen" } } }
        withTimeout(5_000) { session.latencyMillis.first { it != null } }
        fake.areaName = "Cooking"
        fake.pushRegistryUpdate()
        withTimeout(5_000) { session.directory.first { it.areas.any { area -> area.name == "Cooking" } } }
    }

    @Test
    fun plainHttpToAPublicAddressIsBlocked() = runBlocking<Unit> {
        val hub = hub(host = "ha.example.com")
        val error = assertFailsWith<NexException> { manager.open(hub.id) }
        assertEquals(ErrorKind.CLEARTEXT_BLOCKED, error.kind)
    }

    @Test
    fun aHubWithoutTokenOrWithAWrongOneFailsWithAnAuthError() = runBlocking<Unit> {
        val missing = hub(token = null)
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, assertFailsWith<NexException> { manager.open(missing.id) }.kind)

        val wrong = hub(token = "wrong")
        val session = manager.open(wrong.id)
        val state = session.state.value
        assertTrue(state is HaConnectionState.Failed && state.error.kind == ErrorKind.AUTHENTICATION_FAILED, "$state")
        assertTrue(registry.sessions.value.none { it.state == SessionState.CONNECTED })
    }
}
