package com.nexcontrol.feature.iot.hub

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Window
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.nexcontrol.feature.iot.R
import com.nexcontrol.protocol.iot.homeassistant.HaDomains
import com.nexcontrol.protocol.iot.homeassistant.HaEntity
import com.nexcontrol.protocol.iot.homeassistant.deviceClass
import com.nexcontrol.protocol.iot.homeassistant.getClimateControls
import com.nexcontrol.protocol.iot.homeassistant.getCoverControls
import com.nexcontrol.protocol.iot.homeassistant.getLightBrightness
import com.nexcontrol.protocol.iot.homeassistant.getMediaControls
import com.nexcontrol.protocol.iot.homeassistant.unitOfMeasurement
import java.text.DecimalFormat
import kotlin.math.roundToInt

/** The filter chips above the entity list. */
enum class DomainFilter(val label: Int, val domains: Set<String>) {
    ALL(R.string.iot_filter_all, emptySet()),
    LIGHTS(R.string.iot_filter_lights, setOf(HaDomains.LIGHT)),
    SWITCHES(R.string.iot_filter_switches, setOf(HaDomains.SWITCH, HaDomains.INPUT_BOOLEAN, HaDomains.SIREN, HaDomains.REMOTE)),
    CLIMATE(R.string.iot_filter_climate, setOf(HaDomains.CLIMATE, HaDomains.FAN, HaDomains.HUMIDIFIER, "water_heater")),
    COVERS(R.string.iot_filter_covers, setOf(HaDomains.COVER, HaDomains.LOCK)),
    MEDIA(R.string.iot_filter_media, setOf(HaDomains.MEDIA_PLAYER)),
    SENSORS(R.string.iot_filter_sensors, setOf(HaDomains.SENSOR, HaDomains.BINARY_SENSOR)),
    SCENES(R.string.iot_filter_scenes, setOf(HaDomains.SCENE, HaDomains.SCRIPT, HaDomains.AUTOMATION, HaDomains.BUTTON, HaDomains.INPUT_BUTTON)),
    OTHER(R.string.iot_filter_other, emptySet()),
    ;

    fun matches(domain: String): Boolean = when (this) {
        ALL -> domain !in HIDDEN_DOMAINS
        OTHER -> domain !in HIDDEN_DOMAINS && entries.none { it != ALL && it != OTHER && domain in it.domains }
        else -> domain in domains
    }

    companion object {
        /** Bookkeeping domains Home Assistant keeps out of everyday dashboards too. */
        val HIDDEN_DOMAINS = setOf("zone", "update", "persistent_notification", "event", "tts", "stt", "conversation", "tag", "image")
    }
}

/** A Material icon per domain (no Home Assistant / MDI branding). */
fun HaEntity.icon(): ImageVector = when (domain) {
    HaDomains.LIGHT -> Icons.Outlined.Lightbulb
    HaDomains.SWITCH -> if (deviceClass() == "outlet") Icons.Outlined.Power else Icons.Outlined.ToggleOn
    HaDomains.INPUT_BOOLEAN, HaDomains.SIREN, HaDomains.REMOTE -> Icons.Outlined.ToggleOn
    HaDomains.FAN -> Icons.Outlined.Air
    HaDomains.CLIMATE, "water_heater" -> Icons.Outlined.Thermostat
    HaDomains.HUMIDIFIER -> Icons.Outlined.WaterDrop
    HaDomains.COVER -> if (deviceClass() == "door" || deviceClass() == "garage") Icons.Outlined.DoorFront else Icons.Outlined.Window
    HaDomains.LOCK -> if (state == "locked") Icons.Outlined.Lock else Icons.Outlined.LockOpen
    HaDomains.MEDIA_PLAYER -> Icons.Outlined.Speaker
    HaDomains.SENSOR -> if (deviceClass() == "temperature") Icons.Outlined.Thermostat else Icons.Outlined.Sensors
    HaDomains.BINARY_SENSOR -> if (deviceClass() in setOf("door", "window", "opening", "garage_door")) Icons.Outlined.DoorFront else Icons.Outlined.Sensors
    HaDomains.SCENE -> Icons.Outlined.Palette
    HaDomains.SCRIPT -> Icons.Outlined.Code
    HaDomains.AUTOMATION -> Icons.Outlined.AutoMode
    HaDomains.BUTTON, HaDomains.INPUT_BUTTON -> Icons.Outlined.TouchApp
    HaDomains.NUMBER, HaDomains.INPUT_NUMBER -> Icons.Outlined.Tune
    HaDomains.VACUUM -> Icons.Outlined.CleaningServices
    HaDomains.CAMERA -> Icons.Outlined.Videocam
    HaDomains.PERSON, HaDomains.DEVICE_TRACKER -> Icons.Outlined.Person
    else -> Icons.Outlined.Devices
}

/** The state as people read it: "On · 60 %", "Open · 40 %", "21.5 °C", "Heat · now 19 °C". */
@Composable
fun HaEntity.friendlyState(): String {
    if (state == HaEntity.STATE_UNAVAILABLE) return stringResource(R.string.iot_state_unavailable)
    if (state == HaEntity.STATE_UNKNOWN) return stringResource(R.string.iot_state_unknown)
    return when (domain) {
        HaDomains.LIGHT -> getLightBrightness()?.let { stringResource(R.string.iot_state_on_percent, it.value.roundToInt()) } ?: onOff()
        HaDomains.COVER -> {
            val position = getCoverControls()?.position?.value?.roundToInt()
            when {
                state == "open" && position != null && position in 1..99 -> stringResource(R.string.iot_state_position, position)
                else -> wordFor(state)
            }
        }
        HaDomains.CLIMATE -> {
            val current = getClimateControls()?.currentTemperature
            val mode = hvacLabel(state)
            if (current != null) stringResource(R.string.iot_state_climate, mode, formatNumber(current.toDouble(), temperatureUnit())) else mode
        }
        HaDomains.MEDIA_PLAYER -> listOfNotNull(wordFor(state), getMediaControls()?.title).joinToString(" · ")
        HaDomains.SENSOR -> state.toDoubleOrNull()?.let { formatNumber(it, unitOfMeasurement()) } ?: wordFor(state)
        HaDomains.BINARY_SENSOR -> when (deviceClass()) {
            "door", "window", "opening", "garage_door" -> stringResource(if (state == "on") R.string.iot_state_open else R.string.iot_state_closed)
            "motion", "occupancy", "presence", "moisture", "smoke", "gas" ->
                stringResource(if (state == "on") R.string.iot_state_detected else R.string.iot_state_clear)
            else -> onOff()
        }
        HaDomains.SCENE, HaDomains.SCRIPT, HaDomains.BUTTON, HaDomains.INPUT_BUTTON -> ""
        else -> wordFor(state)
    }
}

@Composable
private fun HaEntity.onOff(): String = stringResource(if (state == "on") R.string.iot_state_on else R.string.iot_state_off)

@Composable
private fun wordFor(state: String): String = when (state) {
    "on" -> stringResource(R.string.iot_state_on)
    "off" -> stringResource(R.string.iot_state_off)
    "open" -> stringResource(R.string.iot_state_open)
    "closed" -> stringResource(R.string.iot_state_closed)
    "opening" -> stringResource(R.string.iot_state_opening)
    "closing" -> stringResource(R.string.iot_state_closing)
    "locked" -> stringResource(R.string.iot_state_locked)
    "unlocked" -> stringResource(R.string.iot_state_unlocked)
    "locking" -> stringResource(R.string.iot_state_locking)
    "unlocking" -> stringResource(R.string.iot_state_unlocking)
    "playing" -> stringResource(R.string.iot_state_playing)
    "paused" -> stringResource(R.string.iot_state_paused)
    "idle", "standby" -> stringResource(R.string.iot_state_idle)
    else -> state.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
fun hvacLabel(mode: String): String = when (mode) {
    "off" -> stringResource(R.string.iot_hvac_off)
    "heat" -> stringResource(R.string.iot_hvac_heat)
    "cool" -> stringResource(R.string.iot_hvac_cool)
    "heat_cool" -> stringResource(R.string.iot_hvac_heat_cool)
    "auto" -> stringResource(R.string.iot_hvac_auto)
    "dry" -> stringResource(R.string.iot_hvac_dry)
    "fan_only" -> stringResource(R.string.iot_hvac_fan_only)
    else -> mode.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Home Assistant puts the temperature unit in the server config, not on climate entities: fall back to "°". */
fun HaEntity.temperatureUnit(): String = string("temperature_unit") ?: "°"

fun formatNumber(value: Double, unit: String?): String {
    val text = DecimalFormat("#,##0.#").format(value)
    return when {
        unit.isNullOrBlank() -> text
        unit.startsWith("°") -> "$text$unit"
        else -> "$text $unit"
    }
}
