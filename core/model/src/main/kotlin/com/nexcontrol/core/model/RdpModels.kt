package com.nexcontrol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("rdp")
data class RdpConfig(
    override val host: String,
    override val port: Int = DEFAULT_PORT,
    val username: String = "",
    val domain: String = "",
    /** Null means "ask every time". */
    val credentialId: CredentialId? = null,
    val resolution: RdpResolution = RdpResolution.FitDevice,
    val colorDepth: RdpColorDepth = RdpColorDepth.BPP_16,
    val security: RdpSecurity = RdpSecurity.NEGOTIATE,
    val clipboard: Boolean = true,
    val audio: RdpAudioMode = RdpAudioMode.OFF,
    val performance: RdpPerformance = RdpPerformance(),
    /** Trackpad (mouse) mode suits phones best: precise relative pointer with a local cursor. */
    val defaultInputMode: RdpInputMode = RdpInputMode.MOUSE,
    val connectTimeoutSeconds: Int = DEFAULT_CONNECT_TIMEOUT_SECONDS,
    /** Trackpad pointer speed multiplier ([MIN_CURSOR_SPEED]..[MAX_CURSOR_SPEED]). */
    val cursorSpeed: Float = DEFAULT_CURSOR_SPEED,
    /** Content follows the fingers when scrolling (like scrolling a phone screen). */
    val naturalScrolling: Boolean = true,
    val orientation: RdpOrientation = RdpOrientation.AUTO,
    val codec: RdpCodec = RdpCodec.AUTO,
) : ConnectionConfig {
    override val kind get() = ConnectionKind.RDP
    override val endpointSummary: String
        get() = formatEndpoint(
            if (domain.isNotBlank() && username.isNotBlank()) "$domain\\$username" else username,
            host,
            port,
            DEFAULT_PORT,
        )
    override val credentialIds get() = setOfNotNull(credentialId)

    companion object {
        const val DEFAULT_PORT = 3389
        const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 20
        const val DEFAULT_CURSOR_SPEED = 1.0f
        const val MIN_CURSOR_SPEED = 0.5f
        const val MAX_CURSOR_SPEED = 3.0f
    }
}

/** Screen orientation while a session is shown. */
enum class RdpOrientation { AUTO, PORTRAIT, LANDSCAPE }

/**
 * Preferred graphics codec. AUTO picks H.264 (RDP GFX AVC420, hardware-decoded) when the device has a hardware
 * H.264 decoder, otherwise the GFX RemoteFX progressive codec.
 */
enum class RdpCodec { AUTO, H264, REMOTEFX, BITMAP }

@Serializable
sealed interface RdpResolution {
    /** Match the device's current screen (re-evaluated on every connect). */
    @Serializable
    @SerialName("fit")
    data object FitDevice : RdpResolution

    @Serializable
    @SerialName("fixed")
    data class Fixed(val width: Int, val height: Int) : RdpResolution

    companion object {
        val presets = listOf(
            Fixed(1280, 720),
            Fixed(1366, 768),
            Fixed(1600, 900),
            Fixed(1920, 1080),
            Fixed(2560, 1440),
        )
    }
}

enum class RdpColorDepth(val bitsPerPixel: Int) { BPP_15(15), BPP_16(16), BPP_24(24), BPP_32(32) }

/** NEGOTIATE lets the server pick the strongest protocol both sides support (NLA > TLS). */
enum class RdpSecurity { NEGOTIATE, NLA, TLS }

enum class RdpAudioMode { OFF, PLAY_ON_SERVER }

enum class RdpInputMode { TOUCH, MOUSE }

@Serializable
data class RdpPerformance(
    val wallpaper: Boolean = false,
    val fullWindowDrag: Boolean = false,
    val menuAnimations: Boolean = false,
    val themes: Boolean = true,
    val fontSmoothing: Boolean = true,
    val desktopComposition: Boolean = false,
)
