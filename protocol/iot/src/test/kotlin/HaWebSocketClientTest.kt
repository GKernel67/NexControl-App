import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.protocol.iot.testing.FakeHomeAssistant
import com.nexcontrol.core.common.NexException
import com.nexcontrol.protocol.iot.homeassistant.HaActions
import com.nexcontrol.protocol.iot.homeassistant.HaConnectionState
import com.nexcontrol.protocol.iot.homeassistant.HaEndpoint
import com.nexcontrol.protocol.iot.homeassistant.HaVersion
import com.nexcontrol.protocol.iot.homeassistant.HaWebSocketClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class HaWebSocketClientTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val servers = mutableListOf<FakeHomeAssistant>()
    private val clients = mutableListOf<HaWebSocketClient>()

    @AfterTest
    fun tearDown() {
        clients.forEach { it.close() }
        servers.forEach { it.close() }
        scope.cancel()
    }

    private fun server(fake: FakeHomeAssistant, connections: Int = 1) = fake.start(connections).also { servers += it }

    private fun client(fake: FakeHomeAssistant, token: String = FakeHomeAssistant.TOKEN, heartbeat: kotlin.time.Duration = 30.seconds) =
        HaWebSocketClient(
            endpoint = HaEndpoint(fake.server.hostName, fake.server.port, useTls = false, connectTimeout = 5.seconds),
            accessToken = { token },
            scope = scope,
            heartbeat = heartbeat,
        ).also { clients += it }

    @Test
    fun authenticatesStreamsEntitiesAndCallsServices() = runBlocking<Unit> {
        val fake = server(FakeHomeAssistant())
        val client = client(fake)
        client.connect()

        assertEquals(HaConnectionState.Connected(HaVersion(2024, 10, 1)), client.state.value)
        val entities = withTimeout(5_000) { client.entities.first { it.size == 2 } }
        assertEquals("on", entities.getValue("light.kitchen").state)
        assertEquals("Kitchen", entities.getValue("light.kitchen").friendlyName)
        assertTrue(fake.received.any { it["type"]?.jsonPrimitive?.content == "supported_features" }, "2022.9+ gets supported_features")

        fake.pushChange("light.kitchen", "off")
        withTimeout(5_000) { client.entities.first { it["light.kitchen"]?.state == "off" } }

        client.callService(HaActions.lightBrightness(entities.getValue("light.kitchen"), 50f))
        val call = fake.serviceCalls.single()
        assertEquals("light", call["domain"]?.jsonPrimitive?.content)
        assertEquals("turn_on", call["service"]?.jsonPrimitive?.content)
        assertEquals("128", call["service_data"]?.jsonObject?.get("brightness")?.jsonPrimitive?.content)

        assertTrue(client.ping() >= 0)
        assertEquals("Test home", client.config().locationName)
        assertEquals("kitchen", client.entityRegistry().single().areaId)
        assertEquals("Kitchen", client.areas().single().name)
    }

    @Test
    fun invalidTokenIsAnAuthenticationFailure() = runBlocking<Unit> {
        val fake = server(FakeHomeAssistant())
        val client = client(fake, token = "wrong")
        val error = assertFailsWith<NexException> { client.connect() }
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, error.kind)
        assertTrue(client.state.value is HaConnectionState.Failed)
        assertTrue(fake.received.none { it.toString().contains("wrong") && it["type"]?.jsonPrimitive?.content != "auth" })
    }

    @Test
    fun handlesCoalescedMessageArrays() = runBlocking<Unit> {
        val fake = server(FakeHomeAssistant(coalesce = true))
        val client = client(fake)
        client.connect()
        withTimeout(5_000) { client.entities.first { it.size == 2 } }
    }

    @Test
    fun oldServersUseGetStatesAndStateChangedEvents() = runBlocking<Unit> {
        val fake = server(FakeHomeAssistant(version = "2021.12.0"))
        val client = client(fake)
        client.connect()
        assertEquals("off", client.entities.value.getValue("light.porch").state)
        assertTrue(fake.received.none { it["type"]?.jsonPrimitive?.content == "supported_features" })
        fake.pushStateChanged("light.porch", "on")
        withTimeout(5_000) { client.entities.first { it["light.porch"]?.state == "on" } }
    }

    @Test
    fun serviceErrorsAreTyped() = runBlocking<Unit> {
        val fake = server(FakeHomeAssistant())
        val client = client(fake)
        client.connect()
        val light = withTimeout(5_000) { client.entities.first { it.isNotEmpty() } }.getValue("light.kitchen")
        val error = assertFailsWith<NexException> { client.callService(HaActions.turnOff(light).copy(entityId = "light.missing")) }
        assertEquals(ErrorKind.NOT_FOUND, error.kind)
    }

    @Test
    fun reconnectsAndResubscribesAfterTheConnectionDrops() = runBlocking<Unit> {
        val fake = server(FakeHomeAssistant(), connections = 2)
        val client = client(fake)
        client.connect()
        withTimeout(5_000) { client.entities.first { it.size == 2 } }

        fake.dropConnection()
        withTimeout(5_000) { client.state.first { it is HaConnectionState.Reconnecting } }
        withTimeout(10_000) { client.state.first { it is HaConnectionState.Connected } }
        assertEquals(2, fake.received.count { it["type"]?.jsonPrimitive?.content == "subscribe_entities" }, "resubscribed")
        fake.pushChange("switch.fan", "on")
        withTimeout(5_000) { client.entities.first { it["switch.fan"]?.state == "on" } }
    }
}
