package com.nexcontrol.protocol.terminal

import java.nio.charset.StandardCharsets

enum class TerminalKey {
    UP, DOWN, LEFT, RIGHT, HOME, END, PAGE_UP, PAGE_DOWN, INSERT, DELETE,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
    TAB, ESCAPE, ENTER, BACKSPACE,
}

data class KeyModifiers(val ctrl: Boolean = false, val alt: Boolean = false, val shift: Boolean = false) {
    val any: Boolean get() = ctrl || alt || shift

    /** xterm modifier parameter: 1 + shift(1) + alt(2) + ctrl(4). */
    val xtermParam: Int get() = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)

    companion object { val NONE = KeyModifiers() }
}

/** Translates key presses into the byte sequences an xterm-256color host expects. */
object KeyEncoder {
    private const val ESC = "\u001b"

    fun encode(
        key: TerminalKey,
        modifiers: KeyModifiers = KeyModifiers.NONE,
        applicationCursor: Boolean = false,
        backspaceSendsDelete: Boolean = true,
    ): ByteArray = ascii(sequence(key, modifiers, applicationCursor, backspaceSendsDelete))

    @Suppress("CyclomaticComplexMethod")
    internal fun sequence(key: TerminalKey, m: KeyModifiers, applicationCursor: Boolean, backspaceSendsDelete: Boolean): String {
        val mod = m.xtermParam
        fun cursor(final: Char) = when {
            m.any -> "$ESC[1;$mod$final"
            applicationCursor -> "${ESC}O$final"
            else -> "$ESC[$final"
        }
        fun tilde(code: Int) = if (m.any) "$ESC[$code;$mod~" else "$ESC[$code~"
        fun ss3(final: Char) = if (m.any) "$ESC[1;$mod$final" else "${ESC}O$final"
        return when (key) {
            TerminalKey.UP -> cursor('A')
            TerminalKey.DOWN -> cursor('B')
            TerminalKey.RIGHT -> cursor('C')
            TerminalKey.LEFT -> cursor('D')
            TerminalKey.HOME -> cursor('H')
            TerminalKey.END -> cursor('F')
            TerminalKey.INSERT -> tilde(2)
            TerminalKey.DELETE -> tilde(3)
            TerminalKey.PAGE_UP -> tilde(5)
            TerminalKey.PAGE_DOWN -> tilde(6)
            TerminalKey.F1 -> ss3('P')
            TerminalKey.F2 -> ss3('Q')
            TerminalKey.F3 -> ss3('R')
            TerminalKey.F4 -> ss3('S')
            TerminalKey.F5 -> tilde(15)
            TerminalKey.F6 -> tilde(17)
            TerminalKey.F7 -> tilde(18)
            TerminalKey.F8 -> tilde(19)
            TerminalKey.F9 -> tilde(20)
            TerminalKey.F10 -> tilde(21)
            TerminalKey.F11 -> tilde(23)
            TerminalKey.F12 -> tilde(24)
            TerminalKey.TAB -> if (m.shift) "$ESC[Z" else altPrefix(m, "\t")
            TerminalKey.ESCAPE -> altPrefix(m, ESC)
            TerminalKey.ENTER -> altPrefix(m, "\r")
            TerminalKey.BACKSPACE -> when {
                m.ctrl -> altPrefix(m, "\b")
                backspaceSendsDelete -> altPrefix(m, "\u007f")
                else -> altPrefix(m, "\b")
            }
        }
    }

    private fun altPrefix(m: KeyModifiers, s: String) = if (m.alt) ESC + s else s

    /**
     * Encodes a typed character. With Ctrl, letters and `@[\]^_` become C0 controls (Ctrl+C = 0x03,
     * Ctrl+D = 0x04, Ctrl+Z = 0x1A, Ctrl+Space = NUL); Alt prefixes ESC (meta sends escape).
     */
    fun encodeChar(codePoint: Int, modifiers: KeyModifiers = KeyModifiers.NONE): ByteArray {
        val base = if (modifiers.ctrl) controlFor(codePoint) else null
        val body = base?.let { byteArrayOf(it.toByte()) } ?: String(Character.toChars(codePoint)).toByteArray(StandardCharsets.UTF_8)
        return if (modifiers.alt) byteArrayOf(0x1B) + body else body
    }

    private fun controlFor(cp: Int): Int? = when (cp) {
        in 'a'.code..'z'.code -> cp - 'a'.code + 1
        in 'A'.code..'Z'.code -> cp - 'A'.code + 1
        ' '.code, '@'.code, '2'.code -> 0
        '['.code, '3'.code -> 0x1B
        '\\'.code, '4'.code -> 0x1C
        ']'.code, '5'.code -> 0x1D
        '^'.code, '6'.code -> 0x1E
        '_'.code, '-'.code, '7'.code -> 0x1F
        '?'.code, '8'.code -> 0x7F
        else -> null
    }

    /**
     * Encodes pasted text. Line endings become CR (what Enter sends). With bracketed paste the text is
     * wrapped in markers and any embedded end marker is removed, so pasted content cannot break out and
     * execute commands ("paste injection").
     */
    fun encodePaste(text: String, bracketed: Boolean): ByteArray {
        var body = text.replace("\r\n", "\r").replace('\n', '\r')
        if (bracketed) {
            body = body.replace("$ESC[201~", "").replace("$ESC[200~", "")
            return "$ESC[200~$body$ESC[201~".toByteArray(StandardCharsets.UTF_8)
        }
        return body.toByteArray(StandardCharsets.UTF_8)
    }

    /** Whether a paste should be confirmed first (multi-line paste without bracketed paste runs immediately). */
    fun isRiskyPaste(text: String, bracketed: Boolean): Boolean = !bracketed && (text.contains('\n') || text.contains('\r'))

    enum class MouseButton(val code: Int) { LEFT(0), MIDDLE(1), RIGHT(2), WHEEL_UP(64), WHEEL_DOWN(65) }

    /**
     * Mouse report for a cell (0-based). Uses SGR encoding when enabled (no coordinate limits), else the
     * legacy X10 encoding limited to 223 columns/rows.
     */
    fun encodeMouse(button: MouseButton, column: Int, row: Int, pressed: Boolean, motion: Boolean, sgr: Boolean, modifiers: KeyModifiers = KeyModifiers.NONE): ByteArray {
        var code = button.code + (if (motion) MOTION_FLAG else 0)
        if (modifiers.shift) code += 4
        if (modifiers.alt) code += 8
        if (modifiers.ctrl) code += 16
        if (sgr) return ascii("$ESC[<$code;${column + 1};${row + 1}${if (pressed) 'M' else 'm'}")
        val legacyCode = if (pressed || button.code >= MouseButton.WHEEL_UP.code) code else LEGACY_RELEASE
        val x = (column + 1 + LEGACY_OFFSET).coerceAtMost(255)
        val y = (row + 1 + LEGACY_OFFSET).coerceAtMost(255)
        return byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), (legacyCode + LEGACY_OFFSET).toByte(), x.toByte(), y.toByte())
    }

    private const val MOTION_FLAG = 32
    private const val LEGACY_OFFSET = 32
    private const val LEGACY_RELEASE = 3

    private fun ascii(s: String) = s.toByteArray(StandardCharsets.UTF_8)
}
