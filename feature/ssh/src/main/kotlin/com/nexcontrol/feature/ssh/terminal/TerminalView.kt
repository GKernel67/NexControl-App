package com.nexcontrol.feature.ssh.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.ActionMode
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.core.content.res.ResourcesCompat
import com.nexcontrol.protocol.terminal.CellStyle
import com.nexcontrol.protocol.terminal.CursorStyle
import com.nexcontrol.protocol.terminal.KeyEncoder
import com.nexcontrol.protocol.terminal.KeyModifiers
import com.nexcontrol.protocol.terminal.MouseTracking
import com.nexcontrol.protocol.terminal.SearchMatch
import com.nexcontrol.protocol.terminal.TerminalEmulator
import com.nexcontrol.protocol.terminal.TerminalKey
import com.nexcontrol.protocol.terminal.TerminalRow
import com.nexcontrol.protocol.terminal.TerminalSnapshot
import com.nexcontrol.protocol.terminal.TextPosition
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Events from the terminal view to the session layer. */
interface TerminalViewListener {
    /** Bytes to send to the remote host. */
    fun onInput(bytes: ByteArray)

    /** Text typed via keyboard (for local command-line tracking and suggestions). */
    fun onTyped(text: String)

    /** A key that edits the line in ways the local tracker cannot follow (arrows, Tab, …). */
    fun onEditingKey(key: TerminalKey, modifiers: KeyModifiers)

    /** Ctrl+C / Ctrl+U: the current command line was abandoned. */
    fun onLineCancelled()

    fun onGridSizeChanged(columns: Int, rows: Int)
    fun onFontSizeChanged(sp: Float)
    fun onCopy(text: String)
    fun onPasteRequested()

    /** Returns and clears one-shot Ctrl/Alt from the on-screen modifier keys. */
    fun takeStickyModifiers(): KeyModifiers
}

/**
 * Renders a [TerminalEmulator] and turns touch, soft keyboard and hardware keyboard input into
 * terminal input. Supports scrollback, pinch-to-zoom, long-press selection with copy/paste, mouse
 * reporting for full-screen apps, and exposes the visible text to accessibility services.
 */
@SuppressLint("ViewConstructor")
class TerminalView(context: Context, private val listener: TerminalViewListener) : View(context) {

    var emulator: TerminalEmulator? = null
        set(value) {
            field = value
            scrollOffset = 0
            clearSelection()
            notifyGrid(force = true)
            invalidate()
        }

    var colorScheme: TerminalColorScheme = TerminalColorScheme.byId("")
        set(value) {
            field = value
            invalidate()
        }

    var backspaceSendsDelete = true

    var fontSizeSp: Float = DEFAULT_FONT_SP
        set(value) {
            val clamped = value.coerceIn(MIN_FONT_SP, MAX_FONT_SP)
            if (clamped == field) return
            field = clamped
            updateMetrics()
            notifyGrid(force = false)
            invalidate()
        }

    /** Lines scrolled back from the live screen (0 = following output). */
    var scrollOffset = 0
        private set

    var searchMatches: List<SearchMatch> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    var activeMatch: SearchMatch? = null
        set(value) {
            field = value
            value?.let { emulator?.let { e -> scrollOffset = e.scrollOffsetFor(it.line) } }
            invalidate()
        }

    private val regular: Typeface = ResourcesCompat.getFont(context, com.nexcontrol.core.ui.R.font.jetbrains_mono_regular) ?: Typeface.MONOSPACE
    private val bold: Typeface = ResourcesCompat.getFont(context, com.nexcontrol.core.ui.R.font.jetbrains_mono_bold) ?: Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = regular }
    private val fillPaint = Paint()
    private var cellWidth = 1f
    private var cellHeight = 1f
    private var baseline = 0f
    private var columns = 0
    private var rows = 0
    private val runBuffer = CharArray(MAX_RUN)

    private var selectionAnchor: TextPosition? = null
    private var selectionEnd: TextPosition? = null
    private var selecting = false
    private var actionMode: ActionMode? = null
    private var scrollRemainder = 0f

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = context.getString(com.nexcontrol.feature.ssh.R.string.terminal_description)
        updateMetrics()
    }

    // ---------------------------------------------------------------------------------- layout

    private fun updateMetrics() {
        textPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSizeSp, resources.displayMetrics)
        cellWidth = textPaint.measureText("M")
        val fm = textPaint.fontMetrics
        cellHeight = ceil(fm.descent - fm.ascent + LINE_SPACING * textPaint.textSize)
        baseline = -fm.ascent + LINE_SPACING * textPaint.textSize / 2
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        notifyGrid(force = false)
    }

    private fun notifyGrid(force: Boolean) {
        if (width == 0 || height == 0) return
        val c = max(MIN_COLUMNS, floor((width - paddingLeft - paddingRight) / cellWidth).toInt())
        val r = max(MIN_ROWS, floor((height - paddingTop - paddingBottom) / cellHeight).toInt())
        if (force || c != columns || r != rows) {
            columns = c
            rows = r
            listener.onGridSizeChanged(c, r)
        }
    }

    // --------------------------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        val emu = emulator
        val scheme = colorScheme
        // Compose hosts interop views without clipping them; drawColor() would paint the whole host canvas and
        // cover the session tabs and search bar laid out above the terminal.
        canvas.clipRect(0, 0, width, height)
        canvas.drawColor(scheme.background)
        if (emu == null) return
        val snap = emu.snapshot(scrollOffset)
        scrollOffset = snap.scrollOffset
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        for (r in 0 until min(snap.rows, snap.lines.size)) {
            val y = top + r * cellHeight
            val line = snap.lines[r]
            val stable = snap.firstStableLine + r
            drawBackgrounds(canvas, line, left, y, snap)
            drawHighlights(canvas, stable, line.size, left, y)
            drawText(canvas, line, left, y, snap)
        }
        drawCursor(canvas, snap, left, top)
    }

    private fun cellColors(style: Long, reverse: Boolean): Pair<Int, Int> {
        val attrs = CellStyle.attrs(style)
        var fg = colorScheme.resolveForeground(CellStyle.fg(style), attrs and CellStyle.BOLD != 0)
        var bg = colorScheme.resolveBackground(CellStyle.bg(style))
        if ((attrs and CellStyle.INVERSE != 0) != reverse) {
            val t = fg
            fg = bg
            bg = t
        }
        if (attrs and CellStyle.DIM != 0) fg = (fg and RGB_MASK) or DIM_ALPHA
        return fg to bg
    }

    private fun drawBackgrounds(canvas: Canvas, line: TerminalRow, left: Float, y: Float, snap: TerminalSnapshot) {
        var c = 0
        while (c < line.size) {
            val bg = cellColors(line.styles[c], snap.reverseVideo).second
            var end = c + 1
            while (end < line.size && cellColors(line.styles[end], snap.reverseVideo).second == bg) end++
            if (bg != colorScheme.background || snap.reverseVideo) {
                fillPaint.color = bg
                canvas.drawRect(left + c * cellWidth, y, left + end * cellWidth, y + cellHeight, fillPaint)
            }
            c = end
        }
    }

    private fun drawHighlights(canvas: Canvas, stableLine: Long, size: Int, left: Float, y: Float) {
        selectionRangeOn(stableLine, size)?.let { (from, to) ->
            fillPaint.color = colorScheme.selection
            canvas.drawRect(left + from * cellWidth, y, left + to * cellWidth, y + cellHeight, fillPaint)
        }
        for (m in searchMatches) {
            if (m.line != stableLine) continue
            fillPaint.color = if (m == activeMatch) colorScheme.cursor else colorScheme.searchMatch
            canvas.drawRect(left + m.startColumn * cellWidth, y, left + m.endColumnExclusive * cellWidth, y + cellHeight, fillPaint)
        }
    }

    private fun drawText(canvas: Canvas, line: TerminalRow, left: Float, y: Float, snap: TerminalSnapshot) {
        var c = 0
        while (c < line.size) {
            val cp = line.codePoints[c]
            if (cp <= 0) {
                c++
                continue
            }
            val style = line.styles[c]
            val attrs = CellStyle.attrs(style)
            if (attrs and CellStyle.INVISIBLE != 0) {
                c++
                continue
            }
            applyPaint(style, snap.reverseVideo)
            val marks = line.combining?.get(c)
            if (isSimple(cp) && marks == null) {
                // Batch consecutive simple glyphs with identical style: one draw call per run.
                var n = 0
                var end = c
                while (end < line.size && n < MAX_RUN && line.styles[end] == style && isSimple(line.codePoints[end]) && line.combining?.get(end) == null) {
                    runBuffer[n++] = line.codePoints[end].toChar()
                    end++
                }
                canvas.drawText(runBuffer, 0, n, left + c * cellWidth, y + baseline, textPaint)
                c = end
            } else {
                val text = String(Character.toChars(cp)) + (marks ?: "")
                val wide = c + 1 < line.size && line.codePoints[c + 1] == TerminalRow.WIDE_TAIL
                val slot = if (wide) 2 * cellWidth else cellWidth
                val measured = textPaint.measureText(text)
                // Centre glyphs from fallback fonts in their cells; shrink ones that would overflow.
                val scale = if (measured > slot) slot / measured else 1f
                val oldScale = textPaint.textScaleX
                textPaint.textScaleX = oldScale * scale
                val x = left + c * cellWidth + (slot - measured * scale) / 2
                canvas.drawText(text, x, y + baseline, textPaint)
                textPaint.textScaleX = oldScale
                c += if (wide) 2 else 1
            }
        }
    }

    private fun applyPaint(style: Long, reverse: Boolean) {
        val attrs = CellStyle.attrs(style)
        textPaint.color = cellColors(style, reverse).first
        textPaint.typeface = if (attrs and CellStyle.BOLD != 0) bold else regular
        textPaint.textSkewX = if (attrs and CellStyle.ITALIC != 0) ITALIC_SKEW else 0f
        textPaint.isUnderlineText = attrs and (CellStyle.UNDERLINE or CellStyle.DOUBLE_UNDERLINE) != 0
        textPaint.isStrikeThruText = attrs and CellStyle.STRIKETHROUGH != 0
    }

    private fun drawCursor(canvas: Canvas, snap: TerminalSnapshot, left: Float, top: Float) {
        if (snap.cursorRow < 0 || snap.cursorRow >= snap.lines.size) return
        val x = left + snap.cursorColumn * cellWidth
        val y = top + snap.cursorRow * cellHeight
        fillPaint.color = colorScheme.cursor
        when {
            !hasFocus() -> {
                fillPaint.style = Paint.Style.STROKE
                fillPaint.strokeWidth = CURSOR_STROKE
                canvas.drawRect(x, y, x + cellWidth, y + cellHeight, fillPaint)
                fillPaint.style = Paint.Style.FILL
            }
            snap.cursorStyle == CursorStyle.UNDERLINE ->
                canvas.drawRect(x, y + cellHeight - CURSOR_THICKNESS, x + cellWidth, y + cellHeight, fillPaint)
            snap.cursorStyle == CursorStyle.BAR -> canvas.drawRect(x, y, x + CURSOR_THICKNESS, y + cellHeight, fillPaint)
            else -> {
                canvas.drawRect(x, y, x + cellWidth, y + cellHeight, fillPaint)
                val line = snap.lines[snap.cursorRow]
                val cp = line.codePoints.getOrNull(snap.cursorColumn) ?: 0
                if (cp > 0) {
                    applyPaint(line.styles[snap.cursorColumn], snap.reverseVideo)
                    textPaint.color = colorScheme.background
                    canvas.drawText(String(Character.toChars(cp)), x, y + baseline, textPaint)
                }
            }
        }
    }

    private fun isSimple(cp: Int) = cp in SIMPLE_START..SIMPLE_END

    // ------------------------------------------------------------------------------- selection

    private fun selectionRangeOn(stableLine: Long, size: Int): Pair<Int, Int>? {
        val a = selectionAnchor ?: return null
        val b = selectionEnd ?: return null
        val (start, end) = if (a <= b) a to b else b to a
        if (stableLine < start.line || stableLine > end.line) return null
        val from = if (stableLine == start.line) start.column else 0
        val to = if (stableLine == end.line) end.column + 1 else size
        return from to min(to, size)
    }

    private fun positionAt(x: Float, y: Float): TextPosition? {
        val emu = emulator ?: return null
        val snap = emu.snapshot(scrollOffset)
        val row = ((y - paddingTop) / cellHeight).toInt().coerceIn(0, snap.rows - 1)
        val col = ((x - paddingLeft) / cellWidth).toInt().coerceIn(0, snap.columns - 1)
        return TextPosition(snap.firstStableLine + row, col)
    }

    fun clearSelection() {
        selectionAnchor = null
        selectionEnd = null
        selecting = false
        actionMode?.finish()
        actionMode = null
        invalidate()
    }

    fun selectAll() {
        val emu = emulator ?: return
        val snap = emu.snapshot(0)
        selectionAnchor = TextPosition(snap.firstStableLine - snap.scrollbackSize, 0)
        selectionEnd = TextPosition(snap.firstStableLine + snap.rows - 1, snap.columns - 1)
        invalidate()
        showSelectionActions()
    }

    fun selectedText(): String? {
        val emu = emulator ?: return null
        val a = selectionAnchor ?: return null
        val b = selectionEnd ?: return null
        val (start, end) = if (a <= b) a to b else b to a
        return emu.textBetween(start, TextPosition(end.line, end.column + 1)).trimEnd()
    }

    private fun selectWordAt(pos: TextPosition) {
        selectionAnchor = pos
        selectionEnd = pos
        val emu = emulator ?: return
        val snap = emu.snapshot(scrollOffset)
        val row = (pos.line - snap.firstStableLine).toInt()
        val line = snap.lines.getOrNull(row) ?: return
        fun isWord(c: Int) = line.codePoints[c].let { it > 0 && !Character.isWhitespace(it) }
        if (!isWord(pos.column)) return
        var s = pos.column
        var e = pos.column
        while (s > 0 && isWord(s - 1)) s--
        while (e < line.size - 1 && isWord(e + 1)) e++
        selectionAnchor = TextPosition(pos.line, s)
        selectionEnd = TextPosition(pos.line, e)
    }

    private fun showSelectionActions() {
        actionMode?.finish()
        actionMode = startActionMode(
            object : ActionMode.Callback2() {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                    menu.add(Menu.NONE, MENU_COPY, 0, android.R.string.copy)
                    menu.add(Menu.NONE, MENU_PASTE, 1, android.R.string.paste)
                    menu.add(Menu.NONE, MENU_SELECT_ALL, 2, android.R.string.selectAll)
                    return true
                }

                override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

                override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                    when (item.itemId) {
                        MENU_COPY -> selectedText()?.let(listener::onCopy)
                        MENU_PASTE -> listener.onPasteRequested()
                        MENU_SELECT_ALL -> {
                            selectAll()
                            return true
                        }
                    }
                    clearSelection()
                    return true
                }

                override fun onDestroyActionMode(mode: ActionMode) {
                    actionMode = null
                }

                override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
                    val end = selectionEnd
                    val snap = emulator?.snapshot(scrollOffset)
                    if (end == null || snap == null) {
                        outRect.set(0, 0, width, height / 2)
                        return
                    }
                    val row = (end.line - snap.firstStableLine).toInt().coerceIn(0, snap.rows - 1)
                    val x = (paddingLeft + end.column * cellWidth).toInt()
                    val y = (paddingTop + row * cellHeight).toInt()
                    outRect.set(x, y, x + cellWidth.toInt(), y + cellHeight.toInt())
                }
            },
            ActionMode.TYPE_FLOATING,
        )
    }

    // ---------------------------------------------------------------------------------- touch

    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (selectionAnchor != null) {
                    clearSelection()
                    return true
                }
                val emu = emulator
                if (emu != null && emu.mouseTracking != MouseTracking.OFF && scrollOffset == 0) {
                    positionAt(e.x, e.y)?.let { pos ->
                        val row = (pos.line - emu.snapshot(0).firstStableLine).toInt()
                        sendMouse(KeyEncoder.MouseButton.LEFT, pos.column, row, pressed = true)
                        sendMouse(KeyEncoder.MouseButton.LEFT, pos.column, row, pressed = false)
                    }
                }
                showKeyboard()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                val pos = positionAt(e.x, e.y) ?: return
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                selecting = true
                selectWordAt(pos)
                invalidate()
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (selecting || scaling) return false
                scrollRemainder += distanceY
                val lines = (scrollRemainder / cellHeight).toInt()
                if (lines != 0) {
                    scrollRemainder -= lines * cellHeight
                    scrollLines(lines)
                }
                return true
            }
        },
    )

    private var scaling = false
    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scaling = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val newSize = (fontSizeSp * detector.scaleFactor).coerceIn(MIN_FONT_SP, MAX_FONT_SP)
                if ((newSize - fontSizeSp).let { it > FONT_STEP || it < -FONT_STEP }) {
                    fontSizeSp = (newSize * 2).roundToInt() / 2f
                    listener.onFontSizeChanged(fontSizeSp)
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                scaling = false
            }
        },
    )

    /**
     * Positive [lines] moves towards newer output. In full-screen apps (alternate screen) the
     * gesture is forwarded as mouse wheel or arrow keys, which is what pagers and editors expect.
     */
    private fun scrollLines(lines: Int) {
        val emu = emulator ?: return
        if (emu.isAlternateScreen) {
            val down = lines > 0
            repeat(kotlin.math.abs(lines)) {
                if (emu.mouseTracking != MouseTracking.OFF) {
                    sendMouse(if (down) KeyEncoder.MouseButton.WHEEL_DOWN else KeyEncoder.MouseButton.WHEEL_UP, columns / 2, rows / 2, pressed = true)
                } else {
                    listener.onInput(KeyEncoder.encode(if (down) TerminalKey.DOWN else TerminalKey.UP, applicationCursor = emu.applicationCursorKeys))
                }
            }
            return
        }
        scrollOffset = (scrollOffset - lines).coerceAtLeast(0)
        invalidate()
    }

    fun scrollToBottom() {
        scrollOffset = 0
        invalidate()
    }

    private fun sendMouse(button: KeyEncoder.MouseButton, col: Int, row: Int, pressed: Boolean) {
        val emu = emulator ?: return
        listener.onInput(KeyEncoder.encodeMouse(button, col, row, pressed, motion = false, sgr = emu.sgrMouse))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (selecting && event.actionMasked == MotionEvent.ACTION_MOVE) {
            positionAt(event.x, event.y)?.let {
                selectionEnd = it
                invalidate()
            }
            return true
        }
        if (selecting && event.actionMasked == MotionEvent.ACTION_UP) {
            selecting = false
            showSelectionActions()
            return true
        }
        return gestures.onTouchEvent(event) || super.onTouchEvent(event)
    }

    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    // ------------------------------------------------------------------------------- keyboard

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // Visible-password text without suggestions: keyboards don't autocorrect commands or learn them.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        return TerminalInputConnection(this)
    }

    internal fun onImeText(text: String) {
        val sticky = listener.takeStickyModifiers()
        val normalized = text.replace('\n', '\r')
        if (sticky.ctrl || sticky.alt) {
            normalized.codePoints().forEach { cp -> sendChar(cp, sticky) }
        } else {
            listener.onInput(normalized.toByteArray(Charsets.UTF_8))
            listener.onTyped(normalized)
        }
        onUserInput()
    }

    internal fun sendBackspaceFromIme() = sendKey(TerminalKey.BACKSPACE, listener.takeStickyModifiers())

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = handleKey(keyCode, event) || super.onKeyDown(keyCode, event)

    /** Handles hardware and IME key events. Returns true when consumed. */
    internal fun handleKey(keyCode: Int, event: KeyEvent): Boolean {
        val sticky = listener.takeStickyModifiers()
        val mods = KeyModifiers(
            ctrl = event.isCtrlPressed || sticky.ctrl,
            alt = event.isAltPressed || sticky.alt,
            shift = event.isShiftPressed,
        )
        // Terminal-convention clipboard shortcuts for hardware keyboards.
        if (event.isCtrlPressed && event.isShiftPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_C -> {
                    selectedText()?.let(listener::onCopy)
                    return true
                }
                KeyEvent.KEYCODE_V -> {
                    listener.onPasteRequested()
                    return true
                }
            }
        }
        val key = KEY_MAP[keyCode]
        if (key != null) {
            sendKey(key, mods)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val unicode = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv())
        if (unicode > 0) {
            sendChar(unicode, mods)
            return true
        }
        return false
    }

    fun sendKey(key: TerminalKey, modifiers: KeyModifiers) {
        val emu = emulator ?: return
        listener.onInput(KeyEncoder.encode(key, modifiers, emu.applicationCursorKeys, backspaceSendsDelete))
        when (key) {
            TerminalKey.BACKSPACE -> listener.onTyped("\u007f")
            TerminalKey.ENTER -> listener.onTyped("\r")
            else -> listener.onEditingKey(key, modifiers)
        }
        onUserInput()
    }

    fun sendChar(codePoint: Int, modifiers: KeyModifiers) {
        listener.onInput(KeyEncoder.encodeChar(codePoint, modifiers))
        if (modifiers.ctrl && (codePoint == 'c'.code || codePoint == 'C'.code || codePoint == 'u'.code || codePoint == 'U'.code)) {
            listener.onLineCancelled()
        } else if (modifiers.ctrl || modifiers.alt) {
            listener.onEditingKey(TerminalKey.ESCAPE, modifiers)
        } else {
            listener.onTyped(String(Character.toChars(codePoint)))
        }
        onUserInput()
    }

    private fun onUserInput() {
        if (scrollOffset != 0) scrollToBottom()
        if (selectionAnchor != null) clearSelection()
    }

    // -------------------------------------------------------------------------- accessibility

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.EditText"
        info.isEditable = true
        info.text = emulator?.snapshot(scrollOffset)?.lines?.joinToString("\n") { it.text() }?.trimEnd()
    }

    companion object {
        const val DEFAULT_FONT_SP = 13f
        const val MIN_FONT_SP = 8f
        const val MAX_FONT_SP = 32f
        private const val FONT_STEP = 0.5f
        private const val LINE_SPACING = 0.15f
        private const val MIN_COLUMNS = 10
        private const val MIN_ROWS = 4
        private const val MAX_RUN = 256
        private const val SIMPLE_START = 0x20
        private const val SIMPLE_END = 0x7E
        private const val ITALIC_SKEW = -0.22f
        private const val CURSOR_THICKNESS = 4f
        private const val CURSOR_STROKE = 2f
        private const val RGB_MASK = 0x00FFFFFF
        private const val DIM_ALPHA = 0x99000000.toInt()
        private const val MENU_COPY = 1
        private const val MENU_PASTE = 2
        private const val MENU_SELECT_ALL = 3

        private val KEY_MAP = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to TerminalKey.UP,
            KeyEvent.KEYCODE_DPAD_DOWN to TerminalKey.DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT to TerminalKey.LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to TerminalKey.RIGHT,
            KeyEvent.KEYCODE_MOVE_HOME to TerminalKey.HOME,
            KeyEvent.KEYCODE_MOVE_END to TerminalKey.END,
            KeyEvent.KEYCODE_PAGE_UP to TerminalKey.PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN to TerminalKey.PAGE_DOWN,
            KeyEvent.KEYCODE_INSERT to TerminalKey.INSERT,
            KeyEvent.KEYCODE_FORWARD_DEL to TerminalKey.DELETE,
            KeyEvent.KEYCODE_DEL to TerminalKey.BACKSPACE,
            KeyEvent.KEYCODE_TAB to TerminalKey.TAB,
            KeyEvent.KEYCODE_ESCAPE to TerminalKey.ESCAPE,
            KeyEvent.KEYCODE_ENTER to TerminalKey.ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER to TerminalKey.ENTER,
            KeyEvent.KEYCODE_F1 to TerminalKey.F1, KeyEvent.KEYCODE_F2 to TerminalKey.F2, KeyEvent.KEYCODE_F3 to TerminalKey.F3,
            KeyEvent.KEYCODE_F4 to TerminalKey.F4, KeyEvent.KEYCODE_F5 to TerminalKey.F5, KeyEvent.KEYCODE_F6 to TerminalKey.F6,
            KeyEvent.KEYCODE_F7 to TerminalKey.F7, KeyEvent.KEYCODE_F8 to TerminalKey.F8, KeyEvent.KEYCODE_F9 to TerminalKey.F9,
            KeyEvent.KEYCODE_F10 to TerminalKey.F10, KeyEvent.KEYCODE_F11 to TerminalKey.F11, KeyEvent.KEYCODE_F12 to TerminalKey.F12,
        )
    }
}
