package com.nexcontrol.protocol.terminal

import java.nio.charset.StandardCharsets

/**
 * An xterm-compatible terminal emulator (the subset used by modern Linux/BSD software: shells,
 * vim, nano, less, htop, tmux, mc). It is UI-agnostic and thread-safe: bytes from the network are
 * fed with [feed]; the UI reads [snapshot]s. Replies the terminal must send back to the host (device
 * attributes, cursor position reports) go to [respond].
 *
 * Supported: cursor movement and scroll regions, insert/delete, erase with background colour,
 * auto-wrap with deferred wrap, tab stops, origin mode, alternate screen (47/1047/1049), SGR with
 * 16/256/truecolor and colon sub-parameters, DEC special graphics, bracketed paste, application
 * cursor/keypad modes, mouse tracking modes (1000/1002/1003 + SGR 1006), cursor shapes, OSC 0/2
 * titles and OSC 7 working directory. OSC 52 clipboard writes are deliberately ignored: a remote
 * host must not be able to silently change the device clipboard.
 */
class TerminalEmulator(
    columns: Int,
    rows: Int,
    scrollbackLines: Int = DEFAULT_SCROLLBACK,
    private val respond: (ByteArray) -> Unit = {},
) {
    private val lock = Any()
    private val main = ScreenBuffer(columns.coerceAtLeast(1), rows.coerceAtLeast(1), scrollbackLines)
    private val alternate = ScreenBuffer(columns.coerceAtLeast(1), rows.coerceAtLeast(1), 0)
    private var screen = main
    private val parser = VtParser(Handler())

    val columns: Int get() = synchronized(lock) { screen.columns }
    val rows: Int get() = synchronized(lock) { screen.rows }

    // Cursor and rendition state.
    private var cursorRow = 0
    private var cursorCol = 0
    private var pendingWrap = false
    private var style = CellStyle.DEFAULT
    private var scrollTop = 0
    private var scrollBottom = rows.coerceAtLeast(1) - 1
    private var tabStops = BooleanArray(columns.coerceAtLeast(1)) { it % TAB_WIDTH == 0 }

    // Character sets: G0/G1 can be ASCII or DEC special graphics; SO/SI select G1/G0.
    private var g0Graphics = false
    private var g1Graphics = false
    private var shiftOut = false

    private class SavedCursor(
        val row: Int,
        val col: Int,
        val style: Long,
        val pendingWrap: Boolean,
        val originMode: Boolean,
        val g0: Boolean,
        val g1: Boolean,
        val shiftOut: Boolean,
    )

    private var savedMain: SavedCursor? = null
    private var savedAlt: SavedCursor? = null

    // Modes.
    var applicationCursorKeys = false
        private set
    var applicationKeypad = false
        private set
    var bracketedPaste = false
        private set
    var mouseTracking = MouseTracking.OFF
        private set
    var sgrMouse = false
        private set
    var focusReporting = false
        private set
    private var autoWrap = true
    private var originMode = false
    private var insertMode = false
    private var newLineMode = false
    private var cursorVisible = true
    private var reverseVideo = false
    private var cursorStyle = CursorStyle.BLOCK

    @Volatile
    var title: String = ""
        private set

    /** Last directory reported via OSC 7 (`file://host/path`), used for contextual suggestions. */
    @Volatile
    var workingDirectory: String? = null
        private set

    /** Incremented on every change; cheap for UIs to poll or observe. */
    @Volatile
    var version: Long = 0
        private set

    var onBell: (() -> Unit)? = null
    var onTitleChanged: ((String) -> Unit)? = null

    val isAlternateScreen: Boolean get() = synchronized(lock) { screen === alternate }

    fun feed(data: ByteArray, offset: Int = 0, length: Int = data.size) {
        synchronized(lock) {
            parser.feed(data, offset, length)
            version++
        }
    }

    fun feed(text: String) = feed(text.toByteArray(StandardCharsets.UTF_8))

    fun resize(columns: Int, rows: Int) {
        val c = columns.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        val r = rows.coerceIn(MIN_ROWS, MAX_ROWS)
        synchronized(lock) {
            if (c == screen.columns && r == screen.rows) return
            val shiftMain = main.resize(c, r, if (screen === main) cursorRow else 0)
            alternate.resize(c, r, if (screen === alternate) cursorRow else 0)
            if (screen === main) cursorRow += shiftMain
            cursorRow = cursorRow.coerceIn(0, r - 1)
            cursorCol = cursorCol.coerceIn(0, c - 1)
            pendingWrap = false
            scrollTop = 0
            scrollBottom = r - 1
            tabStops = BooleanArray(c) { it % TAB_WIDTH == 0 }
            version++
        }
    }

    /** Clears the screen and scrollback (user action, not a host request). */
    fun clearScreenAndScrollback() {
        synchronized(lock) {
            screen.clear(CellStyle.eraseStyle(style))
            main.clearScrollback()
            cursorRow = 0
            cursorCol = 0
            pendingWrap = false
            version++
        }
    }

    fun snapshot(scrollOffset: Int = 0): TerminalSnapshot = synchronized(lock) {
        val back = if (screen === main) main.scrollback.size else 0
        val offset = scrollOffset.coerceIn(0, back)
        val lines = ArrayList<TerminalRow>(screen.rows)
        val firstAbsolute = back - offset
        for (i in 0 until screen.rows) lines += absoluteRow(firstAbsolute + i).copy()
        val cursorLine = cursorRow + offset
        TerminalSnapshot(
            columns = screen.columns,
            rows = screen.rows,
            lines = lines,
            cursorRow = if (cursorVisible && cursorLine < screen.rows) cursorLine else -1,
            cursorColumn = cursorCol,
            cursorStyle = cursorStyle,
            scrollbackSize = back,
            scrollOffset = offset,
            firstStableLine = stableBase() + firstAbsolute,
            reverseVideo = reverseVideo,
            title = title,
        )
    }

    /** Text between two stable positions (inclusive start, exclusive end column). */
    fun textBetween(start: TextPosition, end: TextPosition): String = synchronized(lock) {
        val (from, to) = if (start <= end) start to end else end to start
        val base = stableBase()
        val total = totalLines()
        val sb = StringBuilder()
        var line = from.line
        while (line <= to.line) {
            val abs = (line - base).toInt()
            if (abs in 0 until total) {
                val row = absoluteRow(abs)
                val startCol = if (line == from.line) from.column else 0
                val endCol = if (line == to.line) to.column else row.size
                val trim = line != to.line || endCol >= row.size
                sb.append(row.text(startCol, endCol, trimEnd = trim))
                if (line != to.line && !row.wrapped) sb.append('\n')
            }
            line++
        }
        sb.toString()
    }

    /** Full scrollback + screen as text (for "copy all" / export). */
    fun transcript(): String = synchronized(lock) {
        val base = stableBase()
        textBetween(TextPosition(base, 0), TextPosition(base + totalLines() - 1, screen.columns))
    }.trimEnd()

    /** Case-insensitive search across scrollback and screen, newest last. */
    fun search(query: String, maxResults: Int = MAX_SEARCH_RESULTS): List<SearchMatch> {
        if (query.isEmpty()) return emptyList()
        val needle = query.lowercase()
        return synchronized(lock) {
            val base = stableBase()
            val results = ArrayList<SearchMatch>()
            for (abs in 0 until totalLines()) {
                val row = absoluteRow(abs)
                val (text, columnOf) = rowTextWithColumns(row)
                var index = text.indexOf(needle)
                while (index >= 0 && results.size < maxResults) {
                    val endIndex = index + needle.length
                    val endCol = if (endIndex < columnOf.size) columnOf[endIndex] else row.size
                    results += SearchMatch(base + abs, columnOf[index], endCol)
                    index = text.indexOf(needle, index + 1)
                }
                if (results.size >= maxResults) break
            }
            results
        }
    }

    /** Scroll offset that brings stable [line] into view (centred where possible). */
    fun scrollOffsetFor(line: Long): Int = synchronized(lock) {
        val back = if (screen === main) main.scrollback.size else 0
        val abs = (line - stableBase()).toInt()
        (back - abs + screen.rows / 2).coerceIn(0, back)
    }

    private fun rowTextWithColumns(row: TerminalRow): Pair<String, IntArray> {
        val sb = StringBuilder()
        val cols = ArrayList<Int>(row.size)
        for (c in 0 until row.size) {
            val cp = row.codePoints[c]
            if (cp == TerminalRow.WIDE_TAIL) continue
            val s = if (cp == 0) " " else String(Character.toChars(cp))
            sb.append(s.lowercase())
            repeat(s.lowercase().length) { cols += c }
        }
        return sb.toString() to cols.toIntArray()
    }

    private fun stableBase(): Long = if (screen === main) main.droppedLines else 0L
    private fun totalLines(): Int = (if (screen === main) main.scrollback.size else 0) + screen.rows

    private fun absoluteRow(index: Int): TerminalRow {
        val back = if (screen === main) main.scrollback.size else 0
        return if (index < back) main.scrollback[index] else screen[index - back]
    }

    // ---------------------------------------------------------------------------------------------
    // Core operations (called with the lock held, from the parser).

    private val cols get() = screen.columns
    private val rowCount get() = screen.rows
    private val eraseStyle get() = CellStyle.eraseStyle(style)

    /** Last graphic character printed, for REP (CSI b). */
    private var lastGraphic = 0

    private fun printCodePoint(codePoint: Int) {
        lastGraphic = codePoint
        var cp = codePoint
        val graphics = if (shiftOut) g1Graphics else g0Graphics
        if (graphics && cp in DEC_GRAPHICS_START..DEC_GRAPHICS_END) cp = DEC_GRAPHICS[cp - DEC_GRAPHICS_START]
        val width = CharWidth.of(cp)
        if (width == 0) {
            attachCombining(cp)
            return
        }
        if (pendingWrap) {
            if (autoWrap) {
                screen[cursorRow].wrapped = true
                cursorCol = 0
                lineFeed()
            }
            pendingWrap = false
        }
        if (width == 2 && cursorCol == cols - 1) {
            if (!autoWrap) return
            screen[cursorRow].set(cursorCol, 0, eraseStyle)
            screen[cursorRow].wrapped = true
            cursorCol = 0
            lineFeed()
        }
        val row = screen[cursorRow]
        if (insertMode) row.insertCells(cursorCol, width, eraseStyle)
        clearWideAt(row, cursorCol)
        if (width == 2) clearWideAt(row, cursorCol + 1)
        row.set(cursorCol, cp, style)
        if (width == 2) row.set(cursorCol + 1, TerminalRow.WIDE_TAIL, style)
        if (cursorCol + width >= cols) {
            cursorCol = cols - 1
            pendingWrap = autoWrap
        } else {
            cursorCol += width
        }
    }

    /** Overwriting either half of a wide character blanks the other half. */
    private fun clearWideAt(row: TerminalRow, col: Int) {
        if (col >= row.size) return
        val cp = row.codePoints[col]
        if (cp == TerminalRow.WIDE_TAIL && col > 0) row.set(col - 1, 0, row.styles[col - 1])
        if (cp > 0 && col + 1 < row.size && row.codePoints[col + 1] == TerminalRow.WIDE_TAIL) {
            row.set(col + 1, 0, row.styles[col + 1])
        }
    }

    private fun attachCombining(cp: Int) {
        val row = screen[cursorRow]
        var col = if (pendingWrap) cursorCol else cursorCol - 1
        if (col < 0) return
        if (row.codePoints[col] == TerminalRow.WIDE_TAIL && col > 0) col--
        if (row.codePoints[col] != 0) row.appendCombining(col, cp)
    }

    private fun lineFeed() {
        if (cursorRow == scrollBottom) {
            screen.scrollUp(scrollTop, scrollBottom, 1, eraseStyle)
        } else if (cursorRow < rowCount - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        if (cursorRow == scrollTop) {
            screen.scrollDown(scrollTop, scrollBottom, 1, eraseStyle)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun carriageReturn() {
        cursorCol = 0
        pendingWrap = false
    }

    private fun moveCursor(row: Int, col: Int) {
        val top = if (originMode) scrollTop else 0
        val bottom = if (originMode) scrollBottom else rowCount - 1
        cursorRow = (top + row).coerceIn(top, bottom)
        cursorCol = col.coerceIn(0, cols - 1)
        pendingWrap = false
    }

    private fun moveRelative(dRow: Int, dCol: Int) {
        // Vertical movement stops at the scroll margins when starting inside them.
        val top = if (cursorRow >= scrollTop) scrollTop else 0
        val bottom = if (cursorRow <= scrollBottom) scrollBottom else rowCount - 1
        cursorRow = (cursorRow + dRow).coerceIn(top, bottom)
        cursorCol = (cursorCol + dCol).coerceIn(0, cols - 1)
        pendingWrap = false
    }

    private fun tab(count: Int) {
        repeat(count) {
            var c = cursorCol + 1
            while (c < cols - 1 && !tabStops[c]) c++
            cursorCol = c.coerceAtMost(cols - 1)
        }
        pendingWrap = false
    }

    private fun backTab(count: Int) {
        repeat(count) {
            var c = cursorCol - 1
            while (c > 0 && !tabStops[c]) c--
            cursorCol = c.coerceAtLeast(0)
        }
        pendingWrap = false
    }

    private fun eraseInDisplay(mode: Int) {
        when (mode) {
            0 -> {
                screen[cursorRow].clear(cursorCol, cols, eraseStyle)
                for (r in cursorRow + 1 until rowCount) screen[r].clearAll(eraseStyle)
            }
            1 -> {
                for (r in 0 until cursorRow) screen[r].clearAll(eraseStyle)
                screen[cursorRow].clear(0, cursorCol + 1, eraseStyle)
            }
            2 -> screen.clear(eraseStyle)
            3 -> if (screen === main) main.clearScrollback()
        }
        pendingWrap = false
    }

    private fun eraseInLine(mode: Int) {
        val row = screen[cursorRow]
        when (mode) {
            0 -> row.clear(cursorCol, cols, eraseStyle)
            1 -> row.clear(0, cursorCol + 1, eraseStyle)
            2 -> row.clear(0, cols, eraseStyle)
        }
        if (mode != 1) row.wrapped = false
        pendingWrap = false
    }

    private fun insertLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        screen.scrollDown(cursorRow, scrollBottom, count, eraseStyle)
        cursorCol = 0
        pendingWrap = false
    }

    private fun deleteLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        screen.scrollUpWithin(cursorRow, scrollBottom, count, eraseStyle)
        cursorCol = 0
        pendingWrap = false
    }

    private fun ScreenBuffer.scrollUpWithin(top: Int, bottom: Int, count: Int, erase: Long) {
        // Deleting lines never feeds scrollback, even at the top of the screen.
        val n = count.coerceAtMost(bottom - top + 1)
        repeat(n) {
            val removed = lines.removeAt(top)
            removed.clearAll(erase)
            lines.add(bottom, removed)
        }
    }

    private fun setScrollRegion(top: Int, bottom: Int) {
        val t = (top - 1).coerceAtLeast(0)
        val b = (bottom - 1).coerceAtMost(rowCount - 1)
        if (t < b) {
            scrollTop = t
            scrollBottom = b
            moveCursor(0, 0)
        }
    }

    private fun saveCursor() {
        val saved = SavedCursor(cursorRow, cursorCol, style, pendingWrap, originMode, g0Graphics, g1Graphics, shiftOut)
        if (screen === main) savedMain = saved else savedAlt = saved
    }

    private fun restoreCursor() {
        val saved = (if (screen === main) savedMain else savedAlt)
        if (saved == null) {
            cursorRow = 0
            cursorCol = 0
            style = CellStyle.DEFAULT
            pendingWrap = false
            return
        }
        cursorRow = saved.row.coerceIn(0, rowCount - 1)
        cursorCol = saved.col.coerceIn(0, cols - 1)
        style = saved.style
        pendingWrap = saved.pendingWrap
        originMode = saved.originMode
        g0Graphics = saved.g0
        g1Graphics = saved.g1
        shiftOut = saved.shiftOut
    }

    private fun switchScreen(alternateScreen: Boolean, clear: Boolean) {
        val target = if (alternateScreen) alternate else main
        if (target === screen) return
        screen = target
        if (clear) screen.clear(eraseStyle)
        scrollTop = 0
        scrollBottom = rowCount - 1
        pendingWrap = false
    }

    private fun fullReset() {
        screen = main
        main.clear(CellStyle.DEFAULT)
        main.clearScrollback()
        alternate.clear(CellStyle.DEFAULT)
        softReset()
        cursorRow = 0
        cursorCol = 0
        reverseVideo = false
        title = ""
        tabStops = BooleanArray(cols) { it % TAB_WIDTH == 0 }
        mouseTracking = MouseTracking.OFF
        sgrMouse = false
        focusReporting = false
        bracketedPaste = false
    }

    private fun softReset() {
        style = CellStyle.DEFAULT
        pendingWrap = false
        autoWrap = true
        originMode = false
        insertMode = false
        newLineMode = false
        cursorVisible = true
        applicationCursorKeys = false
        applicationKeypad = false
        scrollTop = 0
        scrollBottom = rowCount - 1
        g0Graphics = false
        g1Graphics = false
        shiftOut = false
        cursorStyle = CursorStyle.BLOCK
        savedMain = null
        savedAlt = null
    }

    private fun reply(text: String) = respond(text.toByteArray(StandardCharsets.US_ASCII))

    // ---------------------------------------------------------------------------------------------

    private inner class Handler : VtHandler {
        override fun print(codePoint: Int) = printCodePoint(codePoint)

        override fun execute(control: Int) {
            when (control) {
                0x07 -> onBell?.invoke()
                0x08 -> {
                    pendingWrap = false
                    if (cursorCol > 0) cursorCol--
                }
                0x09 -> tab(1)
                0x0A, 0x0B, 0x0C -> {
                    lineFeed()
                    if (newLineMode) carriageReturn()
                    pendingWrap = false
                }
                0x0D -> carriageReturn()
                0x0E -> shiftOut = true
                0x0F -> shiftOut = false
            }
        }

        override fun escDispatch(intermediates: String, final: Char) {
            when (intermediates) {
                "" -> when (final) {
                    '7' -> saveCursor()
                    '8' -> restoreCursor()
                    'D' -> lineFeed()
                    'E' -> {
                        carriageReturn()
                        lineFeed()
                    }
                    'H' -> tabStops[cursorCol] = true
                    'M' -> reverseIndex()
                    'c' -> fullReset()
                    '=' -> applicationKeypad = true
                    '>' -> applicationKeypad = false
                }
                "(" -> g0Graphics = final == '0'
                ")" -> g1Graphics = final == '0'
                "#" -> if (final == '8') alignmentTest()
            }
        }

        private fun alignmentTest() {
            for (r in 0 until rowCount) for (c in 0 until cols) screen[r].set(c, 'E'.code, CellStyle.DEFAULT)
            moveCursor(0, 0)
        }

        @Suppress("CyclomaticComplexMethod", "LongMethod")
        override fun csiDispatch(params: CsiParams, privateMarker: Char?, intermediates: String, final: Char) {
            if (privateMarker == '?') {
                when (final) {
                    'h' -> for (i in 0 until params.size) setPrivateMode(params.raw(i), true)
                    'l' -> for (i in 0 until params.size) setPrivateMode(params.raw(i), false)
                }
                return
            }
            if (privateMarker == '>') {
                if (final == 'c') reply("\u001b[>0;276;0c")
                return
            }
            if (privateMarker != null) return
            if (intermediates == " " && final == 'q') {
                cursorStyle = when (params.get(0, 1)) {
                    0, 1, 2 -> CursorStyle.BLOCK
                    3, 4 -> CursorStyle.UNDERLINE
                    else -> CursorStyle.BAR
                }
                return
            }
            if (intermediates == "!" && final == 'p') {
                softReset()
                return
            }
            if (intermediates.isNotEmpty()) return
            val n = params.get(0, 1)
            when (final) {
                '@' -> screen[cursorRow].insertCells(cursorCol, n, eraseStyle)
                'A' -> moveRelative(-n, 0)
                'B', 'e' -> moveRelative(n, 0)
                'C', 'a' -> moveRelative(0, n)
                'D' -> moveRelative(0, -n)
                'E' -> {
                    moveRelative(n, 0)
                    cursorCol = 0
                }
                'F' -> {
                    moveRelative(-n, 0)
                    cursorCol = 0
                }
                'G', '`' -> {
                    cursorCol = (n - 1).coerceIn(0, cols - 1)
                    pendingWrap = false
                }
                'H', 'f' -> moveCursor(params.get(0, 1) - 1, params.get(1, 1) - 1)
                'I' -> tab(n)
                'J' -> eraseInDisplay(if (params.raw(0) == CsiParams.MISSING) 0 else params.raw(0))
                'K' -> eraseInLine(if (params.raw(0) == CsiParams.MISSING) 0 else params.raw(0))
                'L' -> insertLines(n)
                'M' -> deleteLines(n)
                'P' -> screen[cursorRow].deleteCells(cursorCol, n, eraseStyle)
                'S' -> screen.scrollUp(scrollTop, scrollBottom, n, eraseStyle)
                'T' -> screen.scrollDown(scrollTop, scrollBottom, n, eraseStyle)
                'X' -> screen[cursorRow].clear(cursorCol, cursorCol + n, eraseStyle)
                'Z' -> backTab(n)
                'b' -> repeatLast(n)
                'c' -> if (params.get(0, 0) == 0) reply("\u001b[?62;22c")
                'd' -> {
                    val top = if (originMode) scrollTop else 0
                    cursorRow = (top + n - 1).coerceIn(0, rowCount - 1)
                    pendingWrap = false
                }
                'g' -> when (if (params.raw(0) == CsiParams.MISSING) 0 else params.raw(0)) {
                    0 -> tabStops[cursorCol] = false
                    3 -> tabStops.fill(false)
                }
                'h' -> setAnsiMode(params.raw(0), true)
                'l' -> setAnsiMode(params.raw(0), false)
                'm' -> applySgr(params)
                'n' -> when (params.get(0, 0)) {
                    5 -> reply("\u001b[0n")
                    6 -> {
                        val row = if (originMode) cursorRow - scrollTop else cursorRow
                        reply("\u001b[${row + 1};${cursorCol + 1}R")
                    }
                }
                'r' -> setScrollRegion(params.get(0, 1), params.get(1, rowCount))
                's' -> saveCursor()
                'u' -> restoreCursor()
                't' -> if (params.get(0, 0) == 18) reply("\u001b[8;${rowCount};${cols}t")
            }
        }

        private fun repeatLast(count: Int) {
            val cp = lastGraphic.takeIf { it > 0 } ?: return
            repeat(count.coerceAtMost(cols * rowCount)) { printCodePoint(cp) }
        }

        private fun setAnsiMode(mode: Int, enabled: Boolean) {
            when (mode) {
                4 -> insertMode = enabled
                20 -> newLineMode = enabled
            }
        }

        @Suppress("CyclomaticComplexMethod")
        private fun setPrivateMode(mode: Int, enabled: Boolean) {
            when (mode) {
                1 -> applicationCursorKeys = enabled
                5 -> reverseVideo = enabled
                6 -> {
                    originMode = enabled
                    moveCursor(0, 0)
                }
                7 -> autoWrap = enabled
                25 -> cursorVisible = enabled
                47, 1047 -> switchScreen(enabled, clear = mode == 1047 && enabled)
                1048 -> if (enabled) saveCursor() else restoreCursor()
                1049 -> if (enabled) {
                    saveCursor()
                    switchScreen(true, clear = true)
                } else {
                    switchScreen(false, clear = false)
                    restoreCursor()
                }
                1000 -> mouseTracking = if (enabled) MouseTracking.CLICKS else MouseTracking.OFF
                1002 -> mouseTracking = if (enabled) MouseTracking.DRAG else MouseTracking.OFF
                1003 -> mouseTracking = if (enabled) MouseTracking.ANY_MOTION else MouseTracking.OFF
                1004 -> focusReporting = enabled
                1006 -> sgrMouse = enabled
                2004 -> bracketedPaste = enabled
            }
        }

        @Suppress("CyclomaticComplexMethod", "LongMethod")
        private fun applySgr(params: CsiParams) {
            if (params.size == 0) {
                style = CellStyle.DEFAULT
                return
            }
            var fg = CellStyle.fg(style)
            var bg = CellStyle.bg(style)
            var attrs = CellStyle.attrs(style)
            var i = 0
            while (i < params.size) {
                val p = params.raw(i).let { if (it == CsiParams.MISSING) 0 else it }
                when (p) {
                    0 -> {
                        fg = CellStyle.COLOR_DEFAULT
                        bg = CellStyle.COLOR_DEFAULT
                        attrs = 0
                    }
                    1 -> attrs = attrs or CellStyle.BOLD
                    2 -> attrs = attrs or CellStyle.DIM
                    3 -> attrs = attrs or CellStyle.ITALIC
                    4 -> {
                        val sub = params.sub(i)
                        attrs = attrs and (CellStyle.UNDERLINE or CellStyle.DOUBLE_UNDERLINE).inv()
                        attrs = when (if (sub.size > 1) sub[1] else 1) {
                            0 -> attrs
                            2 -> attrs or CellStyle.DOUBLE_UNDERLINE
                            else -> attrs or CellStyle.UNDERLINE
                        }
                    }
                    5, 6 -> attrs = attrs or CellStyle.BLINK
                    7 -> attrs = attrs or CellStyle.INVERSE
                    8 -> attrs = attrs or CellStyle.INVISIBLE
                    9 -> attrs = attrs or CellStyle.STRIKETHROUGH
                    21 -> attrs = attrs or CellStyle.DOUBLE_UNDERLINE
                    22 -> attrs = attrs and (CellStyle.BOLD or CellStyle.DIM).inv()
                    23 -> attrs = attrs and CellStyle.ITALIC.inv()
                    24 -> attrs = attrs and (CellStyle.UNDERLINE or CellStyle.DOUBLE_UNDERLINE).inv()
                    25 -> attrs = attrs and CellStyle.BLINK.inv()
                    27 -> attrs = attrs and CellStyle.INVERSE.inv()
                    28 -> attrs = attrs and CellStyle.INVISIBLE.inv()
                    29 -> attrs = attrs and CellStyle.STRIKETHROUGH.inv()
                    in 30..37 -> fg = CellStyle.indexed(p - 30)
                    38 -> {
                        val (color, consumed) = extendedColor(params, i)
                        if (color != null) fg = color
                        i += consumed
                    }
                    39 -> fg = CellStyle.COLOR_DEFAULT
                    in 40..47 -> bg = CellStyle.indexed(p - 40)
                    48 -> {
                        val (color, consumed) = extendedColor(params, i)
                        if (color != null) bg = color
                        i += consumed
                    }
                    49 -> bg = CellStyle.COLOR_DEFAULT
                    in 90..97 -> fg = CellStyle.indexed(p - 90 + 8)
                    in 100..107 -> bg = CellStyle.indexed(p - 100 + 8)
                }
                i++
            }
            style = CellStyle.of(fg, bg, attrs)
        }

        /** Parses 38/48 colours in both `38;5;n` / `38;2;r;g;b` and colon (`38:2::r:g:b`) forms. */
        private fun extendedColor(params: CsiParams, index: Int): Pair<Int?, Int> {
            if (params.hasSubParams(index)) {
                val sub = params.sub(index)
                return when (sub.getOrNull(1)) {
                    5 -> (sub.getOrNull(2)?.takeIf { it in 0..255 }?.let(CellStyle::indexed)) to 0
                    2 -> {
                        // With colour-space id: 38:2:<cs>:r:g:b ; without: 38:2:r:g:b
                        val rgb = if (sub.size >= 6) sub.copyOfRange(3, 6) else sub.copyOfRange(2, sub.size)
                        (if (rgb.size == 3) CellStyle.rgb(rgb[0].coerceAtLeast(0), rgb[1].coerceAtLeast(0), rgb[2].coerceAtLeast(0)) else null) to 0
                    }
                    else -> null to 0
                }
            }
            return when (params.raw(index + 1)) {
                5 -> {
                    val n = params.raw(index + 2)
                    (if (n in 0..255) CellStyle.indexed(n) else null) to 2
                }
                2 -> {
                    val r = params.raw(index + 2).coerceAtLeast(0)
                    val g = params.raw(index + 3).coerceAtLeast(0)
                    val b = params.raw(index + 4).coerceAtLeast(0)
                    CellStyle.rgb(r, g, b) to 4
                }
                else -> null to 0
            }
        }

        override fun oscDispatch(payload: String) {
            val separator = payload.indexOf(';')
            if (separator <= 0) return
            val command = payload.substring(0, separator).toIntOrNull() ?: return
            val value = payload.substring(separator + 1)
            when (command) {
                0, 2 -> {
                    title = value.filter { it >= ' ' }.take(MAX_TITLE_LENGTH)
                    onTitleChanged?.invoke(title)
                }
                7 -> workingDirectory = parseFileUrl(value)
                // 52 (clipboard) intentionally unsupported; see class documentation.
            }
        }

        private fun parseFileUrl(url: String): String? {
            if (!url.startsWith("file://")) return null
            val path = url.removePrefix("file://").let { rest -> rest.substring(rest.indexOf('/').coerceAtLeast(0)) }
            return runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrNull()
        }
    }

    companion object {
        const val DEFAULT_SCROLLBACK = 5_000
        const val TAB_WIDTH = 8
        const val MIN_COLUMNS = 2
        const val MIN_ROWS = 1
        const val MAX_COLUMNS = 1_000
        const val MAX_ROWS = 500
        private const val MAX_TITLE_LENGTH = 256
        private const val MAX_SEARCH_RESULTS = 1_000
        private const val DEC_GRAPHICS_START = 0x5F
        private const val DEC_GRAPHICS_END = 0x7E

        /** DEC Special Graphics (line drawing) for 0x5F..0x7E. */
        private val DEC_GRAPHICS = intArrayOf(
            0x00A0, 0x25C6, 0x2592, 0x2409, 0x240C, 0x240D, 0x240A, 0x00B0, 0x00B1, 0x2424, 0x240B,
            0x2518, 0x2510, 0x250C, 0x2514, 0x253C, 0x23BA, 0x23BB, 0x2500, 0x23BC, 0x23BD, 0x251C,
            0x2524, 0x2534, 0x252C, 0x2502, 0x2264, 0x2265, 0x03C0, 0x2260, 0x00A3, 0x00B7,
        )
    }
}
