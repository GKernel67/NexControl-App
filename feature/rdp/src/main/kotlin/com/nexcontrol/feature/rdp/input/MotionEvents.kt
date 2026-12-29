package com.nexcontrol.feature.rdp.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/** Which kind of device produced [this] event. */
fun MotionEvent.inputSource(): InputSource = when {
    getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS || getToolType(0) == MotionEvent.TOOL_TYPE_ERASER -> InputSource.STYLUS
    getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE || isFromSource(InputDevice.SOURCE_MOUSE) ||
        isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) -> InputSource.MOUSE
    else -> InputSource.TOUCH
}

/**
 * Converts an Android touch, hover, scroll or button event into an [InputFrame], or null for actions the
 * gesture interpreter does not use. [relative]: a captured mouse, whose x/y are movement deltas.
 */
fun MotionEvent.toInputFrame(relative: Boolean = false): InputFrame? {
    val action = when (actionMasked) {
        MotionEvent.ACTION_DOWN -> FrameAction.DOWN
        MotionEvent.ACTION_POINTER_DOWN -> FrameAction.POINTER_DOWN
        MotionEvent.ACTION_MOVE -> FrameAction.MOVE
        MotionEvent.ACTION_POINTER_UP -> FrameAction.POINTER_UP
        MotionEvent.ACTION_UP -> FrameAction.UP
        MotionEvent.ACTION_CANCEL -> FrameAction.CANCEL
        MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_ENTER -> FrameAction.HOVER_MOVE
        MotionEvent.ACTION_SCROLL -> FrameAction.SCROLL
        MotionEvent.ACTION_BUTTON_PRESS -> FrameAction.BUTTON_PRESS
        MotionEvent.ACTION_BUTTON_RELEASE -> FrameAction.BUTTON_RELEASE
        else -> return null
    }
    val pointers = List(pointerCount) { i -> Touch(getPointerId(i), getX(i), getY(i)) }
    return InputFrame(
        action = action,
        timeMs = eventTime,
        pointers = pointers,
        changedIndex = actionIndex,
        source = if (relative) InputSource.MOUSE else inputSource(),
        button = when (actionButton) {
            MotionEvent.BUTTON_PRIMARY -> MouseButton.LEFT
            // A stylus's first barrel button right-clicks, the second one middle-clicks.
            MotionEvent.BUTTON_SECONDARY, MotionEvent.BUTTON_STYLUS_PRIMARY -> MouseButton.RIGHT
            MotionEvent.BUTTON_TERTIARY, MotionEvent.BUTTON_STYLUS_SECONDARY -> MouseButton.MIDDLE
            else -> null
        },
        scrollVertical = getAxisValue(MotionEvent.AXIS_VSCROLL),
        scrollHorizontal = getAxisValue(MotionEvent.AXIS_HSCROLL),
        relative = relative,
    )
}

/** The modifiers a key event says are down (Ctrl, Alt, Shift, Meta = Win). */
fun KeyEvent.modifiers(): Set<ModifierKey> = buildSet {
    if (isCtrlPressed) add(ModifierKey.CTRL)
    if (isAltPressed) add(ModifierKey.ALT)
    if (isShiftPressed) add(ModifierKey.SHIFT)
    if (isMetaPressed) add(ModifierKey.WIN)
}
