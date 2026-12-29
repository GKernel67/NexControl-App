package com.nexcontrol.protocol.iot.testing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A scripted Home Assistant websocket API on MockWebServer: auth, subscribe_entities (compressed events),
 * get_states / subscribe_events for old servers, call_service, ping and the registries.
 */
class FakeHomeAssistant(
    private val token: String = TOKEN,
    private val version: String = "2024.10.1",
    /** Messages are sent as one coalesced array when true (server >= 2022.9 after supported_features). */
    private val coalesce: Boolean = false,
) : AutoCloseable {
    val server = MockWebServer()
    val received = CopyOnWriteArrayList<JsonObject>()
    val serviceCalls = CopyOnWriteArrayList<JsonObject>()

    @Volatile var socket: WebSocket? = null
    @Volatile var entitySubscriptionId: Long? = null
    @Volatile var stateSubscriptionId: Long? = null
    val registrySubscriptionIds = CopyOnWriteArrayList<Long>()

    /** Area names returned by `config/area_registry/list`; change and [pushRegistryUpdate] to test live updates. */
    @Volatile var areaName: String = "Kitchen"

    /** Initial entities sent as the first `subscribe_entities` event (compressed form). */
    var entities: JsonObject = buildJsonObject {
        put(
            "light.kitchen",
            buildJsonObject {
                put("s", "on")
                put(
                    "a",
                    buildJsonObject {
                        put("friendly_name", "Kitchen")
                        put("brightness", 128)
                        put("supported_color_modes", JsonArray(listOf(JsonPrimitive("color_temp"), JsonPrimitive("hs"))))
                        put("color_mode", "color_temp")
                        put("color_temp_kelvin", 3000)
                        put("min_color_temp_kelvin", 2000)
                        put("max_color_temp_kelvin", 6500)
                    },
                )
                put("lc", 1_700_000_000.0)
            },
        )
        put("switch.fan", buildJsonObject { put("s", "off"); put("a", buildJsonObject { put("friendly_name", "Desk fan") }); put("lc", 1_700_000_000.0) })
    }

    fun start(connections: Int = 1): FakeHomeAssistant {
        repeat(connections) { server.enqueue(MockResponse.Builder().webSocketUpgrade(Listener()).build()) }
        server.start()
        return this
    }

    /** Pushes a `subscribe_entities` change event. */
    fun pushChange(entityId: String, state: String) {
        val id = entitySubscriptionId ?: return
        send(
            buildJsonObject {
                put("id", id)
                put("type", "event")
                put("event", buildJsonObject { put("c", buildJsonObject { put(entityId, buildJsonObject { put("+", buildJsonObject { put("s", state); put("lc", 1_700_000_100.0) }) }) }) })
            },
        )
    }

    /** Pushes a legacy `state_changed` event. */
    fun pushStateChanged(entityId: String, state: String) {
        val id = stateSubscriptionId ?: return
        send(
            buildJsonObject {
                put("id", id)
                put("type", "event")
                put(
                    "event",
                    buildJsonObject {
                        put("event_type", "state_changed")
                        put("data", buildJsonObject { put("entity_id", entityId); put("new_state", legacyState(entityId, state)) })
                    },
                )
            },
        )
    }

    /** Pushes an `area_registry_updated` event on every registry subscription. */
    fun pushRegistryUpdate() {
        registrySubscriptionIds.forEach { id ->
            send(buildJsonObject { put("id", id); put("type", "event"); put("event", buildJsonObject { put("event_type", "area_registry_updated") }) })
        }
    }

    fun dropConnection() {
        socket?.close(GOING_AWAY, null)
    }

    private fun send(message: JsonObject) {
        val text = if (coalesce) JsonArray(listOf(message)).toString() else message.toString()
        socket?.send(text)
    }

    private fun result(id: Long, result: kotlinx.serialization.json.JsonElement = JsonPrimitive(null as String?), success: Boolean = true) = send(
        buildJsonObject {
            put("id", id)
            put("type", "result")
            put("success", success)
            put("result", result)
            if (!success) put("error", buildJsonObject { put("code", "not_found"); put("message", "Entity not found") })
        },
    )

    private fun legacyState(entityId: String, state: String) = buildJsonObject {
        put("entity_id", entityId)
        put("state", state)
        put("attributes", buildJsonObject { put("friendly_name", entityId) })
        put("last_changed", "2024-01-01T10:00:00+00:00")
        put("last_updated", "2024-01-01T10:00:00+00:00")
    }

    private inner class Listener : WebSocketListener() {
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            webSocket.send("""{"type":"auth_required","ha_version":"$version"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
            received += message
            val id = message["id"]?.jsonPrimitive?.long
            when (message["type"]?.jsonPrimitive?.content) {
                "auth" -> if (message["access_token"]?.jsonPrimitive?.content == token) {
                    webSocket.send("""{"type":"auth_ok","ha_version":"$version"}""")
                } else {
                    webSocket.send("""{"type":"auth_invalid","message":"Invalid access token"}""")
                }
                "supported_features" -> result(id!!)
                "subscribe_entities" -> {
                    entitySubscriptionId = id
                    result(id!!)
                    send(buildJsonObject { put("id", id); put("type", "event"); put("event", buildJsonObject { put("a", entities) }) })
                }
                "get_states" -> result(id!!, JsonArray(listOf(legacyState("light.porch", "off"))))
                "subscribe_events" -> {
                    if (message["event_type"]?.jsonPrimitive?.content == "state_changed") stateSubscriptionId = id else registrySubscriptionIds += id!!
                    result(id!!)
                }
                "call_service" -> {
                    serviceCalls += message
                    val entityId = message["target"]?.jsonObject?.get("entity_id")?.jsonPrimitive?.content
                    result(id!!, success = entityId != "light.missing")
                }
                "ping" -> send(buildJsonObject { put("id", id); put("type", "pong") })
                "get_config" -> result(id!!, buildJsonObject { put("location_name", "Test home"); put("version", version); put("time_zone", "UTC") })
                "config/area_registry/list" -> result(id!!, JsonArray(listOf(buildJsonObject { put("area_id", "kitchen"); put("name", areaName) })))
                "config/device_registry/list" -> result(id!!, JsonArray(emptyList()))
                "config/entity_registry/list" -> result(
                    id!!,
                    JsonArray(listOf(buildJsonObject { put("entity_id", "light.kitchen"); put("area_id", "kitchen") })),
                )
            }
        }
    }

    override fun close() {
        socket?.close(GOING_AWAY, null)
        server.close()
    }

    companion object {
        const val TOKEN = "test-token"
        const val GOING_AWAY = 1001
    }
}
