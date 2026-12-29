/*
 * Derived from Home Assistant Companion for Android (https://github.com/home-assistant/android),
 * commit 21168025248b0efc51e6bb4e285208a53f03ed46, the performAction() mappings of
 * app/src/main/kotlin/io/homeassistant/companion/android/controls/
 *   LightControl.kt, ClimateControl.kt, CoverControl.kt, FanControl.kt, LockControl.kt, MediaPlayerControl.kt,
 *   VacuumControl.kt, DefaultSwitchControl.kt, DefaultButtonControl.kt
 * Licensed under the Apache License, Version 2.0 (docs/licenses/HomeAssistant-Android-Apache-2.0.txt).
 * Modified by NexControl: the Android ControlAction plumbing is replaced by plain factory functions that
 * build `call_service` requests; colour, colour temperature, HVAC-mode and media transport actions added.
 */
package com.nexcontrol.protocol.iot.homeassistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

/** One `call_service` request: `domain.service` on [entityId] with optional [data]. */
data class HaAction(
    val domain: String,
    val service: String,
    val entityId: String,
    val data: Map<String, JsonElement> = emptyMap(),
) {
    /** The websocket message, without its id. */
    fun toMessage(): JsonObject = JsonObject(
        mapOf(
            "type" to JsonPrimitive("call_service"),
            "domain" to JsonPrimitive(domain),
            "service" to JsonPrimitive(service),
            "target" to JsonObject(mapOf("entity_id" to JsonPrimitive(entityId))),
            "service_data" to JsonObject(data),
        ),
    )

    override fun toString() = "$domain.$service($entityId)"
}

/** Builders for the actions NexControl's controls perform. */
object HaActions {
    fun turnOn(entity: HaEntity) = HaAction(entity.domain, "turn_on", entity.entityId)

    fun turnOff(entity: HaEntity) = HaAction(entity.domain, "turn_off", entity.entityId)

    fun setOn(entity: HaEntity, on: Boolean) = if (on) turnOn(entity) else turnOff(entity)

    /** Light brightness from percent (0–100) to Home Assistant's 0–255, as upstream LightControl. */
    fun lightBrightness(entity: HaEntity, percent: Float) = HaAction(
        HaDomains.LIGHT,
        "turn_on",
        entity.entityId,
        mapOf("brightness" to JsonPrimitive((percent.coerceIn(0f, PERCENT) / PERCENT * BRIGHTNESS_MAX).roundToInt())),
    )

    fun lightColorTemperature(entity: HaEntity, value: Float, isKelvin: Boolean) = HaAction(
        HaDomains.LIGHT,
        "turn_on",
        entity.entityId,
        mapOf((if (isKelvin) "color_temp_kelvin" else "color_temp") to JsonPrimitive(value.roundToInt())),
    )

    fun lightRgb(entity: HaEntity, red: Int, green: Int, blue: Int) = HaAction(
        HaDomains.LIGHT,
        "turn_on",
        entity.entityId,
        mapOf("rgb_color" to JsonArray(listOf(JsonPrimitive(red), JsonPrimitive(green), JsonPrimitive(blue)))),
    )

    fun fanPercentage(entity: HaEntity, percent: Float) =
        HaAction(HaDomains.FAN, "set_percentage", entity.entityId, mapOf("percentage" to JsonPrimitive(percent.roundToInt())))

    fun coverOpen(entity: HaEntity) = HaAction(HaDomains.COVER, "open_cover", entity.entityId)

    fun coverClose(entity: HaEntity) = HaAction(HaDomains.COVER, "close_cover", entity.entityId)

    fun coverStop(entity: HaEntity) = HaAction(HaDomains.COVER, "stop_cover", entity.entityId)

    fun coverPosition(entity: HaEntity, position: Float) =
        HaAction(HaDomains.COVER, "set_cover_position", entity.entityId, mapOf("position" to JsonPrimitive(position.roundToInt())))

    fun climateTemperature(entity: HaEntity, temperature: Float) =
        HaAction(HaDomains.CLIMATE, "set_temperature", entity.entityId, mapOf("temperature" to JsonPrimitive(temperature)))

    fun climateHvacMode(entity: HaEntity, mode: String) =
        HaAction(HaDomains.CLIMATE, "set_hvac_mode", entity.entityId, mapOf("hvac_mode" to JsonPrimitive(mode)))

    fun lock(entity: HaEntity, locked: Boolean) = HaAction(HaDomains.LOCK, if (locked) "lock" else "unlock", entity.entityId)

    fun mediaPlayPause(entity: HaEntity) = HaAction(HaDomains.MEDIA_PLAYER, "media_play_pause", entity.entityId)

    fun mediaNext(entity: HaEntity) = HaAction(HaDomains.MEDIA_PLAYER, "media_next_track", entity.entityId)

    fun mediaPrevious(entity: HaEntity) = HaAction(HaDomains.MEDIA_PLAYER, "media_previous_track", entity.entityId)

    fun mediaStop(entity: HaEntity) = HaAction(HaDomains.MEDIA_PLAYER, "media_stop", entity.entityId)

    /** Volume from percent, rounded to two decimals as upstream MediaPlayerControl. */
    fun mediaVolume(entity: HaEntity, percent: Float) = HaAction(
        HaDomains.MEDIA_PLAYER,
        "volume_set",
        entity.entityId,
        mapOf("volume_level" to JsonPrimitive(BigDecimal((percent / PERCENT).toDouble()).setScale(2, RoundingMode.HALF_UP))),
    )

    fun mediaMute(entity: HaEntity, muted: Boolean) =
        HaAction(HaDomains.MEDIA_PLAYER, "volume_mute", entity.entityId, mapOf("is_volume_muted" to JsonPrimitive(muted)))

    /** Vacuums without turn_on support use start / return_to_base, as upstream VacuumControl. */
    fun vacuum(entity: HaEntity, run: Boolean): HaAction {
        val service = if (entity.supportsFeature(HaFeatures.VACUUM_TURN_ON)) {
            if (run) "turn_on" else "turn_off"
        } else if (run) {
            "start"
        } else {
            "return_to_base"
        }
        return HaAction(HaDomains.VACUUM, service, entity.entityId)
    }

    fun setNumber(entity: HaEntity, value: Float) =
        HaAction(entity.domain, "set_value", entity.entityId, mapOf("value" to JsonPrimitive(value)))

    private const val PERCENT = 100f
    private const val BRIGHTNESS_MAX = 255f
}
