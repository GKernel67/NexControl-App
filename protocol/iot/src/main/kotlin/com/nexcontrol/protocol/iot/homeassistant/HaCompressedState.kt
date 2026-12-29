/*
 * Derived from Home Assistant Companion for Android (https://github.com/home-assistant/android),
 * commit 21168025248b0efc51e6bb4e285208a53f03ed46,
 * common/src/main/kotlin/io/homeassistant/companion/android/common/data/websocket/impl/entities/CompressedEntity.kt
 * and Entity.applyCompressedStateDiff in .../common/data/integration/Entity.kt
 * (itself based on home-assistant-js-websocket `entities.ts` processEvent).
 * Licensed under the Apache License, Version 2.0 (docs/licenses/HomeAssistant-Android-Apache-2.0.txt).
 * Modified by NexControl: attributes as JsonObject, Instant timestamps, the whole event applied to a map in one
 * function ([applyTo]).
 */
package com.nexcontrol.protocol.iot.homeassistant

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonObject

/**
 * One event of a `subscribe_entities` subscription. One event can carry added, changed and removed entities,
 * keyed by entity id. The first event adds every entity.
 */
@Serializable
data class HaCompressedEvent(
    @JsonNames("a") val added: Map<String, HaCompressedState>? = null,
    @JsonNames("c") val changed: Map<String, HaCompressedDiff>? = null,
    @JsonNames("r") val removed: List<String>? = null,
) {
    /** The entity map after this event. Changes for entities that are not known yet are ignored. */
    fun applyTo(entities: Map<String, HaEntity>): Map<String, HaEntity> {
        if (added.isNullOrEmpty() && changed.isNullOrEmpty() && removed.isNullOrEmpty()) return entities
        val next = entities.toMutableMap()
        added?.forEach { (id, state) -> state.toEntity(id)?.let { next[id] = it } }
        changed?.forEach { (id, diff) -> next[id]?.let { next[id] = it.apply(diff) } }
        removed?.forEach { next.remove(it) }
        return next
    }
}

/** Only the changed parts of an entity: [plus] sets them, [minus] removes attributes. */
@Serializable
data class HaCompressedDiff(
    @JsonNames("+") val plus: HaCompressedState? = null,
    @JsonNames("-") val minus: HaCompressedRemoved? = null,
)

@Serializable
data class HaCompressedState(
    @JsonNames("s") val state: JsonElement? = null,
    @JsonNames("a") val attributes: JsonObject? = null,
    @JsonNames("lc") val lastChanged: Double? = null,
    @JsonNames("lu") val lastUpdated: Double? = null,
) {
    /** A new entity; null when the server sent an incomplete one. */
    fun toEntity(entityId: String): HaEntity? {
        val changed = lastChanged ?: return null
        return HaEntity(
            entityId = entityId,
            state = HaEntity.stateOf(state),
            attributes = attributes ?: JsonObject(emptyMap()),
            lastChanged = HaEntity.epochSeconds(changed),
            // The subscription omits lastUpdated when it equals lastChanged.
            lastUpdated = HaEntity.epochSeconds(lastUpdated ?: changed),
        )
    }
}

@Serializable
data class HaCompressedRemoved(@JsonNames("a") val attributes: List<String>? = null)

/** Applies a [HaCompressedDiff] (upstream `Entity.applyCompressedStateDiff`). */
fun HaEntity.apply(diff: HaCompressedDiff): HaEntity {
    val plus = diff.plus
    val minus = diff.minus
    val newLastChanged = plus?.lastChanged?.let(HaEntity::epochSeconds) ?: lastChanged
    val newLastUpdated = when {
        plus?.lastChanged != null -> newLastChanged
        plus?.lastUpdated != null -> HaEntity.epochSeconds(plus.lastUpdated)
        else -> lastUpdated
    }
    val hasAttributeChanges = !plus?.attributes.isNullOrEmpty() || !minus?.attributes.isNullOrEmpty()
    val newAttributes = if (hasAttributeChanges) {
        JsonObject(
            buildMap {
                putAll(attributes)
                plus?.attributes?.let { putAll(it) }
                minus?.attributes?.forEach { remove(it) }
            },
        )
    } else {
        attributes
    }
    return copy(
        state = plus?.state?.let(HaEntity::stateOf) ?: state,
        attributes = newAttributes,
        lastChanged = newLastChanged,
        lastUpdated = newLastUpdated,
    )
}
