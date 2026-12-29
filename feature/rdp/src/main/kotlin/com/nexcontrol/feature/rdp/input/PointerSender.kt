package com.nexcontrol.feature.rdp.input

import com.nexcontrol.protocol.freerdp.PointerFlags
import kotlin.math.abs
import kotlin.math.min

/**
 * Sends pointer input to the RDP session with at most one move per display frame: moves are coalesced
 * (only the newest position is kept until [flush]), while button and wheel events are never dropped or
 * reordered — they first flush the pending move so they happen at the right position.
 *
 * [send] receives RDP pointer events (x, y, TS_POINTER_EVENT flags); [requestFrame] asks the host to
 * call [flush] on the next display frame.
 */
class PointerSender(
    private val send: (x: Int, y: Int, flags: Int) -> Unit,
    private val requestFrame: () -> Unit,
) {
    private var pendingX = 0
    private var pendingY = 0
    private var hasPending = false
    private var sentX = Int.MIN_VALUE
    private var sentY = Int.MIN_VALUE

    fun move(x: Int, y: Int) {
        pendingX = x
        pendingY = y
        if (!hasPending) {
            hasPending = true
            requestFrame()
        }
    }

    /** Sends the newest pending move (called once per display frame). */
    fun flush() {
        if (!hasPending) return
        hasPending = false
        if (pendingX != sentX || pendingY != sentY) {
            send(pendingX, pendingY, PointerFlags.MOVE)
            sentX = pendingX
            sentY = pendingY
        }
    }

    fun button(button: MouseButton, down: Boolean, x: Int, y: Int) {
        move(x, y)
        flush()
        val flag = when (button) {
            MouseButton.LEFT -> PointerFlags.LEFT
            MouseButton.RIGHT -> PointerFlags.RIGHT
            MouseButton.MIDDLE -> PointerFlags.MIDDLE
        }
        send(x, y, if (down) flag or PointerFlags.DOWN else flag)
    }

    /** [units] wheel units (120 = one notch), split into the 9-bit range the protocol allows per event. */
    fun wheel(units: Int, horizontal: Boolean, x: Int, y: Int) {
        flush()
        var remaining = units
        while (remaining != 0) {
            val step = if (remaining > 0) min(remaining, MAX_STEP) else -min(-remaining, MAX_STEP)
            send(x, y, wheelFlags(step, horizontal))
            remaining -= step
        }
    }

    companion object {
        /** Largest rotation per event: the field is a 9-bit two's complement value. */
        const val MAX_STEP = 255

        /** TS_POINTER_EVENT flags for a wheel rotation of [units] (|units| <= 255). */
        fun wheelFlags(units: Int, horizontal: Boolean): Int {
            require(abs(units) <= MAX_STEP) { "wheel step $units" }
            val base = if (horizontal) PointerFlags.HWHEEL else PointerFlags.WHEEL
            // 9-bit two's complement: bit 0x100 is PTR_FLAGS_WHEEL_NEGATIVE.
            return base or (units and ROTATION_MASK)
        }

        private const val ROTATION_MASK = 0x1FF
    }
}
