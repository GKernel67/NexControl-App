package com.nexcontrol.feature.rdp.input

import com.nexcontrol.core.model.RdpInputMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns touch, mouse and stylus input into RDP pointer input, with the gesture vocabulary of RustDesk's
 * mobile client (behaviour reimplemented; no RustDesk code is used).
 *
 * Trackpad (mouse) mode — a local cursor moves *relatively*:
 *  one-finger drag = move the cursor (accelerated, sub-pixel precise) · tap = left click ·
 *  two-finger tap = right click · tap, then touch again and drag = left drag ·
 *  two-finger drag = scroll · pinch = zoom · three-finger drag = pan the view.
 * Touch mode — the finger is the pointer:
 *  tap = left click · long press = right click (haptic) · drag = left drag ·
 *  two-finger drag = scroll · two-finger tap = right click · pinch = zoom · three-finger drag = pan.
 * Physical mouse: hover moves, buttons and wheels map 1:1; captured (relative) movement for games and CAD.
 * Stylus: hover moves the cursor, touching drags with the left button.
 *
 * Button presses this class starts are always released (finger lifted, cancelled, or [reset]).
 */
class GestureInterpreter(
    private val viewport: Viewport,
    private val sink: PointerSink,
    var config: GestureConfig = GestureConfig(),
    var mode: RdpInputMode = RdpInputMode.MOUSE,
) {
    private enum class Gesture { NONE, PENDING, DRAG, TRACK, TAP_DRAG, MULTI_PENDING, SCROLL, ZOOM, PAN, IGNORE }

    /** The pointer position in desktop pixels (sub-pixel; what the local cursor shows). */
    var cursorX = 0f
        private set
    var cursorY = 0f
        private set

    private var gesture = Gesture.NONE
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var lastTime = 0L
    private var lastTapUpTime = Long.MIN_VALUE / 2
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var tapDragArmed = false
    private var longPressFired = false

    private var multiStartTime = 0L
    private var startSpan = 0f
    private var lastSpan = 0f
    private var startCx = 0f
    private var startCy = 0f
    private var lastCx = 0f
    private var lastCy = 0f
    private var wheelRemainderV = 0f
    private var wheelRemainderH = 0f

    private val heldButtons = mutableSetOf<MouseButton>()

    /** Places the cursor (e.g. at the desktop centre on connect, or restored after rotation). */
    fun setCursor(x: Float, y: Float) {
        cursorX = x.coerceIn(0f, maxX())
        cursorY = y.coerceIn(0f, maxY())
        sink.cursorMoved(cursorX, cursorY)
    }

    fun onFrame(frame: InputFrame) {
        when {
            frame.source == InputSource.MOUSE -> mouse(frame)
            frame.source == InputSource.STYLUS -> stylus(frame)
            else -> touch(frame)
        }
    }

    /** Called by the host [GestureConfig.longPressTimeoutMs] after a single-finger DOWN. */
    fun onLongPressTimeout(nowMs: Long) {
        if (gesture != Gesture.PENDING || mode != RdpInputMode.TOUCH) return
        if (nowMs - downTime < config.longPressTimeoutMs) return
        longPressFired = true
        gesture = Gesture.IGNORE
        moveCursorTo(viewport.toDesktop(downX, downY))
        click(MouseButton.RIGHT)
        sink.haptic()
    }

    /** Releases anything held (focus lost, session paused). */
    fun reset() {
        releaseHeld()
        gesture = Gesture.NONE
        tapDragArmed = false
    }

    // --- Touch ---

    private fun touch(f: InputFrame) {
        when (f.action) {
            FrameAction.DOWN -> touchDown(f)
            FrameAction.POINTER_DOWN -> pointerDown(f)
            FrameAction.MOVE -> touchMove(f)
            FrameAction.POINTER_UP -> pointerUp(f)
            FrameAction.UP -> touchUp(f)
            FrameAction.CANCEL -> reset()
            else -> Unit
        }
    }

    private fun touchDown(f: InputFrame) {
        val p = f.pointers.first()
        downX = p.x
        downY = p.y
        downTime = f.timeMs
        lastX = p.x
        lastY = p.y
        lastTime = f.timeMs
        longPressFired = false
        gesture = Gesture.PENDING
        tapDragArmed = mode == RdpInputMode.MOUSE &&
            f.timeMs - lastTapUpTime <= config.doubleTapTimeoutMs &&
            hypot(p.x - lastTapX, p.y - lastTapY) <= config.touchSlopPx * DOUBLE_TAP_SLOP_FACTOR
    }

    private fun pointerDown(f: InputFrame) {
        // A drag turns into a multi-finger gesture: let go of the button first.
        if (gesture == Gesture.DRAG || gesture == Gesture.TAP_DRAG) releaseHeld()
        tapDragArmed = false
        val count = f.pointers.size
        if (count == 2 && (gesture == Gesture.PENDING || gesture == Gesture.TRACK || gesture == Gesture.DRAG || gesture == Gesture.TAP_DRAG)) {
            gesture = Gesture.MULTI_PENDING
            multiStartTime = f.timeMs
            startSpan = span(f.pointers)
            lastSpan = startSpan
            centroid(f.pointers).let { (x, y) ->
                startCx = x
                startCy = y
                lastCx = x
                lastCy = y
            }
            wheelRemainderV = 0f
            wheelRemainderH = 0f
        } else if (count >= THREE_FINGERS) {
            gesture = Gesture.PAN
            centroid(f.pointers).let { (x, y) ->
                lastCx = x
                lastCy = y
            }
        }
    }

    private fun touchMove(f: InputFrame) {
        val count = f.pointers.size
        if (count == 1) {
            val p = f.pointers.first()
            when (gesture) {
                Gesture.PENDING -> if (hypot(p.x - downX, p.y - downY) > config.touchSlopPx) startSingleFingerDrag(p, f.timeMs)
                Gesture.DRAG -> moveCursorTo(viewport.toDesktop(p.x, p.y))
                Gesture.TRACK, Gesture.TAP_DRAG -> relativeMove(p.x - lastX, p.y - lastY, f.timeMs - lastTime)
                else -> Unit
            }
            lastX = p.x
            lastY = p.y
            lastTime = f.timeMs
            return
        }
        val (cx, cy) = centroid(f.pointers)
        when (gesture) {
            Gesture.MULTI_PENDING -> {
                val sp = span(f.pointers)
                if (startSpan > 0f && abs(sp / startSpan - 1f) > config.zoomStartRatio) {
                    gesture = Gesture.ZOOM
                    lastSpan = sp
                } else if (hypot(cx - startCx, cy - startCy) > config.touchSlopPx) {
                    gesture = Gesture.SCROLL
                    scroll(cx - startCx, cy - startCy)
                }
            }
            Gesture.SCROLL -> scroll(cx - lastCx, cy - lastCy)
            Gesture.ZOOM -> {
                val sp = span(f.pointers)
                if (lastSpan > 0f) viewport.zoomBy(sp / lastSpan, cx, cy)
                viewport.panBy(cx - lastCx, cy - lastCy)
                lastSpan = sp
            }
            Gesture.PAN -> viewport.panBy(cx - lastCx, cy - lastCy)
            else -> Unit
        }
        lastCx = cx
        lastCy = cy
    }

    private fun startSingleFingerDrag(p: Touch, timeMs: Long) {
        if (mode == RdpInputMode.TOUCH) {
            gesture = Gesture.DRAG
            moveCursorTo(viewport.toDesktop(downX, downY))
            press(MouseButton.LEFT)
            moveCursorTo(viewport.toDesktop(p.x, p.y))
        } else {
            gesture = if (tapDragArmed) Gesture.TAP_DRAG else Gesture.TRACK
            if (gesture == Gesture.TAP_DRAG) press(MouseButton.LEFT)
            // Include the movement inside the slop so the cursor does not lag behind the finger.
            relativeMove(p.x - downX, p.y - downY, timeMs - downTime)
        }
    }

    private fun pointerUp(f: InputFrame) {
        val count = f.pointers.size
        if (count == 2 && gesture == Gesture.MULTI_PENDING && f.timeMs - multiStartTime <= config.tapTimeoutMs) {
            // Two-finger tap: right click at the cursor (trackpad) or between the fingers (touch).
            if (mode == RdpInputMode.TOUCH) {
                val (cx, cy) = centroid(f.pointers)
                moveCursorTo(viewport.toDesktop(cx, cy))
            }
            click(MouseButton.RIGHT)
        }
        // Lifting a finger out of a multi-finger gesture never turns into a single-finger action.
        gesture = Gesture.IGNORE
    }

    private fun touchUp(f: InputFrame) {
        val p = f.pointers.first()
        when (gesture) {
            Gesture.PENDING -> if (!longPressFired && f.timeMs - downTime <= config.longPressTimeoutMs) {
                if (mode == RdpInputMode.TOUCH) moveCursorTo(viewport.toDesktop(p.x, p.y))
                click(MouseButton.LEFT)
                lastTapUpTime = f.timeMs
                lastTapX = p.x
                lastTapY = p.y
            }
            Gesture.DRAG -> {
                moveCursorTo(viewport.toDesktop(p.x, p.y))
                release(MouseButton.LEFT)
            }
            Gesture.TAP_DRAG -> release(MouseButton.LEFT)
            else -> Unit
        }
        if (gesture != Gesture.PENDING) lastTapUpTime = Long.MIN_VALUE / 2
        gesture = Gesture.NONE
        tapDragArmed = false
    }

    // --- Physical mouse ---

    private fun mouse(f: InputFrame) {
        val p = f.pointers.firstOrNull() ?: return
        when (f.action) {
            FrameAction.HOVER_MOVE, FrameAction.MOVE, FrameAction.DOWN, FrameAction.UP ->
                if (f.relative) relativeMoveRaw(p.x, p.y) else moveCursorTo(viewport.toDesktop(p.x, p.y))
            FrameAction.BUTTON_PRESS -> {
                if (!f.relative) moveCursorTo(viewport.toDesktop(p.x, p.y))
                press(f.button ?: MouseButton.LEFT)
            }
            FrameAction.BUTTON_RELEASE -> {
                if (!f.relative) moveCursorTo(viewport.toDesktop(p.x, p.y))
                release(f.button ?: MouseButton.LEFT)
            }
            FrameAction.SCROLL -> {
                if (!f.relative) moveCursorTo(viewport.toDesktop(p.x, p.y))
                // A physical wheel keeps its own direction; natural scrolling only applies to fingers.
                emitWheel((f.scrollVertical * WHEEL_NOTCH).roundToInt(), horizontal = false)
                emitWheel((f.scrollHorizontal * WHEEL_NOTCH).roundToInt(), horizontal = true)
            }
            FrameAction.CANCEL -> releaseHeld()
            else -> Unit
        }
    }

    // --- Stylus ---

    private fun stylus(f: InputFrame) {
        val p = f.pointers.firstOrNull() ?: return
        when (f.action) {
            FrameAction.HOVER_MOVE -> moveCursorTo(viewport.toDesktop(p.x, p.y))
            FrameAction.DOWN -> {
                moveCursorTo(viewport.toDesktop(p.x, p.y))
                press(MouseButton.LEFT)
            }
            FrameAction.MOVE -> moveCursorTo(viewport.toDesktop(p.x, p.y))
            FrameAction.UP -> {
                moveCursorTo(viewport.toDesktop(p.x, p.y))
                release(MouseButton.LEFT)
            }
            // The barrel buttons; the tip itself is DOWN/UP above.
            FrameAction.BUTTON_PRESS -> (f.button ?: MouseButton.RIGHT).takeIf { it != MouseButton.LEFT }?.let(::press)
            FrameAction.BUTTON_RELEASE -> (f.button ?: MouseButton.RIGHT).takeIf { it != MouseButton.LEFT }?.let(::release)
            FrameAction.CANCEL -> releaseHeld()
            else -> Unit
        }
    }

    // --- Helpers ---

    /** Trackpad movement: view distance → desktop distance at 1:1 visual speed, accelerated for fast swipes. */
    private fun relativeMove(dx: Float, dy: Float, dtMs: Long) {
        if (dx == 0f && dy == 0f) return
        val velocity = hypot(dx, dy) / max(dtMs, 1L) // view px per ms
        val accel = 1f + ((velocity - ACCEL_THRESHOLD_PX_PER_MS).coerceAtLeast(0f) * ACCEL_GAIN).coerceAtMost(ACCEL_MAX_EXTRA)
        val factor = config.cursorSpeed * accel / viewport.scale.coerceAtLeast(MIN_SCALE)
        setCursorAndSend(cursorX + dx * factor, cursorY + dy * factor)
        viewport.ensureVisible(cursorX, cursorY)
    }

    /** Captured physical mouse: device counts map to desktop pixels directly. */
    private fun relativeMoveRaw(dx: Float, dy: Float) {
        setCursorAndSend(cursorX + dx * config.cursorSpeed, cursorY + dy * config.cursorSpeed)
        viewport.ensureVisible(cursorX, cursorY)
    }

    private fun moveCursorTo(p: Vec2) = setCursorAndSend(p.x, p.y)

    private fun setCursorAndSend(x: Float, y: Float) {
        cursorX = x.coerceIn(0f, maxX())
        cursorY = y.coerceIn(0f, maxY())
        sink.cursorMoved(cursorX, cursorY)
        sink.move(cursorX.roundToInt(), cursorY.roundToInt())
    }

    private fun scroll(dx: Float, dy: Float) {
        val sign = if (config.naturalScrolling) 1f else -1f
        // Natural: fingers moving down reveal content above (wheel up); moving right reveals content on the left.
        wheelRemainderV += dy * config.wheelUnitsPerPx * sign
        wheelRemainderH += -dx * config.wheelUnitsPerPx * sign
        val v = wheelRemainderV.toInt()
        val h = wheelRemainderH.toInt()
        wheelRemainderV -= v
        wheelRemainderH -= h
        if (abs(v) >= abs(h)) {
            emitWheel(v, horizontal = false)
        } else {
            emitWheel(h, horizontal = true)
        }
    }

    private fun emitWheel(units: Int, horizontal: Boolean) {
        if (units != 0) sink.wheel(units, horizontal, cursorX.roundToInt(), cursorY.roundToInt())
    }

    private fun click(button: MouseButton) {
        press(button)
        release(button)
    }

    private fun press(button: MouseButton) {
        heldButtons += button
        sink.button(button, true, cursorX.roundToInt(), cursorY.roundToInt())
    }

    private fun release(button: MouseButton) {
        if (heldButtons.remove(button)) sink.button(button, false, cursorX.roundToInt(), cursorY.roundToInt())
    }

    private fun releaseHeld() {
        heldButtons.toList().forEach { release(it) }
    }

    private fun maxX() = (viewport.desktopWidth - 1).coerceAtLeast(0).toFloat()

    private fun maxY() = (viewport.desktopHeight - 1).coerceAtLeast(0).toFloat()

    private fun centroid(pointers: List<Touch>): Pair<Float, Float> =
        pointers.sumOf { it.x.toDouble() }.toFloat() / pointers.size to pointers.sumOf { it.y.toDouble() }.toFloat() / pointers.size

    private fun span(pointers: List<Touch>): Float {
        val (cx, cy) = centroid(pointers)
        return pointers.map { hypot(it.x - cx, it.y - cy) }.average().toFloat() * 2f
    }

    private companion object {
        const val THREE_FINGERS = 3
        const val WHEEL_NOTCH = 120f
        const val DOUBLE_TAP_SLOP_FACTOR = 4f
        const val ACCEL_THRESHOLD_PX_PER_MS = 0.6f
        const val ACCEL_GAIN = 1.5f
        const val ACCEL_MAX_EXTRA = 2.5f
        const val MIN_SCALE = 0.05f
    }
}
