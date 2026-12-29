/*
 * Derived from Home Assistant Companion for Android (https://github.com/home-assistant/android),
 * commit 21168025248b0efc51e6bb4e285208a53f03ed46,
 * common/src/main/kotlin/io/homeassistant/companion/android/common/data/websocket/impl/entities/
 *   AreaRegistryResponse.kt, DeviceRegistryResponse.kt, EntityRegistryResponse.kt, GetConfigResponse.kt
 * Licensed under the Apache License, Version 2.0 (docs/licenses/HomeAssistant-Android-Apache-2.0.txt).
 * Modified by NexControl: merged into one file, renamed, dropped fields NexControl does not use (naming parts,
 * webhook-only config fields, location), added entity registry `name`/`original_name`.
 */
package com.nexcontrol.protocol.iot.homeassistant

import kotlinx.serialization.Serializable

/** `config/area_registry/list`. */
@Serializable
data class HaArea(
    val areaId: String,
    val name: String,
    /** Only sent by Home Assistant 2024.3 or later. */
    val floorId: String? = null,
)

/** `config/device_registry/list`. */
@Serializable
data class HaDevice(
    val id: String,
    val areaId: String? = null,
    val name: String? = null,
    val nameByUser: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
) {
    val displayName: String? get() = nameByUser ?: name
}

/** `config/entity_registry/list`. */
@Serializable
data class HaEntityRegistryEntry(
    val entityId: String,
    val areaId: String? = null,
    val deviceId: String? = null,
    /** `config` or `diagnostic` for entities that are not meant for everyday control. */
    val entityCategory: String? = null,
    val hiddenBy: String? = null,
    val disabledBy: String? = null,
    val name: String? = null,
    val originalName: String? = null,
)

/** `get_config`: what NexControl shows about the server. */
@Serializable
data class HaConfig(
    val locationName: String,
    val version: String,
    val timeZone: String? = null,
    val components: List<String> = emptyList(),
)
