/*
 * Derived from Home Assistant Companion for Android (https://github.com/home-assistant/android),
 * commit 21168025248b0efc51e6bb4e285208a53f03ed46,
 * common/src/main/kotlin/io/homeassistant/companion/android/common/data/integration/Entity.kt,
 * common/src/main/kotlin/io/homeassistant/companion/android/common/data/integration/IntegrationDomains.kt
 * Licensed under the Apache License, Version 2.0 (docs/licenses/HomeAssistant-Android-Apache-2.0.txt).
 * Modified by NexControl: attributes kept as a kotlinx JsonObject instead of Map<String, Any?> with custom
 * serializers; timestamps as Instant; Android (Context, Color, Timber, MDI icons) and display-manager code
 * removed; helper functions kept with their upstream logic (supported-feature bitmasks, brightness and
 * colour-temperature handling, fan steps, climate / cover / media / number controls, isActive, press action);
 * getFanSteps returns the number of speeds rather than slider ticks; cover open/close/stop support added.
 */
package com.nexcontrol.protocol.iot.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.round

/** A Home Assistant entity state as delivered by `get_states` / `subscribe_entities`. */
data class HaEntity(
    val entityId: String,
    val state: String,
    val attributes: JsonObject,
    val lastChanged: Instant,
    val lastUpdated: Instant,
) {
    /** The domain part of [entityId] (`light` for `light.kitchen`). */
    val domain: String get() = entityId.substringBefore('.')

    /** `friendly_name`, else the object id with underscores as spaces. */
    val friendlyName: String
        get() = string("friendly_name")?.takeIf { it.isNotBlank() }
            ?: entityId.substringAfter('.').replace('_', ' ')

    val isUnavailable: Boolean get() = state == STATE_UNAVAILABLE || state == STATE_UNKNOWN

    fun string(name: String): String? = (attributes[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    fun number(name: String): Double? = (attributes[name] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }

    fun bool(name: String): Boolean? = (attributes[name] as? JsonPrimitive)?.booleanOrNull

    fun stringList(name: String): List<String> =
        (attributes[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty()

    fun numberList(name: String): List<Double> =
        (attributes[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }.orEmpty()

    companion object {
        const val STATE_UNAVAILABLE = "unavailable"
        const val STATE_UNKNOWN = "unknown"

        /** Parses one item of `get_states` (ISO-8601 timestamps). */
        fun fromState(json: JsonObject): HaEntity {
            val entityId = json.getValue("entity_id").jsonPrimitive.content
            val lastChanged = parseIso(json["last_changed"]) ?: Instant.EPOCH
            return HaEntity(
                entityId = entityId,
                state = stateOf(json["state"]),
                attributes = json["attributes"] as? JsonObject ?: JsonObject(emptyMap()),
                lastChanged = lastChanged,
                lastUpdated = parseIso(json["last_updated"]) ?: lastChanged,
            )
        }

        /**
         * The state of an entity is always meant to be a string; some custom integrations send other JSON. Like
         * upstream, accept it without crashing and fall back to an empty state.
         */
        internal fun stateOf(element: JsonElement?): String = when (element) {
            is JsonPrimitive -> if (element is JsonNull) "" else element.content
            else -> ""
        }

        private fun parseIso(element: JsonElement?): Instant? =
            (element as? JsonPrimitive)?.content?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

        internal fun epochSeconds(value: Double): Instant = Instant.ofEpochSecond(round(value).toLong())
    }
}

/** Domain names used by NexControl's controls. */
object HaDomains {
    const val LIGHT = "light"
    const val SWITCH = "switch"
    const val INPUT_BOOLEAN = "input_boolean"
    const val FAN = "fan"
    const val COVER = "cover"
    const val CLIMATE = "climate"
    const val LOCK = "lock"
    const val MEDIA_PLAYER = "media_player"
    const val SENSOR = "sensor"
    const val BINARY_SENSOR = "binary_sensor"
    const val SCENE = "scene"
    const val SCRIPT = "script"
    const val BUTTON = "button"
    const val INPUT_BUTTON = "input_button"
    const val NUMBER = "number"
    const val INPUT_NUMBER = "input_number"
    const val VACUUM = "vacuum"
    const val AUTOMATION = "automation"
    const val HUMIDIFIER = "humidifier"
    const val SIREN = "siren"
    const val REMOTE = "remote"
    const val ALARM_CONTROL_PANEL = "alarm_control_panel"
    const val CAMERA = "camera"
    const val PERSON = "person"
    const val DEVICE_TRACKER = "device_tracker"

    val PRESS = setOf(BUTTON, INPUT_BUTTON)
    val TOGGLE = setOf(AUTOMATION, COVER, FAN, HUMIDIFIER, INPUT_BOOLEAN, LIGHT, LOCK, MEDIA_PLAYER, REMOTE, SIREN, SWITCH)

    /** Domains that a single tap can act on (upstream `APP_PRESS_ACTION_DOMAINS`). */
    val TAP_ACTION = PRESS + TOGGLE + setOf(SCENE, SCRIPT)
}

/** Supported-feature bits and attribute values from Home Assistant core (upstream `EntityExt`). */
object HaFeatures {
    const val CLIMATE_TARGET_TEMPERATURE = 1
    const val CLIMATE_TARGET_TEMPERATURE_RANGE = 2
    const val COVER_OPEN = 1
    const val COVER_CLOSE = 2
    const val COVER_SET_POSITION = 4
    const val COVER_STOP = 8
    const val FAN_SET_SPEED = 1
    const val LIGHT_BRIGHTNESS_DEPRECATED = 1
    const val LIGHT_COLOR_TEMP_DEPRECATED = 2
    const val LIGHT_MODE_COLOR_TEMP = "color_temp"
    val LIGHT_MODES_WITHOUT_BRIGHTNESS = setOf("unknown", "onoff")
    val LIGHT_MODES_WITH_COLOR = setOf("hs", "rgb", "rgbw", "rgbww", "xy")
    const val MEDIA_PAUSE = 1
    const val MEDIA_VOLUME_SET = 4
    const val MEDIA_VOLUME_MUTE = 8
    const val MEDIA_PREVIOUS_TRACK = 16
    const val MEDIA_NEXT_TRACK = 32
    const val MEDIA_STOP = 4096
    const val MEDIA_PLAY = 16384
    const val VACUUM_TURN_ON = 1
}

/** A value with its allowed range, as the frontend's more-info controls use. */
data class HaPosition(val value: Float, val min: Float, val max: Float)

/**
 * Colour temperature in kelvin on servers >= 2022.11, in mireds before. [inUse] is false while the light is in
 * another colour mode: [current] is then only the range's end, not the light's colour (upstream returns null).
 */
data class HaColorTemperature(val current: Float, val min: Float, val max: Float, val isKelvin: Boolean, val inUse: Boolean)

data class HaClimateControls(
    val currentTemperature: Float?,
    val targetTemperature: Float?,
    val targetTemperatureStep: Float?,
    val hvacAction: String?,
    val minTemperature: Float?,
    val maxTemperature: Float?,
    val hvacModes: List<String>,
    val supportsTargetTemperature: Boolean,
)

data class HaMediaControls(
    val volume: HaPosition?,
    val isVolumeMuted: Boolean,
    val supportsPlay: Boolean,
    val supportsPause: Boolean,
    val supportsStop: Boolean,
    val supportsPreviousTrack: Boolean,
    val supportsNextTrack: Boolean,
    val supportsVolumeMute: Boolean,
    val title: String?,
    val artist: String?,
)

data class HaCoverControls(
    val position: HaPosition?,
    val supportsSetPosition: Boolean,
    val supportsOpen: Boolean,
    val supportsClose: Boolean,
    val supportsStop: Boolean,
)

fun HaEntity.supportsFeature(feature: Int): Boolean = ((number("supported_features")?.toInt() ?: 0) and feature) != 0

fun HaEntity.deviceClass(): String? = string("device_class")

fun HaEntity.unitOfMeasurement(): String? = string("unit_of_measurement")?.takeIf { it.isNotBlank() }

/** Whether a single tap on the entity's tile can act on it. */
fun HaEntity.isUsableInTile(): Boolean = domain in HaDomains.TAP_ACTION

fun HaEntity.supportsLightBrightness(): Boolean {
    if (domain != HaDomains.LIGHT) return false
    // HA Core 2021.5 changed brightness detection; like upstream, accept both.
    val modes = stringList("supported_color_modes")
    return (modes - HaFeatures.LIGHT_MODES_WITHOUT_BRIGHTNESS).isNotEmpty() ||
        supportsFeature(HaFeatures.LIGHT_BRIGHTNESS_DEPRECATED)
}

/** Brightness in percent while the light is on, else null (frontend more-info-light). */
fun HaEntity.getLightBrightness(): HaPosition? {
    if (!supportsLightBrightness() || state != "on") return null
    val percent = number("brightness")?.div(BRIGHTNESS_MAX)?.times(PERCENT)?.toFloat() ?: 0f
    return HaPosition(percent.coerceIn(0f, PERCENT.toFloat()), 0f, PERCENT.toFloat())
}

fun HaEntity.supportsLightColorTemperature(): Boolean {
    if (domain != HaDomains.LIGHT) return false
    return HaFeatures.LIGHT_MODE_COLOR_TEMP in stringList("supported_color_modes") ||
        supportsFeature(HaFeatures.LIGHT_COLOR_TEMP_DEPRECATED)
}

fun HaEntity.supportsLightColor(): Boolean =
    domain == HaDomains.LIGHT && stringList("supported_color_modes").any { it in HaFeatures.LIGHT_MODES_WITH_COLOR }

/**
 * The light's colour-temperature range, also while it is in another colour mode so it can be switched to one
 * (see [HaColorTemperature.inUse]). Kelvin was added in 2022.11; older servers only report mireds.
 */
fun HaEntity.getColorTemperature(): HaColorTemperature? {
    if (!supportsLightColorTemperature()) return null
    val isKelvin = attributes.containsKey("min_color_temp_kelvin") || attributes.containsKey("color_temp_kelvin")
    val min = number(if (isKelvin) "min_color_temp_kelvin" else "min_mireds")?.toFloat() ?: return null
    val max = number(if (isKelvin) "max_color_temp_kelvin" else "max_mireds")?.toFloat() ?: return null
    val current = number(if (isKelvin) "color_temp_kelvin" else "color_temp")?.toFloat() ?: min
    val inUse = string("color_mode") == HaFeatures.LIGHT_MODE_COLOR_TEMP
    return HaColorTemperature(current.coerceIn(min, max), min, max, isKelvin, inUse)
}

/** `rgb_color` while the light is on. */
fun HaEntity.getLightRgb(): Triple<Int, Int, Int>? {
    if (domain != HaDomains.LIGHT || state == "off") return null
    val rgb = numberList("rgb_color").map { it.toInt() }
    return if (rgb.size == RGB_SIZE) Triple(rgb[0], rgb[1], rgb[2]) else null
}

fun HaEntity.supportsFanSetSpeed(): Boolean = domain == HaDomains.FAN && supportsFeature(HaFeatures.FAN_SET_SPEED)

fun HaEntity.getFanSpeed(): HaPosition? {
    if (!supportsFanSetSpeed()) return null
    val value = number("percentage")?.toFloat() ?: 0f
    return HaPosition(value.coerceIn(0f, PERCENT.toFloat()), 0f, PERCENT.toFloat())
}

/** Number of speeds above "off", from `percentage_step` (upstream getFanSteps returns this minus one, for slider ticks). */
fun HaEntity.getFanSteps(): Int? {
    if (!supportsFanSetSpeed()) return null
    fun calculateNumStep(percentageStep: Double): Int {
        val numSteps = round(PERCENT / percentageStep).toInt()
        if (numSteps <= MAX_FAN_STEPS) return numSteps
        if (numSteps % MAX_FAN_STEPS == 0) return MAX_FAN_STEPS
        return calculateNumStep(percentageStep * 2)
    }
    return calculateNumStep(number("percentage_step") ?: 1.0)
}

fun HaEntity.getCoverControls(): HaCoverControls? {
    if (domain != HaDomains.COVER) return null
    val position = number("current_position")?.toFloat()?.let { HaPosition(it.coerceIn(0f, PERCENT.toFloat()), 0f, PERCENT.toFloat()) }
    return HaCoverControls(
        position = position,
        supportsSetPosition = supportsFeature(HaFeatures.COVER_SET_POSITION),
        supportsOpen = supportsFeature(HaFeatures.COVER_OPEN),
        supportsClose = supportsFeature(HaFeatures.COVER_CLOSE),
        supportsStop = supportsFeature(HaFeatures.COVER_STOP),
    )
}

fun HaEntity.getClimateControls(): HaClimateControls? {
    if (domain != HaDomains.CLIMATE) return null
    return HaClimateControls(
        currentTemperature = number("current_temperature")?.toFloat(),
        targetTemperature = number("temperature")?.toFloat(),
        targetTemperatureStep = number("target_temp_step")?.toFloat(),
        hvacAction = string("hvac_action"),
        minTemperature = number("min_temp")?.toFloat(),
        maxTemperature = number("max_temp")?.toFloat(),
        hvacModes = stringList("hvac_modes"),
        supportsTargetTemperature = supportsFeature(
            HaFeatures.CLIMATE_TARGET_TEMPERATURE or HaFeatures.CLIMATE_TARGET_TEMPERATURE_RANGE,
        ),
    )
}

/** Value range of a number or input_number entity. */
fun HaEntity.getNumberRange(): Pair<HaPosition, Float>? {
    if (domain != HaDomains.NUMBER && domain != HaDomains.INPUT_NUMBER) return null
    val position = HaPosition(state.toFloatOrNull() ?: 0f, number("min")?.toFloat() ?: 0f, number("max")?.toFloat() ?: 1f)
    return position to (number("step")?.toFloat() ?: 1f)
}

fun HaEntity.getMediaControls(): HaMediaControls? {
    if (domain != HaDomains.MEDIA_PLAYER) return null
    val volume = if (supportsFeature(HaFeatures.MEDIA_VOLUME_SET)) {
        HaPosition(((number("volume_level") ?: 0.0) * PERCENT).toFloat().coerceIn(0f, PERCENT.toFloat()), 0f, PERCENT.toFloat())
    } else {
        null
    }
    return HaMediaControls(
        volume = volume,
        isVolumeMuted = bool("is_volume_muted") ?: false,
        supportsPlay = supportsFeature(HaFeatures.MEDIA_PLAY),
        supportsPause = supportsFeature(HaFeatures.MEDIA_PAUSE),
        supportsStop = supportsFeature(HaFeatures.MEDIA_STOP),
        supportsPreviousTrack = supportsFeature(HaFeatures.MEDIA_PREVIOUS_TRACK),
        supportsNextTrack = supportsFeature(HaFeatures.MEDIA_NEXT_TRACK),
        supportsVolumeMute = supportsFeature(HaFeatures.MEDIA_VOLUME_MUTE),
        title = string("media_title"),
        artist = string("media_artist") ?: string("media_album_artist"),
    )
}

/** Transitional states (opening, locking, …) shown as busy. */
fun HaEntity.isExecuting(): Boolean = state in setOf("arming", "buffering", "closing", "disarming", "locking", "opening", "pending", "unlocking")

/** Whether the entity is "on" in the frontend's sense (`state_active.ts`), used for tile emphasis. */
fun HaEntity.isActive(): Boolean = when {
    domain in setOf(HaDomains.BUTTON, HaDomains.INPUT_BUTTON, "event", HaDomains.SCENE) -> state != HaEntity.STATE_UNAVAILABLE
    isUnavailable -> false
    state == "off" && domain != "alert" -> false
    domain == HaDomains.ALARM_CONTROL_PANEL -> state != "disarmed"
    domain == "alert" -> state != "idle"
    domain == HaDomains.COVER -> state != "closed"
    domain in setOf(HaDomains.DEVICE_TRACKER, HaDomains.PERSON) -> state != "not_home"
    domain == "lawn_mower" -> state in setOf("mowing", "error")
    // As upstream on Android: a lock is "active" when locked.
    domain == HaDomains.LOCK -> state == "locked"
    domain == HaDomains.MEDIA_PLAYER -> state != "standby"
    domain == HaDomains.VACUUM -> state !in setOf("idle", "docked", "paused")
    domain == "plant" -> state == "problem"
    domain == "group" -> state in setOf("on", "home", "open", "locked", "problem")
    domain == "timer" -> state == "active"
    domain == HaDomains.CAMERA -> state == "streaming"
    else -> true
}

/** The action a tap performs (upstream `EntityDisplay.onPressed`), or null when a tap should open details. */
fun HaEntity.tapAction(): HaAction? = when (domain) {
    HaDomains.LOCK -> HaAction(domain, if (state == "unlocked") "lock" else "unlock", entityId)
    in HaDomains.PRESS -> HaAction(domain, "press", entityId)
    HaDomains.FAN, HaDomains.INPUT_BOOLEAN, HaDomains.SCRIPT, HaDomains.SWITCH ->
        HaAction(domain, if (state == "on") "turn_off" else "turn_on", entityId)
    HaDomains.SCENE -> HaAction(domain, "turn_on", entityId)
    in HaDomains.TOGGLE -> HaAction(domain, "toggle", entityId)
    else -> null
}

private const val BRIGHTNESS_MAX = 255.0
private const val PERCENT = 100
private const val MAX_FAN_STEPS = 10
private const val RGB_SIZE = 3
