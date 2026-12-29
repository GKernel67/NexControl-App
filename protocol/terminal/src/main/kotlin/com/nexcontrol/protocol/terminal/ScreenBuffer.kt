package com.nexcontrol.protocol.terminal

/**
 * The visible grid plus (for the main screen) a bounded scrollback. Rows scrolled off the top of a
 * full-screen scroll region are moved into scrollback; [droppedLines] counts rows evicted from the
 * scrollback so that "stable" line numbers used by selection survive further output.
 */
internal class ScreenBuffer(columns: Int, rows: Int, private val scrollbackLimit: Int) {
    var columns = columns
        private set
    var rows = rows
        private set

    val lines: MutableList<TerminalRow> = MutableList(rows) { TerminalRow(columns) }
    val scrollback = ArrayDeque<TerminalRow>()
    var droppedLines = 0L
        private set

    operator fun get(row: Int): TerminalRow = lines[row]

    fun scrollUp(top: Int, bottom: Int, count: Int, eraseStyle: Long) {
        val n = count.coerceAtMost(bottom - top + 1)
        repeat(n) {
            val removed = lines.removeAt(top)
            if (top == 0 && scrollbackLimit > 0) {
                pushScrollback(removed)
                lines.add(bottom, TerminalRow(columns).also { it.clearAll(eraseStyle) })
            } else {
                removed.clearAll(eraseStyle)
                lines.add(bottom, removed)
            }
        }
    }

    fun scrollDown(top: Int, bottom: Int, count: Int, eraseStyle: Long) {
        val n = count.coerceAtMost(bottom - top + 1)
        repeat(n) {
            val removed = lines.removeAt(bottom)
            removed.clearAll(eraseStyle)
            lines.add(top, removed)
        }
    }

    private fun pushScrollback(row: TerminalRow) {
        scrollback.addLast(row)
        while (scrollback.size > scrollbackLimit) {
            scrollback.removeFirst()
            droppedLines++
        }
    }

    fun clearScrollback() {
        droppedLines += scrollback.size
        scrollback.clear()
    }

    fun clear(style: Long) = lines.forEach { it.clearAll(style) }

    /**
     * Resizes without reflow (like xterm). When shrinking, rows above the cursor go to scrollback so
     * the cursor line stays visible; when growing, rows are pulled back from scrollback.
     * Returns the number of rows the content moved down (negative: up) for cursor adjustment.
     */
    fun resize(newColumns: Int, newRows: Int, cursorRow: Int): Int {
        if (newColumns != columns) {
            lines.forEach { it.resize(newColumns) }
            scrollback.forEach { it.resize(newColumns) }
            columns = newColumns
        }
        var shift = 0
        if (newRows < rows) {
            val pushOut = (cursorRow + 1 - newRows).coerceAtLeast(0)
            repeat(pushOut) {
                val row = lines.removeAt(0)
                if (scrollbackLimit > 0) pushScrollback(row)
            }
            shift -= pushOut
            while (lines.size > newRows) lines.removeAt(lines.lastIndex)
        } else if (newRows > rows) {
            var missing = newRows - rows
            while (missing > 0 && scrollback.isNotEmpty() && scrollbackLimit > 0) {
                lines.add(0, scrollback.removeLast())
                missing--
                shift++
            }
            repeat(missing) { lines.add(TerminalRow(newColumns)) }
        }
        rows = newRows
        return shift
    }
}
