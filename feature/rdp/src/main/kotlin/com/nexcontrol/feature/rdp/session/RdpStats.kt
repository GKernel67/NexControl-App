package com.nexcontrol.feature.rdp.session

import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock

/** Live session metrics for the stats overlay (and the debug log used to measure smoothness). */
data class RdpStats(
    /** Frames that reached the screen per second. */
    val fps: Int = 0,
    /** Screen updates FreeRDP decoded per second (several may be merged into one displayed frame). */
    val updatesPerSecond: Int = 0,
    /** Time from an input event to the first screen update after it (median / 90th percentile). */
    val inputLatencyMs: Long? = null,
    val inputLatencyP90Ms: Long? = null,
    /** Time from an input event to the first frame on screen after it (median). */
    val inputToDisplayMs: Long? = null,
    /** Average render-thread time per frame: upload the changed pixels to the GPU and draw the desktop. */
    val drawMs: Float? = null,
    val rxKbps: Int = 0,
    val txKbps: Int = 0,
    /** Round-trip time measured by the server's network auto-detection, when it reports one. */
    val rttMs: Int? = null,
    val codec: String? = null,
    val width: Int = 0,
    val height: Int = 0,
) {
    /** Rough connection quality for the toolbar indicator. */
    val quality: Quality
        get() = when {
            rttMs == null && inputLatencyMs == null -> Quality.UNKNOWN
            (rttMs ?: 0) > BAD_RTT_MS || (inputLatencyMs ?: 0) > BAD_LATENCY_MS -> Quality.POOR
            (rttMs ?: 0) > OK_RTT_MS || (inputLatencyMs ?: 0) > OK_LATENCY_MS -> Quality.FAIR
            else -> Quality.GOOD
        }

    enum class Quality { UNKNOWN, GOOD, FAIR, POOR }

    private companion object {
        const val OK_RTT_MS = 60
        const val BAD_RTT_MS = 150
        const val OK_LATENCY_MS = 120
        const val BAD_LATENCY_MS = 300
    }
}

/**
 * Collects [RdpStats]. Input→update latency: the first screen update FreeRDP decodes after an input event
 * closes the measurement (network, server and decode time, not the display). Input→display: the first frame
 * drawn for the screen after an input event. Thread-safe: input arrives on the UI thread, updates on FreeRDP's
 * thread, frames on the render thread.
 */
class RdpStatsCollector(private val clock: () -> Long = SystemClock::elapsedRealtimeNanos) {
    private val lock = Any()
    private var pendingUpdateAt = 0L
    private var pendingDisplayAt = 0L
    private val updateSamples = ArrayDeque<Long>()
    private val displaySamples = ArrayDeque<Long>()
    private var frames = 0
    private var updates = 0
    private var drawNanos = 0L
    private var lastTickAt = 0L
    private var lastRx = -1L
    private var lastTx = -1L

    fun onInput() = synchronized(lock) {
        val now = clock()
        if (pendingUpdateAt == 0L) pendingUpdateAt = now
        if (pendingDisplayAt == 0L) pendingDisplayAt = now
    }

    /** FreeRDP finished decoding a screen update. */
    fun onUpdate() = synchronized(lock) {
        updates++
        if (pendingUpdateAt != 0L) {
            updateSamples.add((clock() - pendingUpdateAt) / NANOS_PER_MS)
            pendingUpdateAt = 0L
        }
    }

    /** The renderer handed a frame to the display (changed pixels uploaded, desktop drawn), taking [drawNanos]. */
    fun onFrameDrawn(drawNanos: Long) = synchronized(lock) {
        frames++
        this.drawNanos += drawNanos
        if (pendingDisplayAt != 0L) {
            displaySamples.add((clock() - pendingDisplayAt) / NANOS_PER_MS)
            pendingDisplayAt = 0L
        }
    }

    /** Call about once a second; returns the stats since the previous call. */
    fun tick(width: Int, height: Int, rttMs: Int?, codec: String?): RdpStats = synchronized(lock) {
        val now = clock()
        val elapsedMs = if (lastTickAt == 0L) MS_PER_S else ((now - lastTickAt) / NANOS_PER_MS).coerceAtLeast(1)
        lastTickAt = now
        val rx = TrafficStats.getUidRxBytes(Process.myUid())
        val tx = TrafficStats.getUidTxBytes(Process.myUid())
        val rxKbps = if (lastRx < 0 || rx < 0) 0 else ((rx - lastRx) * BITS_PER_BYTE / elapsedMs).toInt()
        val txKbps = if (lastTx < 0 || tx < 0) 0 else ((tx - lastTx) * BITS_PER_BYTE / elapsedMs).toInt()
        lastRx = rx
        lastTx = tx
        val sortedUpdates = updateSamples.sorted()
        val stats = RdpStats(
            fps = (frames * MS_PER_S / elapsedMs).toInt(),
            updatesPerSecond = (updates * MS_PER_S / elapsedMs).toInt(),
            inputLatencyMs = sortedUpdates.percentile(MEDIAN),
            inputLatencyP90Ms = sortedUpdates.percentile(P90),
            inputToDisplayMs = displaySamples.sorted().percentile(MEDIAN),
            drawMs = if (frames > 0) drawNanos.toFloat() / frames / NANOS_PER_MS else null,
            rxKbps = rxKbps,
            txKbps = txKbps,
            rttMs = rttMs,
            codec = codec,
            width = width,
            height = height,
        )
        frames = 0
        updates = 0
        drawNanos = 0L
        trim(updateSamples)
        trim(displaySamples)
        stats
    }

    private fun trim(samples: ArrayDeque<Long>) {
        while (samples.size > MAX_SAMPLES) samples.removeFirst()
    }

    private fun List<Long>.percentile(p: Double): Long? =
        if (isEmpty()) null else this[((size - 1) * p).toInt().coerceIn(0, size - 1)]

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val MS_PER_S = 1_000L
        const val BITS_PER_BYTE = 8L
        const val MAX_SAMPLES = 120
        const val MEDIAN = 0.5
        const val P90 = 0.9
    }
}
