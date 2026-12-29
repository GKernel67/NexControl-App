import com.nexcontrol.core.model.Capability
import com.nexcontrol.core.model.CapabilityValue
import com.nexcontrol.core.model.DeviceCommand
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.protocol.iot.homeassistant.HaCompressedDiff
import com.nexcontrol.protocol.iot.homeassistant.HaCompressedEvent
import com.nexcontrol.protocol.iot.homeassistant.HaCompressedRemoved
import com.nexcontrol.protocol.iot.homeassistant.HaCompressedState
import com.nexcontrol.protocol.iot.homeassistant.HaEntity
import com.nexcontrol.protocol.iot.homeassistant.HaVersion
import com.nexcontrol.protocol.iot.homeassistant.HomeAssistantMapper
import com.nexcontrol.protocol.iot.homeassistant.getColorTemperature
import com.nexcontrol.protocol.iot.homeassistant.getFanSteps
import com.nexcontrol.protocol.iot.homeassistant.getLightBrightness
import com.nexcontrol.protocol.iot.homeassistant.isActive
import com.nexcontrol.protocol.iot.homeassistant.tapAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HaEntityTest {
    private fun entity(id: String, state: String, attributes: JsonObject = JsonObject(emptyMap())) =
        HaEntity(id, state, attributes, Instant.EPOCH, Instant.EPOCH)

    private val light = entity(
        "light.kitchen",
        "on",
        buildJsonObject {
            put("brightness", 255)
            put("supported_color_modes", JsonArray(listOf(JsonPrimitive("color_temp"))))
            put("color_temp", 370)
            put("min_mireds", 153)
            put("max_mireds", 500)
        },
    )

    private val ctLight = light.copy(attributes = JsonObject(light.attributes + ("color_mode" to JsonPrimitive("color_temp"))))

    @Test
    fun versionParsingAndComparison() {
        assertEquals(HaVersion(2024, 7, 2), HaVersion.fromString("2024.7.2"))
        assertEquals(HaVersion(2023, 12, 0), HaVersion.fromString("2023.12.0b3"))
        assertNull(HaVersion.fromString("dev"))
        assertTrue(HaVersion(2022, 9, 0).isAtLeast(2022, 9))
        assertTrue(!HaVersion(2022, 3, 9).isAtLeast(2022, 4))
    }

    @Test
    fun lightHelpersFollowTheFrontend() {
        assertEquals(100f, light.getLightBrightness()!!.value)
        val ct = light.getColorTemperature()!!
        assertEquals(false, ct.isKelvin, "old servers report mireds")
        assertEquals(370f, ct.current)
        assertNull(light.copy(state = "off").getLightBrightness())
        assertEquals(false, ct.inUse, "no color_mode reported: not in colour-temperature mode")
        assertNull(HomeAssistantMapper.state(light).values[Capability.COLOR_TEMPERATURE], "no temperature reported while not in that mode")
    }

    @Test
    fun fanStepsFromPercentageStep() {
        val fan = entity("fan.ceiling", "on", buildJsonObject { put("supported_features", 1); put("percentage_step", 33.333333) })
        assertEquals(3, fan.getFanSteps())
        val fine = entity("fan.desk", "on", buildJsonObject { put("supported_features", 1); put("percentage_step", 1) })
        assertEquals(10, fine.getFanSteps())
    }

    @Test
    fun activeAndTapActionMatchUpstream() {
        assertTrue(entity("lock.door", "locked").isActive())
        assertTrue(!entity("cover.garage", "closed").isActive())
        assertEquals("unlock", entity("lock.door", "locked").tapAction()!!.service)
        assertEquals("turn_off", entity("switch.tv", "on").tapAction()!!.service)
        assertEquals("press", entity("button.reboot", "unknown").tapAction()!!.service)
        assertEquals("toggle", light.tapAction()!!.service)
        assertNull(entity("sensor.temp", "21").tapAction())
    }

    @Test
    fun compressedEventsAddChangeAndRemove() {
        val first = HaCompressedEvent(added = mapOf("light.a" to HaCompressedState(JsonPrimitive("off"), buildJsonObject { put("brightness", 10) }, 100.0)))
        var entities = first.applyTo(emptyMap())
        assertEquals("off", entities.getValue("light.a").state)

        val change = HaCompressedEvent(
            changed = mapOf(
                "light.a" to HaCompressedDiff(
                    plus = HaCompressedState(JsonPrimitive("on"), buildJsonObject { put("color_mode", "hs") }, lastUpdated = 200.0),
                    minus = HaCompressedRemoved(listOf("brightness")),
                ),
            ),
        )
        entities = change.applyTo(entities)
        val a = entities.getValue("light.a")
        assertEquals("on", a.state)
        assertEquals("hs", a.string("color_mode"))
        assertNull(a.number("brightness"))
        assertEquals(Instant.ofEpochSecond(100), a.lastChanged)
        assertEquals(Instant.ofEpochSecond(200), a.lastUpdated)

        assertTrue(HaCompressedEvent(removed = listOf("light.a")).applyTo(entities).isEmpty())
    }

    @Test
    fun mapperTranslatesCapabilitiesStateAndCommands() {
        assertEquals(DeviceType.LIGHT, HomeAssistantMapper.deviceType(light))
        val capabilities = HomeAssistantMapper.capabilities(light)
        assertTrue(capabilities.any { it is Capability.OnOff })
        assertTrue(capabilities.any { it is Capability.Brightness })
        val ct = capabilities.filterIsInstance<Capability.ColorTemperature>().single()
        assertEquals(2000, ct.minKelvin, "500 mireds = 2000 K")
        assertEquals(6536, ct.maxKelvin, "153 mireds ≈ 6536 K")

        val state = HomeAssistantMapper.state(ctLight)
        assertEquals(CapabilityValue.Number(2703.0), state.values[Capability.COLOR_TEMPERATURE], "370 mireds ≈ 2703 K")
        assertEquals(CapabilityValue.Bool(true), state.values[Capability.POWER])
        assertEquals(CapabilityValue.Number(100.0), state.values[Capability.BRIGHTNESS])

        val off = HomeAssistantMapper.action(light, DeviceCommand(Capability.POWER, CapabilityValue.Bool(false)))!!
        assertEquals("turn_off", off.service)
        val warm = HomeAssistantMapper.action(light, DeviceCommand(Capability.COLOR_TEMPERATURE, CapabilityValue.Number(2500.0)))!!
        assertEquals("400", warm.data.getValue("color_temp").toString(), "kelvin converted back to mireds")

        val sensor = entity("sensor.living_temp", "21.5", buildJsonObject { put("device_class", "temperature"); put("unit_of_measurement", "°C") })
        assertEquals(DeviceType.SENSOR, HomeAssistantMapper.deviceType(sensor))
        assertEquals(CapabilityValue.Number(21.5), HomeAssistantMapper.state(sensor).values[HomeAssistantMapper.SENSOR_VALUE])
    }
}
