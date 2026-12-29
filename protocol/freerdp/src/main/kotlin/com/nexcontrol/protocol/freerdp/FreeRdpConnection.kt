package com.nexcontrol.protocol.freerdp

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.Surface
import com.freerdp.freerdpcore.services.LibFreeRDP
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.protocol.rdp.RdpCertificate
import com.nexcontrol.protocol.rdp.RdpCertificates

/** Credentials returned from [FreeRdpEvents.onCredentialsNeeded]. */
class RdpCredentials(val username: String, val domain: String, val password: CharArray)

/** A pointer shape sent by the server; [bitmap] is drawn with its hotspot at the pointer position. */
class PointerShape(val bitmap: Bitmap, val hotX: Int, val hotY: Int)

/**
 * Events from one FreeRDP connection. They arrive on FreeRDP's threads; the two blocking callbacks
 * ([onCredentialsNeeded], [onCertificate]) may wait for the user, the rest must return quickly.
 */
interface FreeRdpEvents {
    fun onConnected(width: Int, height: Int)

    /** FreeRDP decoded a screen update (FreeRDP's thread; called often, must be cheap). */
    fun onScreenUpdate()

    /** The renderer drew a frame (uploaded the changes, drew the desktop), taking [drawNanos] (render thread). */
    fun onFrameDrawn(drawNanos: Long)

    fun onDesktopResized(width: Int, height: Int)

    /** Null cancels the connection. */
    fun onCredentialsNeeded(username: String, domain: String, gateway: Boolean): RdpCredentials?

    /** Returns [RdpCertificate.ACCEPT_FOR_SESSION] or [RdpCertificate.REJECT]. */
    fun onCertificate(certificate: RdpCertificate): Int

    fun onClipboard(text: String)

    fun onPointer(shape: PointerShape?, visible: Boolean)

    /** FreeRDP lost the connection and is about to retry ([attempt] starts at 0). */
    fun onReconnecting(attempt: Int)

    /** The session ended; [failed] with FreeRDP's [lastError] text, or a normal disconnect. */
    fun onClosed(failed: Boolean, lastError: String?)
}

/**
 * One FreeRDP client instance. FreeRDP runs the protocol on its own thread; [renderer] presents its
 * framebuffer on a TextureView with OpenGL ES (dirty rectangles only) and input is forwarded as RDP input
 * events. Call [release] after [onClosed][FreeRdpEvents.onClosed].
 */
class FreeRdpConnection(context: Context, private val events: FreeRdpEvents) : RdpEngine, LibFreeRDP.Listener {
    private val instance: Long = LibFreeRDP.newInstance(context.applicationContext, this)

    private val renderer: RdpRenderer

    @Volatile
    var desktopWidth = 0
        private set

    @Volatile
    var desktopHeight = 0
        private set

    @Volatile
    private var closed = false

    @Volatile
    private var stopReconnecting = false

    @Volatile
    private var reconnecting = false

    init {
        check(instance != 0L) { "FreeRDP instance could not be created" }
        renderer = RdpRenderer(instance) { events.onFrameDrawn(it) }
        NexRdpBridge.installHooks(instance) { attempt ->
            if (stopReconnecting || closed) {
                -1L
            } else {
                reconnecting = true
                events.onReconnecting(attempt)
                if (attempt == 0) FIRST_RETRY_DELAY_MS else RETRY_DELAY_MS
            }
        }
    }

    /** Applies [arguments] (see RdpArguments) and starts connecting in the background. */
    override fun start(arguments: List<String>): Boolean {
        if (!LibFreeRDP.parseArguments(instance, arguments.toTypedArray())) {
            NexLog.w(TAG) { "FreeRDP rejected the connection arguments" }
            return false
        }
        return LibFreeRDP.connect(instance)
    }

    override fun disconnect() {
        stopReconnecting = true
        LibFreeRDP.disconnect(instance)
    }

    /** Frees the native instance (waits for FreeRDP's thread to finish). */
    override fun release() {
        renderer.release()
        NexRdpBridge.forget(instance)
        LibFreeRDP.freeInstance(instance)
    }

    override fun attachSurface(surface: Surface) = renderer.attach(surface)

    override fun detachSurface(surface: Surface) = renderer.detach(surface)

    override fun setRenderingPaused(paused: Boolean) {
        renderer.paused = paused
    }

    override fun setViewTransform(transform: ViewTransform) = renderer.setTransform(transform)

    override fun setCursor(shape: PointerShape?) = renderer.setCursor(shape)

    override fun setCursorPosition(x: Float, y: Float) = renderer.setCursorPosition(x, y)

    fun lastError(): String? = LibFreeRDP.lastErrorString(instance)?.takeIf { it.isNotBlank() }

    override fun networkStats(): NetworkStats? = if (closed) null else NexRdpBridge.stats(instance)

    /** Asks the server to resize the desktop (Display Control channel); false if it cannot. */
    override fun requestDesktopSize(width: Int, height: Int): Boolean =
        !closed && LibFreeRDP.sendMonitorLayout(instance, width, height)

    override fun sendPointer(x: Int, y: Int, flags: Int) {
        if (!closed) LibFreeRDP.sendCursorEvent(instance, x, y, flags)
    }

    override fun sendKey(virtualKey: Int, down: Boolean) {
        if (!closed) LibFreeRDP.sendKeyEvent(instance, virtualKey, down)
    }

    /**
     * One UTF-16 code unit as a Unicode keyboard event (TS_UNICODE_KEYBOARD_EVENT carries 16 bits): characters
     * outside the BMP (emoji) are sent as their surrogate pair, one event pair per code unit.
     */
    override fun sendUnicode(codeUnit: Char) {
        if (closed) return
        LibFreeRDP.sendUnicodeKeyEvent(instance, codeUnit.code, true)
        LibFreeRDP.sendUnicodeKeyEvent(instance, codeUnit.code, false)
    }

    override fun sendClipboard(text: String) {
        if (!closed) LibFreeRDP.sendClipboardData(instance, text)
    }

    // --- LibFreeRDP.Listener (FreeRDP threads) ---

    override fun onPreConnect() = Unit

    override fun onSettingsChanged(width: Int, height: Int, bpp: Int) {
        desktopWidth = width
        desktopHeight = height
    }

    override fun onConnectionSuccess() {
        // The GDI exists from here on: allow copies, redraw everything.
        NexRdpBridge.nativeSetEnabled(instance, true)
        NexRdpBridge.nativeInstallCodecProbe(instance)
        reconnecting = false
        renderer.invalidateAll()
        events.onConnected(desktopWidth, desktopHeight)
    }

    /** FreeRDP's auto-reconnect does not repeat post-connect: the first screen update after it means "back". */
    private fun reconnected() {
        reconnecting = false
        NexLog.i(TAG) { "Auto-reconnect succeeded" }
        renderer.invalidateAll()
        events.onConnected(desktopWidth, desktopHeight)
    }

    override fun onConnectionFailure() = finish(failed = true)

    override fun onDisconnecting() {
        // FreeRDP frees the GDI right after this callback: stop (and wait for) any copy first.
        NexRdpBridge.nativeSetEnabled(instance, false)
    }

    override fun onDisconnected() = finish(failed = false)

    override fun onAuthenticate(username: StringBuilder, domain: StringBuilder, password: StringBuilder, gateway: Boolean): Boolean {
        val credentials = events.onCredentialsNeeded(username.toString(), domain.toString(), gateway) ?: return false
        username.setLength(0)
        username.append(credentials.username)
        domain.setLength(0)
        domain.append(credentials.domain)
        password.setLength(0)
        password.append(credentials.password)
        credentials.password.fill('\u0000')
        return true
    }

    override fun onVerifyCertificate(
        host: String,
        port: Long,
        commonName: String?,
        subject: String?,
        issuer: String?,
        fingerprint: String,
        flags: Long,
    ): Int = events.onCertificate(certificate(host, port, commonName, subject, issuer, fingerprint, flags))

    // NexControl never lets FreeRDP store certificates (it answers "accept for this session"), so FreeRDP's
    // own changed-certificate path should not trigger; if it does, apply the same pin check.
    override fun onVerifyChangedCertificate(
        host: String,
        port: Long,
        commonName: String?,
        subject: String?,
        issuer: String?,
        fingerprint: String,
        oldSubject: String?,
        oldIssuer: String?,
        oldFingerprint: String?,
        flags: Long,
    ): Int = events.onCertificate(certificate(host, port, commonName, subject, issuer, fingerprint, flags))

    override fun onGraphicsResize(width: Int, height: Int, bpp: Int) {
        desktopWidth = width
        desktopHeight = height
        renderer.invalidateAll()
        events.onDesktopResized(width, height)
    }

    override fun onGraphicsUpdate(x: Int, y: Int, width: Int, height: Int) {
        renderer.invalidate(x, y, width, height)
        events.onScreenUpdate()
        if (reconnecting) reconnected()
    }

    override fun onRemoteClipboardChanged(data: String?) {
        if (!data.isNullOrEmpty()) events.onClipboard(data)
    }

    override fun onPointerSet(pixels: IntArray, width: Int, height: Int, hotX: Int, hotY: Int) {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        events.onPointer(PointerShape(bitmap, hotX, hotY), visible = true)
    }

    override fun onPointerVisibility(visible: Boolean) = events.onPointer(null, visible)

    private fun finish(failed: Boolean) {
        if (closed) return
        closed = true
        events.onClosed(failed, if (failed) lastError() else null)
    }

    private fun certificate(
        host: String,
        port: Long,
        commonName: String?,
        subject: String?,
        issuer: String?,
        fingerprint: String,
        flags: Long,
    ) = RdpCertificate(
        host = host,
        port = port.toInt(),
        commonName = commonName.orEmpty(),
        subject = subject.orEmpty(),
        issuer = issuer.orEmpty(),
        fingerprint = RdpCertificates.normalizeFingerprint(fingerprint, flags),
        flags = flags,
    )

    companion object {
        private const val TAG = "FreeRdp"
        private const val FIRST_RETRY_DELAY_MS = 1_000L
        private const val RETRY_DELAY_MS = 3_000L

        /** FreeRDP's Android client needs Android 10 (API 29); the libraries are built for it. */
        const val MIN_SDK = 29

        /** Null when RDP sessions can run on this device; otherwise a technical reason. */
        fun unavailableReason(): String? = when {
            Build.VERSION.SDK_INT < MIN_SDK -> "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) is older than Android 10"
            LibFreeRDP.loadError() != null -> "native library failed to load: ${LibFreeRDP.loadError()?.message}"
            NexRdpBridge.loadError != null -> "render bridge failed to load: ${NexRdpBridge.loadError?.message}"
            else -> null
        }

        fun version(): String? = if (Build.VERSION.SDK_INT >= MIN_SDK) LibFreeRDP.version() else null
    }
}
