package com.nexcontrol.feature.rdp.input

/**
 * Platform-independent input types, so the gesture logic can be unit-tested with recorded sequences
 * (the session view converts Android MotionEvents into [InputFrame]s).
 */
enum class InputSource { TOUCH, MOUSE, STYLUS }

enum class FrameAction { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL, HOVER_MOVE, SCROLL, BUTTON_PRESS, BUTTON_RELEASE }

enum class MouseButton { LEFT, RIGHT, MIDDLE }

/** One pointer of an event, in view pixels. */
data class Touch(val id: Int, val x: Float, val y: Float)

data class InputFrame(
    val action: FrameAction,
    val timeMs: Long,
    /** All pointers in the event; for UP/POINTER_UP this still includes the one being lifted. */
    val pointers: List<Touch>,
    /** Index (into [pointers]) of the pointer that went down or up. */
    val changedIndex: Int = 0,
    val source: InputSource = InputSource.TOUCH,
    /** BUTTON_PRESS / BUTTON_RELEASE of a physical mouse or stylus button. */
    val button: MouseButton? = null,
    /** SCROLL: notches, positive = wheel turned away from the user (scroll up). */
    val scrollVertical: Float = 0f,
    /** SCROLL: notches, positive = scroll right. */
    val scrollHorizontal: Float = 0f,
    /** Captured mouse: the first pointer's x/y are relative movement, not a position. */
    val relative: Boolean = false,
)

data class Vec2(val x: Float, val y: Float)

/** The visible part of the remote desktop. Implemented by the session view; faked in tests. */
interface Viewport {
    val desktopWidth: Int
    val desktopHeight: Int

    /** View pixels per desktop pixel. */
    val scale: Float

    fun toDesktop(viewX: Float, viewY: Float): Vec2

    fun zoomBy(factor: Float, focusX: Float, focusY: Float)

    fun panBy(dx: Float, dy: Float)

    /** Pans just enough to keep the desktop point visible (the trackpad cursor near an edge). */
    fun ensureVisible(desktopX: Float, desktopY: Float)
}

/** Where interpreted input goes: RDP pointer input plus local feedback. Coordinates are desktop pixels. */
interface PointerSink {
    fun move(x: Int, y: Int)

    fun button(button: MouseButton, down: Boolean, x: Int, y: Int)

    /** [units]: 120 = one wheel notch; positive = up (vertical) or right (horizontal). */
    fun wheel(units: Int, horizontal: Boolean, x: Int, y: Int)

    /** The local cursor moved (drawn immediately, before the server answers). */
    fun cursorMoved(x: Float, y: Float)

    fun haptic()
}

data class GestureConfig(
    /** Movement (view px) before a touch counts as a drag. */
    val touchSlopPx: Float = 24f,
    val tapTimeoutMs: Long = 300,
    val doubleTapTimeoutMs: Long = 300,
    val longPressTimeoutMs: Long = 500,
    /** Wheel units per view pixel of two-finger movement (120 units = one notch). */
    val wheelUnitsPerPx: Float = 1.2f,
    /** Trackpad speed multiplier (RdpConfig.cursorSpeed). */
    val cursorSpeed: Float = 1f,
    val naturalScrolling: Boolean = true,
    /** Relative change in finger distance before a two-finger gesture becomes a pinch. */
    val zoomStartRatio: Float = 0.12f,
)
