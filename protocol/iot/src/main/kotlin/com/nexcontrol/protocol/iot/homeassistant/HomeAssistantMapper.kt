package com.nexcontrol.protocol.iot.homeassistant

import com.nexcontrol.core.model.Availability
import com.nexcontrol.core.model.Capability
import com.nexcontrol.core.model.CapabilityValue
import com.nexcontrol.core.model.DeviceCommand
import com.nexcontrol.core.model.DeviceStateSnapshot
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.core.model.SensorKind
import kotlin.math.roundToInt

/**
 * Translates between Home Assistant entities and NexControl's provider-neutral device model, so imported entities
 * appear on Home, in search and in the device list like any other device. What a device can do comes from the
 * entity's attributes (supported features, colour modes), never from its type.
 */
object HomeAssistantMapper {
    /** Capability id of a sensor's value. */
    const val SENSOR_VALUE = "value"

    fun deviceType(entity: HaEntity): DeviceType = when (entity.domain) {
        HaDomains.LIGHT -> DeviceType.LIGHT
        HaDomains.SWITCH, HaDomains.INPUT_BOOLEAN -> if (entity.deviceClass() == "outlet") DeviceType.PLUG else DeviceType.SWITCH
        HaDomains.FAN -> DeviceType.FAN
        HaDomains.CLIMATE -> DeviceType.THERMOSTAT
        HaDomains.SENSOR, HaDomains.BINARY_SENSOR -> DeviceType.SENSOR
        else -> DeviceType.OTHER
    }

    fun capabilities(entity: HaEntity): List<Capability> = buildList {
        if (entity.domain in HaDomains.TOGGLE && entity.domain != HaDomains.LOCK) add(Capability.OnOff())
        if (entity.supportsLightBrightness()) add(Capability.Brightness())
        entity.getColorTemperature()?.let { ct ->
            val (low, high) = kelvinRange(ct)
            add(Capability.ColorTemperature(minKelvin = low, maxKelvin = high))
        }
        if (entity.supportsLightColor()) add(Capability.Color())
        entity.getFanSteps()?.let { add(Capability.FanSpeed(levels = it)) }
        when (entity.domain) {
            HaDomains.SENSOR -> add(Capability.Sensor(SENSOR_VALUE, sensorKind(entity.deviceClass()), entity.unitOfMeasurement().orEmpty()))
            HaDomains.BINARY_SENSOR -> add(Capability.Sensor(SENSOR_VALUE, binarySensorKind(entity.deviceClass()), ""))
            HaDomains.CLIMATE -> add(Capability.Sensor(SENSOR_VALUE, SensorKind.TEMPERATURE, entity.string("temperature_unit") ?: "°"))
        }
    }

    fun state(entity: HaEntity): DeviceStateSnapshot {
        val values = buildMap<String, CapabilityValue> {
            if (entity.domain in HaDomains.TOGGLE && entity.domain != HaDomains.LOCK && !entity.isUnavailable) {
                put(Capability.POWER, CapabilityValue.Bool(entity.isActive()))
            }
            entity.getLightBrightness()?.let { put(Capability.BRIGHTNESS, CapabilityValue.Number(it.value.toDouble())) }
            entity.getColorTemperature()?.takeIf { it.inUse }?.let { put(Capability.COLOR_TEMPERATURE, CapabilityValue.Number(toKelvin(it.current, it.isKelvin).toDouble())) }
            entity.getLightRgb()?.let { (r, g, b) -> put(Capability.COLOR, CapabilityValue.Rgb(r, g, b)) }
            val levels = entity.getFanSteps()
            val speed = entity.getFanSpeed()
            if (levels != null && speed != null) {
                put(Capability.FAN_SPEED, CapabilityValue.Number((speed.value / PERCENT * levels).roundToInt().toDouble()))
            }
            when (entity.domain) {
                HaDomains.SENSOR -> put(
                    SENSOR_VALUE,
                    entity.state.toDoubleOrNull()?.let { CapabilityValue.Number(it) } ?: CapabilityValue.Text(entity.state),
                )
                HaDomains.BINARY_SENSOR -> put(SENSOR_VALUE, CapabilityValue.Bool(entity.state == "on"))
                HaDomains.CLIMATE -> entity.getClimateControls()?.currentTemperature?.let { put(SENSOR_VALUE, CapabilityValue.Number(it.toDouble())) }
            }
        }
        return DeviceStateSnapshot(values, if (entity.isUnavailable) Availability.OFFLINE else Availability.ONLINE)
    }

    /** The Home Assistant action for a NexControl command, or null when the entity cannot do it. */
    fun action(entity: HaEntity, command: DeviceCommand): HaAction? = when (command.capabilityId) {
        Capability.POWER -> (command.value as? CapabilityValue.Bool)?.let { HaActions.setOn(entity, it.value) }
        Capability.BRIGHTNESS -> (command.value as? CapabilityValue.Number)?.let { HaActions.lightBrightness(entity, it.value.toFloat()) }
        Capability.COLOR_TEMPERATURE -> (command.value as? CapabilityValue.Number)?.let { value ->
            entity.getColorTemperature()?.let { ct ->
                val kelvin = value.value.toFloat()
                HaActions.lightColorTemperature(entity, if (ct.isKelvin) kelvin else MIRED_FACTOR / kelvin, ct.isKelvin)
            }
        }
        Capability.COLOR -> (command.value as? CapabilityValue.Rgb)?.let { HaActions.lightRgb(entity, it.red, it.green, it.blue) }
        Capability.FAN_SPEED -> (command.value as? CapabilityValue.Number)?.let { value ->
            entity.getFanSteps()?.let { levels -> HaActions.fanPercentage(entity, (value.value.toFloat() / levels * PERCENT).coerceIn(0f, PERCENT)) }
        }
        else -> null
    }

    fun sensorKind(deviceClass: String?): SensorKind = when (deviceClass) {
        "temperature" -> SensorKind.TEMPERATURE
        "humidity" -> SensorKind.HUMIDITY
        "illuminance" -> SensorKind.ILLUMINANCE
        "power" -> SensorKind.POWER
        "energy" -> SensorKind.ENERGY
        "voltage" -> SensorKind.VOLTAGE
        "battery" -> SensorKind.BATTERY
        else -> SensorKind.OTHER
    }

    private fun binarySensorKind(deviceClass: String?): SensorKind = when (deviceClass) {
        "motion", "occupancy", "presence" -> SensorKind.MOTION
        "door", "window", "opening", "garage_door" -> SensorKind.CONTACT
        "battery" -> SensorKind.BATTERY
        else -> SensorKind.OTHER
    }

    /** Kelvin range of a light, converting mireds (servers before 2022.11): more mireds = warmer = fewer kelvin. */
    private fun kelvinRange(ct: HaColorTemperature): Pair<Int, Int> =
        if (ct.isKelvin) ct.min.roundToInt() to ct.max.roundToInt() else toKelvin(ct.max, false) to toKelvin(ct.min, false)

    private fun toKelvin(value: Float, isKelvin: Boolean): Int = if (isKelvin) value.roundToInt() else (MIRED_FACTOR / value).roundToInt()

    private const val PERCENT = 100f
    private const val MIRED_FACTOR = 1_000_000f
}
