package com.nexcontrol.protocol.terminal

/**
 * One line of cells. A code point of 0 is an empty cell (rendered as space); [WIDE_TAIL] marks the
 * right half of a double-width character. [wrapped] is true when the line continues on the next row
 * because of auto-wrap (used to copy text without spurious line breaks).
 */
class TerminalRow(columns: Int) {
    var codePoints = IntArray(columns)
        private set
    var styles = LongArray(columns)
        private set

    /** Combining marks attached to a cell, allocated lazily since they are rare. */
    var combining: Array<String?>? = null
        private set

    var wrapped = false

    val size: Int get() = codePoints.size

    fun set(col: Int, codePoint: Int, style: Long) {
        codePoints[col] = codePoint
        styles[col] = style
        combining?.set(col, null)
    }

    fun appendCombining(col: Int, codePoint: Int) {
        val marks = combining ?: arrayOfNulls<String>(size).also { combining = it }
        marks[col] = (marks[col] ?: "") + String(Character.toChars(codePoint))
    }

    fun clear(from: Int, to: Int, style: Long) {
        val end = to.coerceAtMost(size)
        for (i in from.coerceAtLeast(0) until end) {
            codePoints[i] = 0
            styles[i] = style
        }
        combining?.fill(null, from.coerceAtLeast(0), end.coerceAtLeast(from.coerceAtLeast(0)))
    }

    fun clearAll(style: Long) {
        clear(0, size, style)
        wrapped = false
    }

    /** Shifts cells right from [col], dropping cells pushed past the end. */
    fun insertCells(col: Int, count: Int, style: Long) {
        if (col >= size) return
        val n = count.coerceAtMost(size - col)
        System.arraycopy(codePoints, col, codePoints, col + n, size - col - n)
        System.arraycopy(styles, col, styles, col + n, size - col - n)
        combining?.let { System.arraycopy(it, col, it, col + n, size - col - n) }
        clear(col, col + n, style)
    }

    fun deleteCells(col: Int, count: Int, style: Long) {
        if (col >= size) return
        val n = count.coerceAtMost(size - col)
        System.arraycopy(codePoints, col + n, codePoints, col, size - col - n)
        System.arraycopy(styles, col + n, styles, col, size - col - n)
        combining?.let { System.arraycopy(it, col + n, it, col, size - col - n) }
        clear(size - n, size, style)
    }

    fun resize(columns: Int) {
        if (columns == size) return
        val oldSize = size
        codePoints = codePoints.copyOf(columns)
        styles = styles.copyOf(columns)
        combining = combining?.copyOf(columns)
        // A wide character cut in half at the new right edge becomes a blank.
        if (columns in 1 until oldSize && codePoints[columns - 1] != 0 && CharWidth.of(codePoints[columns - 1]) == 2) {
            codePoints[columns - 1] = 0
        }
    }

    fun copy(): TerminalRow = TerminalRow(0).also {
        it.codePoints = codePoints.copyOf()
        it.styles = styles.copyOf()
        it.combining = combining?.copyOf()
        it.wrapped = wrapped
    }

    /** Text of cells [start, end) with trailing blanks trimmed when [trimEnd]. */
    fun text(start: Int = 0, end: Int = size, trimEnd: Boolean = true): String {
        val sb = StringBuilder()
        for (i in start.coerceAtLeast(0) until end.coerceAtMost(size)) {
            val cp = codePoints[i]
            when {
                cp == WIDE_TAIL -> Unit
                cp == 0 -> sb.append(' ')
                else -> sb.appendCodePoint(cp)
            }
            combining?.get(i)?.let(sb::append)
        }
        return if (trimEnd) sb.trimEnd(' ').toString() else sb.toString()
    }

    companion object {
        const val WIDE_TAIL = -1
    }
}
