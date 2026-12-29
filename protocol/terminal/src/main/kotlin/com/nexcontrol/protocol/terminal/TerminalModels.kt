package com.nexcontrol.protocol.terminal

/** Immutable copy of the visible rows for rendering on another thread. */
class TerminalSnapshot(
    val columns: Int,
    val rows: Int,
    val lines: List<TerminalRow>,
    /** Cursor position within [lines], or -1 when scrolled out of view or hidden. */
    val cursorRow: Int,
    val cursorColumn: Int,
    val cursorStyle: CursorStyle,
    val scrollbackSize: Int,
    val scrollOffset: Int,
    /** Stable index of `lines[0]`, used for selection and search highlights. */
    val firstStableLine: Long,
    val reverseVideo: Boolean,
    val title: String,
)

enum class CursorStyle { BLOCK, UNDERLINE, BAR }

/** A position in the scrollback+screen using stable line numbers. */
data class TextPosition(val line: Long, val column: Int) : Comparable<TextPosition> {
    override fun compareTo(other: TextPosition): Int =
        if (line != other.line) line.compareTo(other.line) else column.compareTo(other.column)
}

data class SearchMatch(val line: Long, val startColumn: Int, val endColumnExclusive: Int)

/** Mouse tracking requested by the remote application (htop, mc, vim with mouse=a). */
enum class MouseTracking { OFF, CLICKS, DRAG, ANY_MOTION }
