package com.nexcontrol.protocol.terminal

/**
 * A cell's style packed into a Long so that screen rows are two primitive arrays (no per-cell objects):
 *
 * ```
 * bits  0..25  foreground colour
 * bits 26..51  background colour
 * bits 52..63  attribute flags
 * ```
 * Colour encoding (26 bits): 0 = default, 1..256 = palette index + 1, [RGB_FLAG] | 0xRRGGBB = truecolor.
 */
object CellStyle {
    const val DEFAULT: Long = 0L

    const val COLOR_DEFAULT = 0
    const val RGB_FLAG = 1 shl 25
    private const val COLOR_BITS = 26
    private const val COLOR_MASK = (1L shl COLOR_BITS) - 1
    private const val ATTR_SHIFT = 52

    const val BOLD = 1
    const val DIM = 1 shl 1
    const val ITALIC = 1 shl 2
    const val UNDERLINE = 1 shl 3
    const val BLINK = 1 shl 4
    const val INVERSE = 1 shl 5
    const val INVISIBLE = 1 shl 6
    const val STRIKETHROUGH = 1 shl 7
    const val DOUBLE_UNDERLINE = 1 shl 8

    fun indexed(index: Int): Int = (index and 0xFF) + 1
    fun rgb(red: Int, green: Int, blue: Int): Int =
        RGB_FLAG or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    fun isRgb(color: Int) = color and RGB_FLAG != 0
    fun isIndexed(color: Int) = color in 1..256
    fun paletteIndex(color: Int) = color - 1
    fun rgbValue(color: Int) = color and 0xFFFFFF

    fun of(fg: Int, bg: Int, attrs: Int): Long =
        (fg.toLong() and COLOR_MASK) or ((bg.toLong() and COLOR_MASK) shl COLOR_BITS) or (attrs.toLong() shl ATTR_SHIFT)

    fun fg(style: Long): Int = (style and COLOR_MASK).toInt()
    fun bg(style: Long): Int = ((style ushr COLOR_BITS) and COLOR_MASK).toInt()
    fun attrs(style: Long): Int = (style ushr ATTR_SHIFT).toInt()

    fun withFg(style: Long, fg: Int) = of(fg, bg(style), attrs(style))
    fun withBg(style: Long, bg: Int) = of(fg(style), bg, attrs(style))
    fun withAttrs(style: Long, attrs: Int) = of(fg(style), bg(style), attrs)

    /** Style used for erased cells: xterm "background colour erase" keeps only the background. */
    fun eraseStyle(style: Long): Long = of(COLOR_DEFAULT, bg(style), 0)
}
