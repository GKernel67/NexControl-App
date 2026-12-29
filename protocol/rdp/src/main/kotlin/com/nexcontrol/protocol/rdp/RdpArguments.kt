package com.nexcontrol.protocol.rdp

import com.nexcontrol.core.model.RdpAudioMode
import com.nexcontrol.core.model.RdpCodec
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.RdpResolution
import com.nexcontrol.core.model.RdpSecurity

/** Desktop size in pixels sent to the server. */
data class DesktopSize(val width: Int, val height: Int)

/** Per-session choices that are not part of the saved connection. */
data class RdpSessionOptions(
    /** The device has a hardware H.264 decoder (MediaCodec), so RDP GFX AVC420 is cheap to decode. */
    val hardwareH264: Boolean = false,
    /** Fewer colours and no visual effects for slow links. */
    val lowBandwidth: Boolean = false,
)

/**
 * Translates an [RdpConfig] into FreeRDP command-line arguments (the engine's configuration API).
 *
 * The password is deliberately not part of the arguments: FreeRDP asks for it through its
 * authentication callback, so it is fetched from the vault (or prompted for) only when needed and never
 * sits in an argument array. Certificate checking is never disabled; untrusted certificates go to the
 * verification callback, which applies NexControl's own pins.
 */
object RdpArguments {
    /** Short side we request for "fit device": sharp on phones without a huge framebuffer. */
    private const val FIT_MAX_SHORT_SIDE = 1080
    private const val MIN_SIDE = 480
    private const val MAX_DIMENSION = 4096
    private const val ALIGN = 8
    private const val MILLIS = 1_000
    private const val AUTO_RECONNECT_RETRIES = 10
    private const val LOW_BANDWIDTH_BPP = 16

    /**
     * Desktop size for [resolution]. "Fit device" follows the window's current orientation (a portrait
     * phone gets a portrait desktop) with its aspect ratio; after a rotation the session asks the server to
     * resize through the Display Control channel instead of reconnecting.
     */
    fun desktopSize(resolution: RdpResolution, windowWidth: Int, windowHeight: Int): DesktopSize = when (resolution) {
        is RdpResolution.Fixed -> DesktopSize(align(resolution.width), clampSide(resolution.height))
        RdpResolution.FitDevice -> {
            val w = windowWidth.coerceAtLeast(1)
            val h = windowHeight.coerceAtLeast(1)
            val short = minOf(w, h)
            val scale = when {
                short > FIT_MAX_SHORT_SIDE -> FIT_MAX_SHORT_SIDE.toDouble() / short
                short < MIN_SIDE -> MIN_SIDE.toDouble() / short
                else -> 1.0
            }
            DesktopSize(align((w * scale).toInt()), clampSide((h * scale).toInt()))
        }
    }

    fun build(
        config: RdpConfig,
        size: DesktopSize,
        options: RdpSessionOptions = RdpSessionOptions(),
        clientHostname: String = "NexControl",
        logLevel: String = "WARN",
    ): List<String> = buildList {
        add("nexcontrol") // argv[0]
        add("/gdi:sw")
        add("/v:${config.host.trim()}")
        add("/port:${config.port}")
        if (config.username.isNotBlank()) add("/u:${config.username.trim()}")
        if (config.domain.isNotBlank()) add("/d:${config.domain.trim()}")
        add("/client-hostname:$clientHostname")
        add("/size:${size.width}x${size.height}")
        add("/bpp:${if (options.lowBandwidth) LOW_BANDWIDTH_BPP else config.colorDepth.bitsPerPixel}")
        when (config.security) {
            RdpSecurity.NEGOTIATE -> Unit
            RdpSecurity.NLA -> add("/sec:nla")
            RdpSecurity.TLS -> add("/sec:tls")
        }
        add("/timeout:${(config.connectTimeoutSeconds * MILLIS).coerceAtLeast(MILLIS)}")
        add(gfx(config.codec, options.hardwareH264))
        add(if (options.lowBandwidth) "/network:modem" else "/network:auto")
        // Display Control: the desktop follows rotation and window size changes without reconnecting.
        if (config.resolution == RdpResolution.FitDevice) add("/disp")
        add(if (config.clipboard) "+clipboard" else "-clipboard")
        add(
            "/audio-mode:" + when (config.audio) {
                RdpAudioMode.OFF -> "2"
                RdpAudioMode.PLAY_ON_SERVER -> "1"
            },
        )
        val p = config.performance
        val effects = !options.lowBandwidth
        add(flag("wallpaper", p.wallpaper && effects))
        add(flag("themes", p.themes && effects))
        add(flag("fonts", p.fontSmoothing && effects))
        add(flag("window-drag", p.fullWindowDrag && effects))
        add(flag("menu-anims", p.menuAnimations && effects))
        add(flag("aero", p.desktopComposition && effects))
        // Text typed on the phone keyboard is sent as Unicode, independent of the server's layout.
        add("/kbd:unicode:on")
        // Reconnect with the auto-reconnect cookie after a network drop (Wi-Fi <-> mobile).
        add("+auto-reconnect")
        add("/auto-reconnect-max-retries:$AUTO_RECONNECT_RETRIES")
        add("/log-level:$logLevel")
    }

    /** RDP graphics pipeline codecs; selecting codecs explicitly turns the others off. */
    fun gfx(codec: RdpCodec, hardwareH264: Boolean): String = when (codec) {
        RdpCodec.AUTO -> if (hardwareH264) "/gfx:AVC420,progressive" else "/gfx:progressive"
        RdpCodec.H264 -> "/gfx:AVC420,progressive"
        RdpCodec.REMOTEFX -> "/gfx:progressive"
        RdpCodec.BITMAP -> "-gfx"
    }

    private fun flag(name: String, enabled: Boolean) = (if (enabled) "+" else "-") + name

    private fun align(value: Int) = (value.coerceIn(MIN_SIDE, MAX_DIMENSION) / ALIGN) * ALIGN

    private fun clampSide(value: Int) = value.coerceIn(MIN_SIDE, MAX_DIMENSION)
}
