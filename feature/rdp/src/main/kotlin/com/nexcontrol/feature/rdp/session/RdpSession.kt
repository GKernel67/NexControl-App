package com.nexcontrol.feature.rdp.session

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.Surface
import androidx.core.content.ContextCompat
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.NetworkProbe
import com.nexcontrol.core.domain.ProbeResult
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.core.model.RdpResolution
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.protocol.freerdp.FreeRdpEvents
import com.nexcontrol.protocol.freerdp.PointerShape
import com.nexcontrol.protocol.freerdp.RdpCredentials
import com.nexcontrol.protocol.freerdp.RdpEngine
import com.nexcontrol.protocol.freerdp.ViewTransform
import com.nexcontrol.protocol.rdp.DesktopSize
import com.nexcontrol.protocol.rdp.RdpArguments
import com.nexcontrol.protocol.rdp.RdpCertificate
import com.nexcontrol.protocol.rdp.RdpErrors
import com.nexcontrol.protocol.rdp.RdpSessionOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant

/** Zoom/pan and cursor of the session view, kept by the session so rotation and re-entering restore them. */
data class RdpViewState(
    val zoom: Float = 1f,
    /** Desktop point (0..1) at the centre of the view. */
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val cursorX: Float = -1f,
    val cursorY: Float = -1f,
)

/**
 * One remote desktop session. FreeRDP does the protocol work on its own thread; this class turns its
 * callbacks into observable state, enforces NexControl's certificate pins and supplies credentials
 * (from the vault, or by asking the user) only when FreeRDP needs them. It outlives the screen: views
 * attach their surface while visible, and rotation never reconnects.
 */
class RdpSession internal constructor(
    val id: SessionId,
    val connection: Connection,
    private val config: RdpConfig,
    val options: RdpSessionOptions,
    private val context: Context,
    private val scope: CoroutineScope,
    private val credentials: CredentialService,
    private val knownHosts: KnownHostRepository,
    private val probe: NetworkProbe,
    private val clock: Clock,
    private val engines: RdpEngineFactory,
    private val onStateChanged: (RdpSession) -> Unit,
    private val onInputModeChanged: (RdpSession, RdpInputMode) -> Unit,
) : FreeRdpEvents {
    val prompts = RdpPromptBroker()

    private val _state = MutableStateFlow(SessionState.CONNECTING)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _error = MutableStateFlow<NexException?>(null)
    val error: StateFlow<NexException?> = _error.asStateFlow()

    private val _reconnectAttempt = MutableStateFlow(0)
    val reconnectAttempt: StateFlow<Int> = _reconnectAttempt.asStateFlow()

    private val _endReason = MutableStateFlow<String?>(null)

    /** Why the server ended the session (logoff, administrator, time limit), when it said so. */
    val endReason: StateFlow<String?> = _endReason.asStateFlow()

    private val _desktop = MutableStateFlow<DesktopSize?>(null)
    val desktop: StateFlow<DesktopSize?> = _desktop.asStateFlow()

    private val _pointer = MutableStateFlow<PointerShape?>(null)
    val pointer: StateFlow<PointerShape?> = _pointer.asStateFlow()

    private val _pointerVisible = MutableStateFlow(true)
    val pointerVisible: StateFlow<Boolean> = _pointerVisible.asStateFlow()

    private val _inputMode = MutableStateFlow(config.defaultInputMode)
    val inputMode: StateFlow<RdpInputMode> = _inputMode.asStateFlow()

    private val _clipboardSync = MutableStateFlow(config.clipboard)
    val clipboardSync: StateFlow<Boolean> = _clipboardSync.asStateFlow()

    private val _remoteCopied = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The remote side copied text that is now on this phone's clipboard (for a short notice). */
    val remoteCopied: SharedFlow<Unit> = _remoteCopied.asSharedFlow()

    private val statsCollector = RdpStatsCollector()
    private val _stats = MutableStateFlow(RdpStats())
    val stats: StateFlow<RdpStats> = _stats.asStateFlow()
    private var statsJob: Job? = null
    private val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    val title: String get() = connection.name
    val startedAt: Instant = clock.instant()
    val cursorSpeed: Float get() = config.cursorSpeed
    val naturalScrolling: Boolean get() = config.naturalScrolling
    val orientation get() = config.orientation
    val fitsDevice: Boolean get() = config.resolution == RdpResolution.FitDevice

    /** Survives view recreation (rotation, leaving and returning to the screen). */
    @Volatile
    var viewState = RdpViewState()

    @Volatile
    private var engine: RdpEngine? = null

    @Volatile
    private var closingByUser = false

    @Volatile
    private var certificateRejected = false

    @Volatile
    private var savedPasswordOffered = false

    @Volatile
    private var lastRemoteClip: String? = null

    @Volatile
    private var surface: Surface? = null

    @Volatile
    private var viewTransform = ViewTransform()

    @Volatile
    private var renderingPaused = false

    @Volatile
    private var localCursor: PointerShape? = null

    @Volatile
    private var localCursorX = 0f

    @Volatile
    private var localCursorY = 0f

    /** When the last desktop resize was requested (clock millis), to recognise servers that drop the connection. */
    @Volatile
    private var resizeRequestedAt = 0L

    /** The server dropped the connection when asked to resize: keep its size and scale from now on. */
    @Volatile
    private var resizeBreaksConnection = false

    @Volatile
    private var codecInUse: String? = null

    private var windowWidth = 0
    private var windowHeight = 0
    val deviceWidthPx: Int get() = windowWidth
    val deviceHeightPx: Int get() = windowHeight
    private var connectJob: Job? = null
    private var resizeJob: Job? = null

    val info: SessionInfo
        get() = SessionInfo(id, connection.id, ConnectionKind.RDP, title, _state.value, startedAt, null, _error.value?.kind?.name)

    /** Connects (or reconnects) for a window of [widthPx]×[heightPx] pixels. */
    @Synchronized
    fun start(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            windowWidth = widthPx
            windowHeight = heightPx
        }
        // Already connecting or connected: nothing to do (e.g. the screen was recreated).
        if (connectJob?.isActive == true || engine != null) return
        closingByUser = false
        certificateRejected = false
        savedPasswordOffered = false
        _error.value = null
        _endReason.value = null
        setState(SessionState.CONNECTING)
        connectJob = scope.launch { connect() }
    }

    fun reconnect() = start(windowWidth, windowHeight)

    /** Ends the session at the user's request. */
    fun disconnect() {
        closingByUser = true
        prompts.cancel()
        val current = engine
        if (current == null) {
            setState(SessionState.DISCONNECTED)
        } else {
            scope.launch { current.disconnect() }
        }
    }

    private suspend fun connect() {
        engines.unavailableReason()?.let { reason ->
            fail(NexException(ErrorKind.UNSUPPORTED, reason, config.host))
            return
        }
        // A plain TCP check first: FreeRDP reports every network problem as "The connection failed.",
        // while the probe tells refused, unreachable, timeout and no-network apart.
        when (val result = probe.probe(config.host.trim(), config.port, config.connectTimeoutSeconds * MILLIS)) {
            is ProbeResult.Unreachable -> {
                fail(result.error)
                return
            }
            is ProbeResult.Reachable -> Unit
        }
        if (closingByUser) return
        val size = RdpArguments.desktopSize(config.resolution, windowWidth, windowHeight)
        _desktop.value = size
        NexLog.i(TAG) { "Connecting to ${config.host}:${config.port} at ${size.width}x${size.height}" }
        val connection = try {
            engines.create(context, this)
        } catch (e: Throwable) {
            fail(NexException(ErrorKind.UNSUPPORTED, e.message ?: "FreeRDP unavailable", config.host, e))
            return
        }
        engine = connection
        connection.setViewTransform(viewTransform)
        connection.setRenderingPaused(renderingPaused)
        connection.setCursor(localCursor)
        connection.setCursorPosition(localCursorX, localCursorY)
        surface?.let { connection.attachSurface(it) }
        if (!connection.start(RdpArguments.build(config, size, options))) {
            engine = null
            connection.release()
            fail(NexException(ErrorKind.INVALID_INPUT, "FreeRDP rejected the connection settings", config.host))
        }
    }

    // --- Rendering (UI thread) ---

    /** The session view's surface was created (UI thread). */
    fun attachSurface(target: Surface) {
        surface = target
        engine?.attachSurface(target)
    }

    /** The view's surface is being destroyed (UI thread): returns once nothing draws into it any more. */
    fun detachSurface(target: Surface) {
        if (surface === target) surface = null
        engine?.detachSurface(target)
    }

    /** No drawing while the view is not visible (app in the background, another screen on top). */
    fun setRenderingPaused(paused: Boolean) {
        renderingPaused = paused
        engine?.setRenderingPaused(paused)
    }

    /** The view's zoom and pan (UI thread); drawn by the engine's renderer on the GPU. */
    fun setViewTransform(transform: ViewTransform) {
        viewTransform = transform
        engine?.setViewTransform(transform)
    }

    /** The local pointer image (UI thread); null hides it. */
    fun setLocalCursor(shape: PointerShape?) {
        localCursor = shape
        engine?.setCursor(shape)
    }

    /** The local pointer position in desktop pixels (UI thread), shown on the next display frame. */
    fun setLocalCursorPosition(x: Float, y: Float) {
        localCursorX = x
        localCursorY = y
        engine?.setCursorPosition(x, y)
    }

    /**
     * The window changed size (rotation, split screen, fold). With "fit device" the server is asked —
     * after the size settles — to resize its desktop through the Display Control channel; if it cannot, the
     * desktop keeps its size and the view scales it.
     */
    fun onWindowResized(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        windowWidth = widthPx
        windowHeight = heightPx
        if (!fitsDevice || resizeBreaksConnection) return
        resizeJob?.cancel()
        resizeJob = scope.launch {
            delay(RESIZE_DEBOUNCE_MS)
            val target = RdpArguments.desktopSize(config.resolution, widthPx, heightPx)
            val current = _desktop.value
            val e = engine ?: return@launch
            if (_state.value != SessionState.CONNECTED || current == target) return@launch
            val accepted = e.requestDesktopSize(target.width, target.height)
            if (accepted) resizeRequestedAt = clock.millis()
            NexLog.i(TAG) { "Desktop resize to ${target.width}x${target.height}: ${if (accepted) "requested" else "not supported, scaling instead"}" }
        }
    }

    // --- Input (UI thread) ---

    fun sendPointer(x: Int, y: Int, flags: Int) {
        statsCollector.onInput()
        engine?.sendPointer(x, y, flags)
    }

    fun sendKey(virtualKey: Int, down: Boolean) {
        statsCollector.onInput()
        engine?.sendKey(virtualKey, down)
    }

    fun sendUnicode(codeUnit: Char) {
        statsCollector.onInput()
        engine?.sendUnicode(codeUnit)
    }

    fun setInputMode(mode: RdpInputMode) {
        if (_inputMode.value == mode) return
        _inputMode.value = mode
        onInputModeChanged(this, mode)
    }

    fun setClipboardSync(enabled: Boolean) {
        _clipboardSync.value = enabled
    }

    /** Sends the local clipboard to the server (skipped when it is what the server just sent us). */
    fun sendClipboard(text: String) {
        if (!_clipboardSync.value || text.isEmpty() || text == lastRemoteClip) return
        engine?.sendClipboard(text)
    }

    // --- FreeRdpEvents (FreeRDP threads) ---

    override fun onConnected(width: Int, height: Int) {
        if (width > 0 && height > 0) _desktop.value = DesktopSize(width, height)
        _reconnectAttempt.value = 0
        setState(SessionState.CONNECTED)
        startStats()
        // The window may have rotated while connecting.
        if (fitsDevice) onWindowResized(windowWidth, windowHeight)
    }

    override fun onScreenUpdate() {
        statsCollector.onUpdate()
    }

    override fun onFrameDrawn(drawNanos: Long) {
        statsCollector.onFrameDrawn(drawNanos)
    }

    override fun onDesktopResized(width: Int, height: Int) {
        _desktop.value = DesktopSize(width, height)
    }

    override fun onReconnecting(attempt: Int) {
        if (attempt == 0 && resizeRequestedAt != 0L && clock.millis() - resizeRequestedAt < RESIZE_FAILURE_WINDOW_MS) {
            // Some servers (xrdp 0.9 with FreeRDP 3) break the connection while resizing; the reconnect already
            // applies the new size, but later rotations only scale so they never interrupt the session again.
            resizeBreaksConnection = true
            NexLog.w(TAG) { "The server dropped the connection while resizing the desktop; scaling instead from now on" }
        }
        _reconnectAttempt.value = attempt + 1
        setState(SessionState.RECONNECTING)
        NexLog.i(TAG) { "Connection lost, auto-reconnect attempt ${attempt + 1}" }
    }

    override fun onCredentialsNeeded(username: String, domain: String, gateway: Boolean): RdpCredentials? = runBlocking {
        val user = username.ifBlank { config.username }
        val dom = domain.ifBlank { config.domain }
        val credentialId = config.credentialId
        if (!gateway && credentialId != null && !savedPasswordOffered && user.isNotBlank()) {
            savedPasswordOffered = true
            val secret = credentials.secret(credentialId)
            if (secret != null) {
                val chars = secret.useChars { it.copyOf() }
                secret.wipe()
                return@runBlocking RdpCredentials(user, dom, chars)
            }
        }
        setState(SessionState.AUTHENTICATING)
        val target = if (user.isBlank()) config.host else "$user@${config.host}"
        val answer = prompts.askCredentials(target, user, dom, gateway) ?: return@runBlocking null
        RdpCredentials(answer.username, answer.domain, answer.password)
    }

    override fun onCertificate(certificate: RdpCertificate): Int = runBlocking {
        val host = certificate.host.ifBlank { config.host }
        val port = if (certificate.port > 0) certificate.port else config.port
        val pinned = knownHosts.find(host, port, KnownHostKind.RDP_TLS)
        if (pinned != null && pinned.fingerprint == certificate.fingerprint) {
            return@runBlocking RdpCertificate.ACCEPT_FOR_SESSION
        }
        val trusted = prompts.confirmCertificate(certificate.copy(host = host, port = port), pinned?.fingerprint)
        if (!trusted) {
            certificateRejected = true
            return@runBlocking RdpCertificate.REJECT
        }
        knownHosts.save(KnownHost(host, port, KnownHostKind.RDP_TLS, "x509", certificate.fingerprint, clock.instant()))
        RdpCertificate.ACCEPT_FOR_SESSION
    }

    override fun onClipboard(text: String) {
        if (!_clipboardSync.value) return
        lastRemoteClip = text
        ContextCompat.getMainExecutor(context).execute {
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@execute
            clipboard.setPrimaryClip(ClipData.newPlainText("Remote desktop", text))
            _remoteCopied.tryEmit(Unit)
        }
    }

    override fun onPointer(shape: PointerShape?, visible: Boolean) {
        if (shape != null) _pointer.value = shape
        _pointerVisible.value = visible
    }

    override fun onClosed(failed: Boolean, lastError: String?) {
        val finished = engine
        engine = null
        prompts.cancel()
        statsJob?.cancel()
        when {
            closingByUser -> setState(SessionState.DISCONNECTED)
            // Logged off, ended by an administrator or another connection, time limit: over, not failed.
            failed && RdpErrors.isServerEndedSession(lastError) -> {
                _endReason.value = lastError
                setState(SessionState.DISCONNECTED)
            }
            failed -> fail(RdpErrors.classify(lastError, config.host, certificateRejected))
            else -> setState(SessionState.DISCONNECTED)
        }
        // Freeing joins FreeRDP's thread, so never do it on that thread (this callback runs there).
        if (finished != null) scope.launch { finished.release() }
    }

    private fun startStats() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (true) {
                delay(STATS_INTERVAL_MS)
                val size = _desktop.value
                val network = engine?.networkStats()
                network?.codecLabel?.takeIf { it != codecInUse }?.let { codec ->
                    codecInUse = codec
                    NexLog.i(TAG) { "Codec in use: $codec" }
                }
                val stats = statsCollector.tick(size?.width ?: 0, size?.height ?: 0, network?.averageRttMs, codecInUse)
                _stats.value = stats
                if (debuggable) {
                    NexLog.i(STATS_TAG) {
                        "fps=${stats.updatesPerSecond} inputLatencyP50=${stats.inputLatencyMs} p90=${stats.inputLatencyP90Ms} " +
                            "displayed=${stats.fps} inputToDisplay=${stats.inputToDisplayMs} drawMs=${stats.drawMs?.let { "%.1f".format(it) }} " +
                            "rxKbps=${stats.rxKbps} txKbps=${stats.txKbps} rtt=${stats.rttMs} codec=${stats.codec} " +
                            "size=${stats.width}x${stats.height}"
                    }
                }
            }
        }
    }

    private fun fail(error: NexException) {
        NexLog.w(TAG) { "RDP session to ${config.host}:${config.port} failed: ${error.kind} (${error.technicalDetail})" }
        _error.value = error
        setState(SessionState.FAILED)
    }

    private fun setState(state: SessionState) {
        _state.value = state
        onStateChanged(this)
    }

    private companion object {
        const val TAG = "RdpSession"
        const val STATS_TAG = "RdpStats"
        const val STATS_INTERVAL_MS = 1_000L
        const val RESIZE_DEBOUNCE_MS = 300L
        const val RESIZE_FAILURE_WINDOW_MS = 3_000L
        const val MILLIS = 1_000
    }
}
