package com.nexcontrol.protocol.freerdp

import java.util.concurrent.ConcurrentHashMap

/**
 * NexControl's own native bridge to FreeRDP (libnexrdp.so, built from third_party/freerdp/nexbridge):
 * dirty-rectangle uploads from FreeRDP's framebuffer into an OpenGL ES texture, the auto-reconnect hook,
 * the server-measured network characteristics and the codecs actually in use.
 */
object NexRdpBridge {
    private val retryListeners = ConcurrentHashMap<Long, (attempt: Int) -> Long>()

    /** Null when the bridge loaded. */
    val loadError: Throwable? = try {
        System.loadLibrary("nexrdp")
        null
    } catch (e: Throwable) {
        e
    }

    /** Routes FreeRDP's auto-reconnect attempts for [instance] to [onRetry] (returns the delay in ms, -1 to stop). */
    fun installHooks(instance: Long, onRetry: (attempt: Int) -> Long) {
        retryListeners[instance] = onRetry
        nativeInstallHooks(instance)
    }

    fun forget(instance: Long) {
        retryListeners.remove(instance)
        nativeForget(instance)
    }

    /** Server-measured characteristics and the codecs seen since the previous call (see [NetworkStats]). */
    fun stats(instance: Long): NetworkStats? {
        val out = IntArray(STATS_SIZE)
        if (!nativeStats(instance, out)) return null
        return NetworkStats(
            averageRttMs = out[0].takeIf { it > 0 },
            baseRttMs = out[1].takeIf { it > 0 },
            bandwidthKbps = out[2].takeIf { it > 0 },
            codecsSeen = out[3],
        )
    }

    @JvmStatic
    external fun nativeInstallHooks(instance: Long)

    /** Starts recording which codecs the server sends (call after post-connect). */
    @JvmStatic
    external fun nativeInstallCodecProbe(instance: Long)

    @JvmStatic
    external fun nativeSetEnabled(instance: Long, enabled: Boolean)

    @JvmStatic
    external fun nativeForget(instance: Long)

    /** out = [width, height, 1 if the bytes are B,G,R ordered]; false when there is no framebuffer yet. */
    @JvmStatic
    external fun nativeFrameInfo(instance: Long, out: IntArray): Boolean

    /**
     * Uploads the dirty rectangle into the bound GL texture (render thread, EGL context current). Returns the
     * pixels uploaded, 0 if nothing changed, [UPLOAD_NOT_READY] or [UPLOAD_RESIZED].
     */
    @JvmStatic
    external fun nativeUpload(
        instance: Long,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        textureWidth: Int,
        textureHeight: Int,
    ): Int

    /** No framebuffer (connecting or disconnecting): keep the dirty area for later. */
    const val UPLOAD_NOT_READY = -1

    /** The framebuffer size differs from the texture's: reallocate it and upload everything. */
    const val UPLOAD_RESIZED = -2

    @JvmStatic
    external fun nativeStats(instance: Long, out: IntArray): Boolean

    /** Called by the native retry hook on FreeRDP's thread. */
    @JvmStatic
    fun onRetry(instance: Long, attempt: Long): Long = retryListeners[instance]?.invoke(attempt.toInt()) ?: DEFAULT_RETRY_MS

    private const val STATS_SIZE = 4
    private const val DEFAULT_RETRY_MS = 5_000L
}

/** What the server's network auto-detection measured, plus which codecs its screen updates used. */
data class NetworkStats(
    val averageRttMs: Int?,
    val baseRttMs: Int?,
    val bandwidthKbps: Int?,
    /** Codecs of the screen updates since the previous reading (bits, see [codecLabel]). */
    val codecsSeen: Int,
) {
    /** The codecs the server sent, e.g. "GFX H.264 AVC420 + ClearCodec"; null when no update arrived. */
    val codecLabel: String? get() = codecLabel(codecsSeen)

    companion object {
        private val LEGACY = listOf(
            0 to "Bitmap (uncompressed)",
            1 to "Bitmap (interleaved)",
            2 to "Bitmap (planar)",
            3 to "RemoteFX",
            4 to "NSCodec",
            5 to "Surface bits (uncompressed)",
        )

        /** RDPGFX_CODECID_* → name (MS-RDPEGFX 2.2.1.1). */
        private val GFX = mapOf(
            0x00 to "uncompressed",
            0x03 to "RemoteFX",
            0x08 to "ClearCodec",
            0x09 to "RemoteFX progressive",
            0x0A to "planar",
            0x0B to "H.264 AVC420",
            0x0C to "alpha",
            0x0D to "RemoteFX progressive",
            0x0E to "H.264 AVC444",
            0x0F to "H.264 AVC444v2",
        )
        private const val GFX_SHIFT = 16
        private const val GFX_CODEC_IDS = 16

        fun codecLabel(seen: Int): String? {
            if (seen == 0) return null
            val legacy = LEGACY.filter { (bit, _) -> seen and (1 shl bit) != 0 }.map { it.second }
            val gfx = (0 until GFX_CODEC_IDS).filter { seen and (1 shl (GFX_SHIFT + it)) != 0 }
                .map { GFX[it] ?: "codec 0x%02x".format(it) }.distinct()
            return (legacy + if (gfx.isEmpty()) emptyList() else listOf("GFX " + gfx.joinToString(" + "))).joinToString(" + ")
        }
    }
}
