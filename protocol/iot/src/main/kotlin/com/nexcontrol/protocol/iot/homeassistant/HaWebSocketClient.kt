/*
 * Behaviour derived from Home Assistant Companion for Android (https://github.com/home-assistant/android),
 * commit 21168025248b0efc51e6bb4e285208a53f03ed46,
 * common/src/main/kotlin/io/homeassistant/companion/android/common/data/websocket/
 *   WebSocketCore.kt, WebSocketState.kt, impl/WebSocketCoreImpl.kt, impl/WebSocketConstants.kt,
 *   impl/entities/SocketResponse.kt
 * Licensed under the Apache License, Version 2.0 (docs/licenses/HomeAssistant-Android-Apache-2.0.txt).
 * Modified by NexControl: rewritten as one client per hub (no ServerManager, no URL switching, no Assist or
 * template subscriptions). Kept from upstream: auth handshake right after open, auth_ok / auth_invalid
 * handling, id correlation of results and pongs, coalesced message arrays, supported_features on >= 2022.9,
 * the subscribe_entities stream (with get_states + state_changed on servers < 2022.4), resubscription after a
 * reconnect, capped reconnect backoff, area / device / entity registry update subscriptions. Added: heartbeat
 * ping with latency, typed NexException errors,
 * certificate pinning hook.
 */
package com.nexcontrol.protocol.iot.homeassistant

import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.logging.NexLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Where a Home Assistant server is and how to reach it. The caller enforces the cleartext policy. */
data class HaEndpoint(
    val host: String,
    val port: Int,
    val useTls: Boolean,
    /** Leaf certificate fingerprint the user trusted for this host:port (`WEB_TLS` known host). */
    val pinnedFingerprint: String? = null,
    val connectTimeout: Duration = 15.seconds,
) {
    val baseUrl: String get() = "${if (useTls) "https" else "http"}://${HostAddress.format(host, port)}"
    val webSocketUrl: String get() = "${if (useTls) "wss" else "ws"}://${HostAddress.format(host, port)}/api/websocket"
}

/** Connection lifecycle (upstream `WebSocketState`, plus reconnect progress and the failure). */
sealed interface HaConnectionState {
    data object Idle : HaConnectionState
    data object Connecting : HaConnectionState
    data object Authenticating : HaConnectionState
    data class Connected(val version: HaVersion?) : HaConnectionState
    data class Reconnecting(val attempt: Int, val error: NexException) : HaConnectionState
    data class Failed(val error: NexException) : HaConnectionState
    data object Closed : HaConnectionState
}

/**
 * One authenticated websocket to one Home Assistant server. [connect] returns once authenticated and the entity
 * stream is running; afterwards the client keeps the connection alive and reconnects on its own until [close].
 * A failure of the first connection (bad token, untrusted certificate, unreachable) is thrown, not retried.
 */
class HaWebSocketClient(
    private val endpoint: HaEndpoint,
    private val accessToken: suspend () -> String,
    private val scope: CoroutineScope,
    baseClient: OkHttpClient = OkHttpClient(),
    private val heartbeat: Duration = 30.seconds,
) {
    private val trust = PinningTrust(endpoint.pinnedFingerprint)
    private val http: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(endpoint.connectTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .let { if (endpoint.useTls) trust.applyTo(it) else it }
        .build()

    private val _state = MutableStateFlow<HaConnectionState>(HaConnectionState.Idle)
    val state: StateFlow<HaConnectionState> = _state.asStateFlow()

    private val _entities = MutableStateFlow<Map<String, HaEntity>>(emptyMap())

    /** Live entity states, keyed by entity id. */
    val entities: StateFlow<Map<String, HaEntity>> = _entities.asStateFlow()

    private val _latencyMillis = MutableStateFlow<Long?>(null)
    val latencyMillis: StateFlow<Long?> = _latencyMillis.asStateFlow()

    private val _registryChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits when areas, devices or the entity registry change on the server (upstream `*_registry_updated`). */
    val registryChanges: SharedFlow<Unit> = _registryChanges.asSharedFlow()

    /** The certificate the server presented when it was rejected; set with [ErrorKind.CERTIFICATE_UNTRUSTED]. */
    val presentedCertificate: PresentedCertificate? get() = trust.presented

    var version: HaVersion? = null
        private set

    private val ids = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonObject>>()
    private val connectMutex = Mutex()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var auth: CompletableDeferred<HaVersion?>? = null
    @Volatile private var entitySubscriptionId: Long? = null
    @Volatile private var legacyStateSubscriptionId: Long? = null
    private val registrySubscriptionIds = ConcurrentHashMap.newKeySet<Long>()

    /** The first event of a `subscribe_entities` subscription lists every entity and replaces the map. */
    @Volatile private var awaitingFirstEntityEvent = true
    @Volatile private var closed = false
    private var supervisor: Job? = null

    /** Connects, authenticates and starts the entity stream. Throws [NexException] on failure. */
    suspend fun connect() {
        closed = false
        openAndSubscribe(first = true)
        supervisor?.cancel()
        supervisor = scope.launch { superviseConnection() }
        // A first round trip right away, so the latency is known without waiting for the heartbeat.
        scope.launch { runCatching { ping() } }
    }

    /** Sends one command and returns its `result`. Throws [NexException] on errors and timeouts. */
    suspend fun request(message: JsonObject, timeout: Duration = REQUEST_TIMEOUT): JsonElement? {
        val ws = socket ?: throw NexException(ErrorKind.UNEXPECTED_DISCONNECT, "Not connected to Home Assistant", endpoint.host)
        val id = ids.getAndIncrement()
        val answer = CompletableDeferred<JsonObject>()
        pending[id] = answer
        try {
            val sent = ws.send(json.encodeToString(JsonObject.serializer(), JsonObject(message + ("id" to JsonPrimitive(id)))))
            if (!sent) throw NexException(ErrorKind.UNEXPECTED_DISCONNECT, "Message not sent", endpoint.host)
            val response = try {
                withTimeout(timeout) { answer.await() }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                throw NexException(ErrorKind.TIMEOUT, "No answer to ${message["type"]}", endpoint.host, e)
            }
            if (response["type"]?.jsonPrimitive?.contentOrNull == "pong") return null
            if (response["success"]?.jsonPrimitive?.contentOrNull == "false") throw errorOf(response["error"])
            return response["result"]
        } finally {
            pending.remove(id)
        }
    }

    suspend fun callService(action: HaAction) {
        request(action.toMessage())
    }

    suspend fun config(): HaConfig = json.decodeFromJsonElement(HaConfig.serializer(), requireResult(command("get_config")))

    suspend fun areas(): List<HaArea> =
        json.decodeFromJsonElement(ListSerializer(HaArea.serializer()), requireResult(command("config/area_registry/list")))

    suspend fun devices(): List<HaDevice> =
        json.decodeFromJsonElement(ListSerializer(HaDevice.serializer()), requireResult(command("config/device_registry/list")))

    suspend fun entityRegistry(): List<HaEntityRegistryEntry> =
        json.decodeFromJsonElement(ListSerializer(HaEntityRegistryEntry.serializer()), requireResult(command("config/entity_registry/list")))

    /** Round trip of a `ping` in milliseconds. */
    suspend fun ping(): Long {
        val started = System.nanoTime()
        request(JsonObject(command("ping")), PING_TIMEOUT)
        return ((System.nanoTime() - started) / NANOS_PER_MILLI).also { _latencyMillis.value = it }
    }

    /** Closes the connection for good. */
    fun close() {
        closed = true
        supervisor?.cancel()
        socket?.close(NORMAL_CLOSURE, null)
        socket = null
        failPending(NexException(ErrorKind.CANCELLED, "Closed"))
        _state.value = HaConnectionState.Closed
    }

    private suspend fun openAndSubscribe(first: Boolean) = connectMutex.withLock {
        _state.value = HaConnectionState.Connecting
        val authResult = CompletableDeferred<HaVersion?>()
        auth = authResult
        val token = accessToken()
        val ws = http.newWebSocket(Request.Builder().url(endpoint.webSocketUrl).build(), Listener())
        socket = ws
        // Like upstream, the token goes out right away; the server answers auth_required first anyway.
        ws.send(json.encodeToString(JsonObject.serializer(), JsonObject(mapOf("type" to JsonPrimitive("auth"), "access_token" to JsonPrimitive(token)))))
        _state.value = HaConnectionState.Authenticating
        val serverVersion = try {
            withTimeout(endpoint.connectTimeout + AUTH_GRACE) { authResult.await() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            ws.cancel()
            throw NexException(ErrorKind.TIMEOUT, "No answer from Home Assistant", endpoint.host, e)
        } catch (e: NexException) {
            ws.cancel()
            if (first) _state.value = HaConnectionState.Failed(e)
            throw e
        }
        version = serverVersion
        if (serverVersion?.isAtLeast(SUPPORTED_FEATURES_YEAR, SUPPORTED_FEATURES_MONTH) == true) {
            // Lets the server coalesce messages into arrays (handled in onMessage).
            ws.send(
                json.encodeToString(
                    JsonObject.serializer(),
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("supported_features"),
                            "id" to JsonPrimitive(ids.getAndIncrement()),
                            "features" to JsonObject(mapOf("coalesce_messages" to JsonPrimitive(1))),
                        ),
                    ),
                ),
            )
        }
        subscribeToEntities()
        subscribeToRegistryChanges()
        _state.value = HaConnectionState.Connected(serverVersion)
    }

    /** `subscribe_entities` replaces the whole entity map with its first event, which keeps reconnects simple. */
    private suspend fun subscribeToEntities() {
        if (version?.isAtLeast(SUBSCRIBE_ENTITIES_YEAR, SUBSCRIBE_ENTITIES_MONTH) != false) {
            val id = ids.getAndIncrement()
            awaitingFirstEntityEvent = true
            entitySubscriptionId = id
            legacyStateSubscriptionId = null
            sendTracked(id, command("subscribe_entities"))
        } else {
            val states = requireResult(command("get_states")) as? JsonArray ?: JsonArray(emptyList())
            _entities.value = states.mapNotNull { runCatching { HaEntity.fromState(it.jsonObject) }.getOrNull() }.associateBy { it.entityId }
            val id = ids.getAndIncrement()
            legacyStateSubscriptionId = id
            entitySubscriptionId = null
            sendTracked(id, command("subscribe_events") + ("event_type" to JsonPrimitive("state_changed")))
        }
    }

    /** Areas, devices and entity names can change while connected; the session reloads its directory then. */
    private suspend fun subscribeToRegistryChanges() {
        registrySubscriptionIds.clear()
        REGISTRY_EVENTS.forEach { event ->
            val id = ids.getAndIncrement()
            registrySubscriptionIds += id
            runCatching { sendTracked(id, command("subscribe_events") + ("event_type" to JsonPrimitive(event))) }
                .onFailure { registrySubscriptionIds -= id }
        }
    }

    private suspend fun sendTracked(id: Long, message: Map<String, JsonElement>) {
        val answer = CompletableDeferred<JsonObject>()
        pending[id] = answer
        try {
            socket?.send(json.encodeToString(JsonObject.serializer(), JsonObject(message + ("id" to JsonPrimitive(id)))))
            val response = withTimeout(REQUEST_TIMEOUT) { answer.await() }
            if (response["success"]?.jsonPrimitive?.contentOrNull == "false") throw errorOf(response["error"])
        } finally {
            pending.remove(id)
        }
    }

    /** Heartbeat while connected; on loss, reconnect with capped backoff and resubscribe (upstream behaviour). */
    private suspend fun superviseConnection() {
        var attempt = 0
        while (scope.isActive && !closed) {
            if (_state.value is HaConnectionState.Connected) {
                // Wake up on the heartbeat, or at once when the listener reports the connection lost.
                val lost = withTimeoutOrNull(heartbeat) { state.first { it !is HaConnectionState.Connected } }
                if (closed) return
                if (lost == null) try {
                    ping()
                    continue
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    NexLog.w(TAG) { "Heartbeat failed: ${e.javaClass.simpleName}" }
                    socket?.cancel()
                    _state.value = HaConnectionState.Reconnecting(0, ErrorClassifier.classify(e, endpoint.host))
                }
            }
            val lastError = (_state.value as? HaConnectionState.Reconnecting)?.error
                ?: NexException(ErrorKind.UNEXPECTED_DISCONNECT, host = endpoint.host)
            attempt++
            _state.value = HaConnectionState.Reconnecting(attempt, lastError)
            delay(backoff(attempt))
            if (closed) return
            try {
                openAndSubscribe(first = false)
                attempt = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: NexException) {
                if (e.kind == ErrorKind.AUTHENTICATION_FAILED || e.kind == ErrorKind.CERTIFICATE_UNTRUSTED) {
                    // Retrying cannot fix a revoked token or a changed certificate: stop and let the user act.
                    _state.value = HaConnectionState.Failed(e)
                    return
                }
                _state.value = HaConnectionState.Reconnecting(attempt, e)
            }
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket !== socket) return
            val element = runCatching { json.parseToJsonElement(text) }.getOrElse {
                NexLog.w(TAG) { "Unparseable message (${text.length} chars)" }
                return
            }
            // The server coalesces messages into one array once supported_features was sent.
            val messages = if (element is JsonArray) element.mapNotNull { it as? JsonObject } else listOfNotNull(element as? JsonObject)
            messages.forEach(::handle)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket !== socket) return
            val error = failureOf(t, response)
            NexLog.w(TAG) { "Connection failed: ${error.kind}" }
            auth?.completeExceptionally(error)
            onLost(error)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE, null)
            if (webSocket !== socket) return
            onLost(NexException(ErrorKind.UNEXPECTED_DISCONNECT, "Closed by server ($code)", endpoint.host))
        }
    }

    private fun handle(message: JsonObject) {
        when (message["type"]?.jsonPrimitive?.contentOrNull) {
            "auth_required" -> Unit
            "auth_ok" -> auth?.complete(message["ha_version"]?.jsonPrimitive?.contentOrNull?.let(HaVersion::fromString))
            "auth_invalid" -> auth?.completeExceptionally(
                NexException(ErrorKind.AUTHENTICATION_FAILED, "Access token rejected", endpoint.host),
            )
            "result", "pong" -> message["id"]?.jsonPrimitive?.longOrNull?.let { pending[it]?.complete(message) }
            "event" -> handleEvent(message)
            else -> Unit
        }
    }

    private fun handleEvent(message: JsonObject) {
        val id = message["id"]?.jsonPrimitive?.longOrNull
        val event = message["event"] as? JsonObject ?: return
        if (id != null && id in registrySubscriptionIds) {
            _registryChanges.tryEmit(Unit)
            return
        }
        when (id) {
            entitySubscriptionId -> {
                val compressed = runCatching { json.decodeFromJsonElement(HaCompressedEvent.serializer(), event) }.getOrNull() ?: return
                // After a (re)subscription the first event lists every entity: it replaces what was there before.
                val replace = awaitingFirstEntityEvent
                awaitingFirstEntityEvent = false
                _entities.update { current -> compressed.applyTo(if (replace) emptyMap() else current) }
            }
            legacyStateSubscriptionId -> {
                val data = event["data"] as? JsonObject ?: return
                val entityId = data["entity_id"]?.jsonPrimitive?.contentOrNull ?: return
                val newState = data["new_state"] as? JsonObject
                _entities.update { current ->
                    if (newState == null) current - entityId else current + (entityId to HaEntity.fromState(newState))
                }
            }
        }
    }

    private fun onLost(error: NexException) {
        socket = null
        auth?.completeExceptionally(error)
        failPending(error)
        if (!closed && _state.value is HaConnectionState.Connected) {
            _state.value = HaConnectionState.Reconnecting(0, error)
        }
    }

    private fun failPending(error: NexException) {
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
    }

    private fun failureOf(t: Throwable, response: Response?): NexException = when {
        response != null && response.code == HTTP_NOT_FOUND ->
            NexException(ErrorKind.UNSUPPORTED, "No Home Assistant websocket at this address (HTTP 404)", endpoint.host, t)
        response != null && (response.code == HTTP_UNAUTHORIZED || response.code == HTTP_FORBIDDEN) ->
            NexException(ErrorKind.AUTHENTICATION_FAILED, "HTTP ${response.code}", endpoint.host, t)
        trust.presented != null -> NexException(ErrorKind.CERTIFICATE_UNTRUSTED, "Certificate not trusted", endpoint.host, t)
        else -> ErrorClassifier.classify(t, endpoint.host)
    }

    private suspend fun requireResult(message: Map<String, JsonElement>): JsonElement =
        request(JsonObject(message)) ?: throw NexException(ErrorKind.PROTOCOL_ERROR, "Empty result for ${message["type"]}", endpoint.host)

    private fun command(type: String): Map<String, JsonElement> = mapOf("type" to JsonPrimitive(type))

    private fun errorOf(error: JsonElement?): NexException {
        val code = (error as? JsonObject)?.get("code")?.jsonPrimitive?.contentOrNull
        val detail = (error as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
        val kind = when (code) {
            "unauthorized" -> ErrorKind.PERMISSION_DENIED
            "not_found", "service_not_found" -> ErrorKind.NOT_FOUND
            "invalid_format", "service_validation_error" -> ErrorKind.INVALID_INPUT
            "unknown_command" -> ErrorKind.UNSUPPORTED
            else -> ErrorKind.PROTOCOL_ERROR
        }
        return NexException(kind, listOfNotNull(code, detail.takeIf { it.isNotBlank() }).joinToString(": "), endpoint.host)
    }

    private fun backoff(attempt: Int): Duration =
        (FIRST_RETRY * (1 shl (attempt - 1).coerceAtMost(MAX_SHIFT))).coerceAtMost(MAX_RETRY)

    private companion object {
        const val TAG = "HaWebSocket"
        const val NORMAL_CLOSURE = 1000
        const val HTTP_NOT_FOUND = 404
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val SUPPORTED_FEATURES_YEAR = 2022
        const val SUPPORTED_FEATURES_MONTH = 9
        const val SUBSCRIBE_ENTITIES_YEAR = 2022
        const val SUBSCRIBE_ENTITIES_MONTH = 4
        val REGISTRY_EVENTS = listOf("area_registry_updated", "device_registry_updated", "entity_registry_updated")
        const val NANOS_PER_MILLI = 1_000_000
        const val MAX_SHIFT = 6
        val REQUEST_TIMEOUT = 30.seconds
        val PING_TIMEOUT = 10.seconds
        val AUTH_GRACE = 5.seconds
        val FIRST_RETRY = 2.seconds
        val MAX_RETRY = 60.seconds

        @OptIn(ExperimentalSerializationApi::class)
        val json = Json {
            ignoreUnknownKeys = true
            namingStrategy = JsonNamingStrategy.SnakeCase
            explicitNulls = false
        }
    }
}
