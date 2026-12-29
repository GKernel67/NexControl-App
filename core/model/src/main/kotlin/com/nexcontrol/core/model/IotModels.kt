package com.nexcontrol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * Integration providers. Each one is an adapter with explicit, documented behaviour; NexControl never
 * pretends to control hardware it has no adapter for.
 */
enum class IotProviderType(val displayName: String, val support: EngineSupport, val needsHub: Boolean) {
    MQTT_GENERIC("Generic MQTT", EngineSupport.SUPPORTED, needsHub = true),
    TASMOTA_MQTT("Tasmota (MQTT)", EngineSupport.SUPPORTED, needsHub = true),
    TASMOTA_HTTP("Tasmota (HTTP)", EngineSupport.SUPPORTED, needsHub = false),
    SHELLY_GEN2("Shelly Gen2+ (HTTP RPC)", EngineSupport.SUPPORTED, needsHub = false),
    HOME_ASSISTANT("Home Assistant", EngineSupport.SUPPORTED, needsHub = true),
    HTTP_GENERIC("Generic HTTP", EngineSupport.SUPPORTED, needsHub = false),
    MATTER("Matter", EngineSupport.PLANNED, needsHub = false),
}

/** A broker or hub that devices are reached through (MQTT broker, Home Assistant instance). */
@Serializable
@SerialName("iot-hub")
data class IotHubConfig(
    val provider: IotHubType,
    override val host: String,
    override val port: Int = provider.defaultPort,
    val useTls: Boolean = provider.defaultTls,
    val username: String = "",
    /** MQTT password or Home Assistant long-lived access token. */
    val credentialId: CredentialId? = null,
    val clientId: String = "",
    val keepAliveSeconds: Int = DEFAULT_KEEPALIVE_SECONDS,
    /** Explicit opt-in for plaintext on a non-local network address. */
    val allowInsecureRemote: Boolean = false,
) : ConnectionConfig {
    override val kind get() = ConnectionKind.IOT_HUB
    override val endpointSummary get() = formatEndpoint(username, host, port, provider.defaultPort)
    override val credentialIds get() = setOfNotNull(credentialId)

    companion object {
        const val DEFAULT_KEEPALIVE_SECONDS = 60
    }
}

enum class IotHubType(val displayName: String, val defaultPort: Int, val defaultTls: Boolean) {
    MQTT_BROKER("MQTT broker", 1883, false),
    HOME_ASSISTANT("Home Assistant", 8123, false),
}

data class Room(
    val id: RoomId,
    val name: String,
    /** Top-level grouping such as "Home" or "Lab". */
    val home: String = DEFAULT_HOME,
    val sortOrder: Int = 0,
) {
    companion object { const val DEFAULT_HOME = "Home" }
}

enum class DeviceType { LIGHT, PLUG, SWITCH, FAN, SENSOR, THERMOSTAT, COMPUTER, OTHER }

/**
 * A controllable or observable device. What it can do is described by [capabilities], discovered from
 * the provider or declared by the user — never inferred from [type], which is purely presentational.
 */
data class Device(
    val id: DeviceId,
    val name: String,
    val type: DeviceType,
    val roomId: RoomId?,
    val provider: IotProviderType,
    /** Hub connection for MQTT / Home Assistant providers. */
    val hubConnectionId: ConnectionId? = null,
    val endpoint: DeviceEndpoint,
    val capabilities: List<Capability>,
    val favorite: Boolean = false,
    val credentialId: CredentialId? = null,
    val lastKnownState: DeviceState = DeviceState.Unknown,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** Provider-specific addressing. */
@Serializable
sealed interface DeviceEndpoint {
    @Serializable
    @SerialName("http")
    data class Http(
        val baseUrl: String,
        /** Shelly / Tasmota channel or relay index. */
        val channel: Int = 0,
        val allowCleartext: Boolean = false,
    ) : DeviceEndpoint

    @Serializable
    @SerialName("mqtt")
    data class Mqtt(
        /** For Tasmota: the device topic (`cmnd/<topic>/POWER`). For generic MQTT: unused. */
        val deviceTopic: String = "",
        val commandTopics: Map<String, String> = emptyMap(),
        val stateTopics: Map<String, String> = emptyMap(),
        val payloadOn: String = "ON",
        val payloadOff: String = "OFF",
        val availabilityTopic: String = "",
        val retainCommands: Boolean = false,
    ) : DeviceEndpoint

    @Serializable
    @SerialName("home-assistant")
    data class HomeAssistant(val entityId: String) : DeviceEndpoint

    /** Generic HTTP: user-defined request templates per capability. */
    @Serializable
    @SerialName("http-generic")
    data class HttpTemplates(
        val commands: Map<String, HttpRequestTemplate> = emptyMap(),
        val statusRequest: HttpRequestTemplate? = null,
        /** capabilityId -> dotted JSON path in the status response, e.g. `relay.on`. */
        val statusJsonPaths: Map<String, String> = emptyMap(),
        val allowCleartext: Boolean = false,
    ) : DeviceEndpoint
}

@Serializable
data class HttpRequestTemplate(
    val method: String = "POST",
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** `{{value}}` is replaced with the command value. */
    val body: String = "",
)

/** Dynamic capability descriptors. The UI renders controls from these, not from [DeviceType]. */
@Serializable
sealed interface Capability {
    val id: String

    @Serializable
    @SerialName("on-off")
    data class OnOff(override val id: String = POWER) : Capability

    @Serializable
    @SerialName("brightness")
    data class Brightness(override val id: String = BRIGHTNESS, val min: Int = 0, val max: Int = 100) : Capability

    @Serializable
    @SerialName("color")
    data class Color(override val id: String = COLOR) : Capability

    @Serializable
    @SerialName("color-temperature")
    data class ColorTemperature(
        override val id: String = COLOR_TEMPERATURE,
        val minKelvin: Int = 2700,
        val maxKelvin: Int = 6500,
    ) : Capability

    @Serializable
    @SerialName("fan-speed")
    data class FanSpeed(override val id: String = FAN_SPEED, val levels: Int = 3) : Capability

    @Serializable
    @SerialName("sensor")
    data class Sensor(override val id: String, val sensorKind: SensorKind, val unit: String) : Capability

    companion object {
        const val POWER = "power"
        const val BRIGHTNESS = "brightness"
        const val COLOR = "color"
        const val COLOR_TEMPERATURE = "color_temperature"
        const val FAN_SPEED = "fan_speed"
    }
}

enum class SensorKind { TEMPERATURE, HUMIDITY, MOTION, CONTACT, ILLUMINANCE, POWER, ENERGY, VOLTAGE, BATTERY, OTHER }

/** Values carried by commands, state and automation thresholds. */
@Serializable
sealed interface CapabilityValue {
    @Serializable
    @SerialName("bool")
    data class Bool(val value: Boolean) : CapabilityValue

    @Serializable
    @SerialName("number")
    data class Number(val value: Double) : CapabilityValue

    @Serializable
    @SerialName("color")
    data class Rgb(val red: Int, val green: Int, val blue: Int) : CapabilityValue {
        init {
            require(red in 0..255 && green in 0..255 && blue in 0..255) { "RGB components must be 0..255" }
        }
    }

    @Serializable
    @SerialName("text")
    data class Text(val value: String) : CapabilityValue
}

enum class Availability { ONLINE, OFFLINE, UNKNOWN }

@Serializable
data class DeviceStateSnapshot(
    val values: Map<String, CapabilityValue> = emptyMap(),
    val availability: Availability = Availability.UNKNOWN,
)

/** Last known state; [lastSeen] is when the provider last confirmed it. */
data class DeviceState(
    val values: Map<String, CapabilityValue>,
    val availability: Availability,
    val lastSeen: Instant?,
) {
    fun bool(capabilityId: String): Boolean? = (values[capabilityId] as? CapabilityValue.Bool)?.value
    fun number(capabilityId: String): Double? = (values[capabilityId] as? CapabilityValue.Number)?.value

    companion object {
        val Unknown = DeviceState(emptyMap(), Availability.UNKNOWN, null)
    }
}

data class DeviceCommand(val capabilityId: String, val value: CapabilityValue)
