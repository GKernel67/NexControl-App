package com.nexcontrol.feature.rdp.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.text.InputType
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.core.graphics.createBitmap
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.feature.rdp.input.FrameAction
import com.nexcontrol.feature.rdp.input.GestureConfig
import com.nexcontrol.feature.rdp.input.GestureInterpreter
import com.nexcontrol.feature.rdp.input.InputSource
import com.nexcontrol.feature.rdp.input.MouseButton
import com.nexcontrol.feature.rdp.input.PointerSender
import com.nexcontrol.feature.rdp.input.PointerSink
import com.nexcontrol.feature.rdp.input.RdpKeyboard
import com.nexcontrol.feature.rdp.input.Vec2
import com.nexcontrol.feature.rdp.input.Viewport
import com.nexcontrol.feature.rdp.input.modifiers
import com.nexcontrol.feature.rdp.input.toInputFrame
import com.nexcontrol.feature.rdp.session.RdpSession
import com.nexcontrol.feature.rdp.session.RdpViewState
import com.nexcontrol.protocol.freerdp.PointerShape
import com.nexcontrol.protocol.freerdp.ViewTransform
import com.nexcontrol.protocol.freerdp.VirtualKeys
import kotlin.math.max
import kotlin.math.min

/** Zoom presets offered by the toolbar. */
enum class ZoomPreset { FIT, ONE_TO_ONE, FILL }

/**
 * The remote desktop. Rendering: a SurfaceView that the session's render thread draws with OpenGL ES — the
 * desktop lives in a GPU texture that only receives changed rectangles, zoom and pan are just a different draw
 * of that texture (nothing is re-decoded or re-uploaded), and frames go straight to the system compositor.
 * The local cursor is drawn in the same frames: it follows the finger at display refresh rate, before the server
 * answers, and moving it never redraws the app's window.
 *
 * The soft keyboard and the extra-keys bar overlay the bottom of this view ([obscuredBottom]) instead of
 * shrinking it, so opening the keyboard never rescales the desktop; the view pans to keep the cursor visible.
 */
@SuppressLint("ViewConstructor")
class RdpSessionView(context: Context, private val session: RdpSession, val keyboard: RdpKeyboard) :
    FrameLayout(context), Viewport {

    private val surfaceView = SurfaceView(context)
    private val density = resources.displayMetrics.density

    /** Zoom relative to "fit"; offsets are the scrolled position in view pixels. */
    private var zoom = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private var cursorRestored = false
    private var lastDesktopWidth = 0
    private var lastDesktopHeight = 0

    private val choreographer = Choreographer.getInstance()
    private var flushScheduled = false
    private val flushCallback: Choreographer.FrameCallback = Choreographer.FrameCallback {
        flushScheduled = false
        sender.flush()
    }
    private val sender: PointerSender = PointerSender(
        send = { x, y, flags -> session.sendPointer(x, y, flags) },
        requestFrame = {
            if (!flushScheduled) {
                flushScheduled = true
                choreographer.postFrameCallback(flushCallback)
            }
        },
    )
    private val sink = object : PointerSink {
        override fun move(x: Int, y: Int) = sender.move(x, y)
        override fun button(button: MouseButton, down: Boolean, x: Int, y: Int) = sender.button(button, down, x, y)
        override fun wheel(units: Int, horizontal: Boolean, x: Int, y: Int) = sender.wheel(units, horizontal, x, y)
        override fun cursorMoved(x: Float, y: Float) = placeCursor(x, y)
        override fun haptic() {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    private val interpreter = GestureInterpreter(
        viewport = this,
        sink = sink,
        config = GestureConfig(
            touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
            tapTimeoutMs = ViewConfiguration.getTapTimeout().toLong() * TAP_TIMEOUT_FACTOR,
            doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong(),
            longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
            // One wheel notch (120 units) per ~40 dp of two-finger movement, sent in small fractions.
            wheelUnitsPerPx = WHEEL_NOTCH / (WHEEL_NOTCH_DP * density),
            cursorSpeed = session.cursorSpeed,
            naturalScrolling = session.naturalScrolling,
        ),
        mode = session.inputMode.value,
    )
    private val longPress = Runnable { interpreter.onLongPressTimeout(SystemClock.uptimeMillis()) }

    /** Pixels at the bottom covered by the soft keyboard and the extra-keys bar. */
    var obscuredBottom = 0
        set(value) {
            if (field == value) return
            field = value
            clampOffsets()
            ensureVisible(interpreter.cursorX, interpreter.cursorY)
            applyTransform()
        }

    /** Picture-in-picture: show the whole desktop and ignore input; the user's zoom comes back afterwards. */
    var pictureInPicture = false
        set(value) {
            if (field == value) return
            field = value
            if (value) releaseInput() else restoreViewport()
            applyTransform()
        }

    /** Notified when zoom or pan changed (for the toolbar). */
    var onViewChanged: () -> Unit = {}

    /** Notified when pointer capture starts or ends (the system ends it when the window loses focus). */
    var onMouseCaptureChanged: (Boolean) -> Unit = {}

    private var keyboardRequested = false
    private var pointerShape: PointerShape? = null
    private var pointerVisible = true

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.BLACK)
        surfaceView.holder.addCallback(
            object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    session.attachSurface(holder.surface)
                    applyTransform()
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = applyTransform()

                // Returns once the render thread stopped drawing: the surface is invalid afterwards.
                override fun surfaceDestroyed(holder: SurfaceHolder) = session.detachSurface(holder.surface)
            },
        )
        addView(surfaceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        contentDescription = session.title
        updateCursor()
    }

    // --- Session state (UI thread) ---

    val mode: RdpInputMode get() = interpreter.mode

    fun setMode(mode: RdpInputMode) {
        if (interpreter.mode == mode) return
        interpreter.reset()
        interpreter.mode = mode
        updateCursor()
    }

    fun setPointer(shape: PointerShape?, visible: Boolean) {
        pointerShape = shape
        pointerVisible = visible
        updateCursor()
    }

    private fun updateCursor() {
        // Trackpad mode always needs a cursor to aim with: the server's shape, or an arrow until one arrives.
        val shape = when {
            !pointerVisible -> null
            pointerShape != null -> pointerShape
            interpreter.mode == RdpInputMode.MOUSE -> DEFAULT_ARROW
            else -> null
        }
        session.setLocalCursor(shape)
        session.setLocalCursorPosition(interpreter.cursorX, interpreter.cursorY)
    }

    /** The desktop size changed (connected, or the server resized it after a rotation). */
    fun onDesktopChanged() {
        val dw = desktopWidth
        val dh = desktopHeight
        if (dw == 0 || dh == 0) return
        if (!cursorRestored) {
            cursorRestored = true
            val state = session.viewState
            if (state.cursorX >= 0f) interpreter.setCursor(state.cursorX, state.cursorY) else interpreter.setCursor(dw / 2f, dh / 2f)
        } else if (lastDesktopWidth > 0 && (dw != lastDesktopWidth || dh != lastDesktopHeight)) {
            // Reflowed desktop: keep the cursor at the same relative place.
            interpreter.setCursor(interpreter.cursorX * dw / lastDesktopWidth, interpreter.cursorY * dh / lastDesktopHeight)
        }
        lastDesktopWidth = dw
        lastDesktopHeight = dh
        restoreViewport()
        applyTransform()
    }

    fun zoomTo(preset: ZoomPreset) {
        if (desktopWidth == 0 || width == 0) return
        val fit = fitScale()
        zoom = when (preset) {
            ZoomPreset.FIT -> 1f
            ZoomPreset.ONE_TO_ONE -> 1f / fit
            ZoomPreset.FILL -> max(width.toFloat() / desktopWidth, height.toFloat() / desktopHeight) / fit
        }.coerceIn(minZoom(), MAX_ZOOM)
        val s = scale
        offsetX = interpreter.cursorX * s - width / 2f
        offsetY = interpreter.cursorY * s - visibleHeight / 2f
        clampOffsets()
        applyTransform()
    }

    /** Current magnification in percent of the remote desktop's pixels (100 = one desktop pixel per screen pixel). */
    val zoomPercent: Int get() = (scale * PERCENT).toInt()

    // --- Viewport (used by the gesture interpreter) ---

    override val desktopWidth: Int get() = session.desktop.value?.width ?: 0
    override val desktopHeight: Int get() = session.desktop.value?.height ?: 0
    override val scale: Float get() = fitScale() * effectiveZoom

    private val effectiveZoom: Float get() = if (pictureInPicture) 1f else zoom
    private val visibleHeight: Int get() = max(1, height - if (pictureInPicture) 0 else obscuredBottom)

    override fun toDesktop(viewX: Float, viewY: Float): Vec2 {
        val s = scale
        return Vec2((viewX - originX()) / s, (viewY - originY()) / s)
    }

    override fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        val before = toDesktop(focusX, focusY)
        zoom = (zoom * factor).coerceIn(minZoom(), MAX_ZOOM)
        val s = scale
        offsetX = before.x * s - focusX
        offsetY = before.y * s - focusY
        clampOffsets()
        applyTransform()
    }

    override fun panBy(dx: Float, dy: Float) {
        offsetX -= dx
        offsetY -= dy
        clampOffsets()
        applyTransform()
    }

    override fun ensureVisible(desktopX: Float, desktopY: Float) {
        if (width == 0 || desktopWidth == 0) return
        val s = scale
        val vx = originX() + desktopX * s
        val vy = originY() + desktopY * s
        val margin = EDGE_MARGIN_DP * density
        val bottom = visibleHeight.toFloat()
        val beforeX = offsetX
        val beforeY = offsetY
        if (vx < margin) offsetX -= margin - vx else if (vx > width - margin) offsetX += vx - (width - margin)
        if (vy < margin) offsetY -= margin - vy else if (vy > bottom - margin) offsetY += vy - (bottom - margin)
        if (beforeX != offsetX || beforeY != offsetY) {
            clampOffsets()
            applyTransform()
        }
    }

    // --- Layout and transform ---

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Rotation, split screen, fold: keep the zoom and the desktop point in the middle (saved as fractions).
        restoreViewport()
        applyTransform()
    }

    /** Zoom never goes below "fit" — or below 1:1 when the desktop is smaller than the screen. */
    private fun minZoom(): Float = min(1f, 1f / fitScale())

    private fun fitScale(): Float {
        val dw = desktopWidth
        val dh = desktopHeight
        if (dw == 0 || dh == 0 || width == 0 || height == 0) return 1f
        return min(width.toFloat() / dw, height.toFloat() / dh)
    }

    /** Where desktop (0,0) is drawn: centred while the desktop fits, otherwise scrolled by the offsets. */
    private fun originX(): Float {
        val content = desktopWidth * scale
        return if (content <= width) (width - content) / 2f else -offsetX
    }

    private fun originY(): Float {
        val content = desktopHeight * scale
        val visible = visibleHeight
        // Content taller than the uncovered part (zoomed in, or the keyboard is open): scroll.
        return if (content <= visible) (visible - content) / 2f else -offsetY
    }

    private fun clampOffsets() {
        val s = scale
        offsetX = offsetX.coerceIn(0f, max(0f, desktopWidth * s - width))
        offsetY = offsetY.coerceIn(0f, max(0f, desktopHeight * s - visibleHeight))
    }

    private fun restoreViewport() {
        val dw = desktopWidth
        val dh = desktopHeight
        if (dw == 0 || dh == 0 || width == 0 || height == 0) return
        val state = session.viewState
        zoom = state.zoom.coerceIn(minZoom(), MAX_ZOOM)
        val s = scale
        offsetX = state.centerX * dw * s - width / 2f
        offsetY = state.centerY * dh * s - visibleHeight / 2f
        clampOffsets()
    }

    private fun applyTransform() {
        if (desktopWidth == 0 || desktopHeight == 0 || width == 0 || height == 0) return
        val s = scale
        // Drawn by the session's render thread at screen resolution: sharp at every zoom, nothing re-decoded. The
        // pointer bitmap is drawn at least at half a dp per desktop pixel, so it stays visible when zoomed out.
        session.setViewTransform(ViewTransform(s, originX(), originY(), width, height, max(s, density * CURSOR_MIN_DP_PER_PX)))
        saveState()
        onViewChanged()
    }

    /** The local cursor is drawn by the render thread with the desktop, so moving it never redraws this window. */
    private fun placeCursor(x: Float, y: Float) {
        session.setLocalCursorPosition(x, y)
        saveState()
    }

    private fun saveState() {
        val dw = desktopWidth
        val dh = desktopHeight
        if (dw == 0 || dh == 0 || width == 0 || pictureInPicture) return
        val s = scale
        session.viewState = RdpViewState(
            zoom = zoom,
            centerX = ((offsetX + width / 2f) / s / dw).coerceIn(0f, 1f),
            centerY = ((offsetY + visibleHeight / 2f) / s / dh).coerceIn(0f, 1f),
            cursorX = interpreter.cursorX,
            cursorY = interpreter.cursorY,
        )
    }

    // --- Touch, mouse, stylus ---

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = handleMotion(event)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean = handleMotion(event) || super.onGenericMotionEvent(event)

    override fun onHoverEvent(event: MotionEvent): Boolean = handleMotion(event)

    override fun onCapturedPointerEvent(event: MotionEvent): Boolean {
        if (desktopWidth == 0 || pictureInPicture) return false
        val frame = event.toInputFrame(relative = true) ?: return false
        interpreter.onFrame(frame)
        return true
    }

    private fun handleMotion(event: MotionEvent): Boolean {
        if (desktopWidth == 0 || pictureInPicture) return false
        val frame = event.toInputFrame() ?: return false
        when (frame.action) {
            FrameAction.DOWN -> {
                requestFocus()
                removeCallbacks(longPress)
                if (frame.source == InputSource.TOUCH && interpreter.mode == RdpInputMode.TOUCH) {
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            FrameAction.UP, FrameAction.CANCEL, FrameAction.POINTER_DOWN -> removeCallbacks(longPress)
            else -> Unit
        }
        interpreter.onFrame(frame)
        return true
    }

    /** Relative mouse movement for games and CAD (a physical mouse; released from the toolbar or on focus loss). */
    fun setMouseCapture(enabled: Boolean) {
        if (enabled) {
            requestFocus()
            requestPointerCapture()
        } else {
            releasePointerCapture()
        }
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        onMouseCaptureChanged(hasCapture)
    }

    // --- Keyboard ---

    fun showKeyboard() {
        keyboardRequested = true
        requestFocus()
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return
        imm.restartInput(this)
        imm.showSoftInput(this, 0)
    }

    fun hideKeyboard() {
        keyboardRequested = false
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(windowToken, 0)
        imm.restartInput(this)
    }

    override fun onCheckIsTextEditor(): Boolean = keyboardRequested

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // No autocorrect UI; composition (word prediction, CJK) still works and is sent as differences.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return SessionInputConnection()
    }

    private inner class SessionInputConnection : BaseInputConnection(this, false) {
        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            keyboard.commitText(text)
            return true
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
            keyboard.setComposingText(text)
            return true
        }

        override fun finishComposingText(): Boolean {
            keyboard.finishComposingText()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            keyboard.deleteSurroundingText(beforeLength, afterLength)
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean {
            keyboard.editorAction()
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            handleKey(event)
            return true
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyUp(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        handleKey(event) || super.onKeyMultiple(keyCode, repeatCount, event)

    /**
     * Physical keyboards send every key as a scancode, as it happens (layout handled by the server, real key
     * repeat, shortcuts). Soft-keyboard and injected key events send special keys and shortcuts as scancodes
     * and characters as Unicode text.
     */
    private fun handleKey(event: KeyEvent): Boolean {
        if (pictureInPicture) return false
        val keyCode = event.keyCode
        // A mouse's back (or unhandled right) button must not leave the session.
        if (keyCode == KeyEvent.KEYCODE_BACK) return event.isFromSource(InputDevice.SOURCE_MOUSE)
        if (event.action == KeyEvent.ACTION_MULTIPLE) {
            val characters = event.characters ?: return false
            keyboard.commitText(characters)
            return true
        }
        val down = event.action == KeyEvent.ACTION_DOWN
        val device = event.device
        val physical = device != null && !device.isVirtual && device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        if (physical) {
            val vk = VirtualKeys.fromAndroidHardware(keyCode)
            if (vk != null) {
                keyboard.hardwareKey(vk, down)
                return true
            }
        } else {
            val shortcut = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
            val vk = if (shortcut) VirtualKeys.fromAndroidHardware(keyCode) else VirtualKeys.fromAndroid(keyCode)
            if (vk != null) {
                when {
                    vk in MODIFIER_KEYS -> keyboard.hardwareKey(vk, down)
                    down -> keyboard.softKey(vk, event.modifiers())
                }
                return true
            }
        }
        if (down) {
            val unicode = event.getUnicodeChar(event.metaState)
            if (unicode != 0 && unicode and KeyCharacterMap.COMBINING_ACCENT == 0) {
                keyboard.commitText(String(Character.toChars(unicode)))
                return true
            }
        }
        return false
    }

    /** Nothing may stay pressed on the server once this view stops receiving input. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) releaseInput(keepStickyModifiers = true)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) releaseInput(keepStickyModifiers = true)
    }

    /**
     * Lifts every mouse button and key this view pressed (focus lost, app in the background, PiP). Sticky
     * extra-keys modifiers are only armed locally, so they survive a short focus loss unless cleared too.
     */
    fun releaseInput(keepStickyModifiers: Boolean = false) {
        removeCallbacks(longPress)
        interpreter.reset()
        sender.flush()
        if (keepStickyModifiers) keyboard.releaseHeldKeys() else keyboard.releaseAll()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onDesktopChanged()
    }

    /** Nothing is drawn while the window is hidden (app in the background); the session itself keeps running. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        session.setRenderingPaused(visibility != View.VISIBLE)
    }

    override fun onDetachedFromWindow() {
        releaseInput()
        choreographer.removeFrameCallback(flushCallback)
        flushScheduled = false
        super.onDetachedFromWindow()
    }

    private companion object {
        /** A plain arrow for trackpad mode until the server sent its pointer shape. */
        val DEFAULT_ARROW: PointerShape by lazy {
            val b = createBitmap(ARROW_W, ARROW_H)
            val c = Canvas(b)
            val path = Path().apply {
                moveTo(1f, 1f)
                lineTo(1f, 17f)
                lineTo(5f, 13f)
                lineTo(8f, 20f)
                lineTo(10.5f, 19f)
                lineTo(7.5f, 12f)
                lineTo(13f, 12f)
                close()
            }
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            c.drawPath(
                path,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = ARROW_STROKE
                },
            )
            PointerShape(b, 1, 1)
        }

        const val MAX_ZOOM = 8f
        const val EDGE_MARGIN_DP = 32f
        const val WHEEL_NOTCH = 120f
        const val WHEEL_NOTCH_DP = 40f
        const val CURSOR_MIN_DP_PER_PX = 0.5f
        const val TAP_TIMEOUT_FACTOR = 3
        const val PERCENT = 100f
        const val ARROW_W = 14
        const val ARROW_H = 22
        const val ARROW_STROKE = 1.2f

        val MODIFIER_KEYS = setOf(
            VirtualKeys.LSHIFT, VirtualKeys.RSHIFT, VirtualKeys.LCONTROL, VirtualKeys.RCONTROL,
            VirtualKeys.LMENU, VirtualKeys.RMENU, VirtualKeys.LWIN, VirtualKeys.RWIN,
        )
    }
}
