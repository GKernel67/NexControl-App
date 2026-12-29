package com.nexcontrol.protocol.terminal

/** Callbacks produced by [VtParser]. */
internal interface VtHandler {
    fun print(codePoint: Int)
    fun execute(control: Int)
    fun csiDispatch(params: CsiParams, privateMarker: Char?, intermediates: String, final: Char)
    fun escDispatch(intermediates: String, final: Char)
    fun oscDispatch(payload: String)
}

/** CSI parameters; each parameter may carry colon-separated sub-parameters (e.g. `38:2::255:0:0`). */
internal class CsiParams(private val values: List<IntArray>) {
    val size: Int get() = values.size

    /** Parameter [index], or [default] when absent or zero-defaulted (CSI params treat 0 as default). */
    fun get(index: Int, default: Int): Int {
        val v = values.getOrNull(index)?.firstOrNull() ?: return default
        return if (v == MISSING) default else v
    }

    /** Raw value (MISSING when omitted); 0 is preserved. */
    fun raw(index: Int): Int = values.getOrNull(index)?.firstOrNull() ?: MISSING

    fun sub(index: Int): IntArray = values.getOrNull(index) ?: IntArray(0)

    fun hasSubParams(index: Int): Boolean = (values.getOrNull(index)?.size ?: 0) > 1

    companion object {
        const val MISSING = -1
    }
}

/**
 * VT500-style escape sequence parser working on Unicode code points, preceded by a stateful UTF-8
 * decoder. Malformed input never throws: invalid UTF-8 becomes U+FFFD and unknown sequences are ignored.
 * String sequences (OSC/DCS) are bounded so a hostile server cannot exhaust memory.
 */
internal class VtParser(private val handler: VtHandler) {

    private enum class State { GROUND, ESCAPE, ESCAPE_INTERMEDIATE, CSI, CSI_IGNORE, OSC, STRING_IGNORE }

    private var state = State.GROUND
    private val intermediates = StringBuilder()
    private var privateMarker: Char? = null
    private val params = ArrayList<IntArray>()
    private var currentParam = ArrayList<Int>()
    private var currentValue = CsiParams.MISSING
    private val osc = StringBuilder()
    private var stringEscape = false

    // UTF-8 decoder state.
    private var utf8CodePoint = 0
    private var utf8Remaining = 0
    private var utf8Min = 0

    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        for (i in offset until offset + length) decodeByte(bytes[i].toInt() and 0xFF)
    }

    private fun decodeByte(b: Int) {
        if (utf8Remaining > 0) {
            if (b and 0xC0 == 0x80) {
                utf8CodePoint = (utf8CodePoint shl 6) or (b and 0x3F)
                if (--utf8Remaining == 0) {
                    val cp = utf8CodePoint
                    val valid = cp >= utf8Min && cp <= MAX_CODE_POINT && cp !in SURROGATES
                    process(if (valid) cp else REPLACEMENT)
                }
                return
            }
            // Truncated sequence: emit a replacement and reprocess this byte.
            utf8Remaining = 0
            process(REPLACEMENT)
        }
        when {
            b < 0x80 -> process(b)
            b and 0xE0 == 0xC0 -> start(b and 0x1F, 1, 0x80)
            b and 0xF0 == 0xE0 -> start(b and 0x0F, 2, 0x800)
            b and 0xF8 == 0xF0 -> start(b and 0x07, 3, 0x10000)
            else -> process(REPLACEMENT)
        }
    }

    private fun start(bits: Int, remaining: Int, min: Int) {
        utf8CodePoint = bits
        utf8Remaining = remaining
        utf8Min = min
    }

    @Suppress("CyclomaticComplexMethod")
    private fun process(cp: Int) {
        // CAN and SUB abort any sequence; ESC always starts a new one (except inside strings, where it may be ST).
        if (cp == CAN || cp == SUB) {
            state = State.GROUND
            return
        }
        when (state) {
            State.GROUND -> when {
                cp == ESC -> enterEscape()
                cp < 0x20 -> handler.execute(cp)
                cp == DEL -> Unit
                else -> handler.print(cp)
            }
            State.ESCAPE -> escape(cp)
            State.ESCAPE_INTERMEDIATE -> when {
                cp == ESC -> enterEscape()
                cp < 0x20 -> handler.execute(cp)
                cp in 0x20..0x2F -> intermediates.append(cp.toChar())
                cp in 0x30..0x7E -> {
                    handler.escDispatch(intermediates.toString(), cp.toChar())
                    state = State.GROUND
                }
                else -> state = State.GROUND
            }
            State.CSI -> csi(cp)
            State.CSI_IGNORE -> when {
                cp == ESC -> enterEscape()
                cp < 0x20 -> handler.execute(cp)
                cp in 0x40..0x7E -> state = State.GROUND
            }
            State.OSC -> oscChar(cp)
            State.STRING_IGNORE -> when {
                stringEscape && cp == '\\'.code -> {
                    stringEscape = false
                    state = State.GROUND
                }
                cp == ESC -> stringEscape = true
                else -> stringEscape = false
            }
        }
    }

    private fun enterEscape() {
        state = State.ESCAPE
        intermediates.clear()
    }

    private fun escape(cp: Int) {
        when {
            cp == ESC -> enterEscape()
            cp < 0x20 -> handler.execute(cp)
            cp == '['.code -> {
                state = State.CSI
                privateMarker = null
                params.clear()
                currentParam = ArrayList()
                currentValue = CsiParams.MISSING
                intermediates.clear()
            }
            cp == ']'.code -> {
                state = State.OSC
                osc.clear()
                stringEscape = false
            }
            cp == 'P'.code || cp == 'X'.code || cp == '^'.code || cp == '_'.code -> {
                state = State.STRING_IGNORE
                stringEscape = false
            }
            cp in 0x20..0x2F -> {
                intermediates.append(cp.toChar())
                state = State.ESCAPE_INTERMEDIATE
            }
            cp in 0x30..0x7E -> {
                handler.escDispatch("", cp.toChar())
                state = State.GROUND
            }
            else -> state = State.GROUND
        }
    }

    private fun csi(cp: Int) {
        when {
            cp == ESC -> enterEscape()
            cp < 0x20 -> handler.execute(cp)
            cp in '0'.code..'9'.code -> {
                val digit = cp - '0'.code
                currentValue = if (currentValue == CsiParams.MISSING) digit else (currentValue * 10 + digit).coerceAtMost(MAX_PARAM)
            }
            cp == ':'.code -> {
                currentParam.add(currentValue)
                currentValue = CsiParams.MISSING
            }
            cp == ';'.code -> finishParam()
            cp in '<'.code..'?'.code -> {
                if (params.isEmpty() && currentParam.isEmpty() && currentValue == CsiParams.MISSING && privateMarker == null) {
                    privateMarker = cp.toChar()
                } else {
                    state = State.CSI_IGNORE
                }
            }
            cp in 0x20..0x2F -> intermediates.append(cp.toChar())
            cp in 0x40..0x7E -> {
                if (currentValue != CsiParams.MISSING || currentParam.isNotEmpty() || params.isNotEmpty()) finishParam()
                if (params.size <= MAX_PARAMS) {
                    handler.csiDispatch(CsiParams(params.toList()), privateMarker, intermediates.toString(), cp.toChar())
                }
                state = State.GROUND
            }
            else -> state = State.CSI_IGNORE
        }
    }

    private fun finishParam() {
        currentParam.add(currentValue)
        params.add(currentParam.toIntArray())
        currentParam = ArrayList()
        currentValue = CsiParams.MISSING
    }

    private fun oscChar(cp: Int) {
        when {
            cp == BEL -> finishOsc()
            stringEscape && cp == '\\'.code -> finishOsc()
            cp == ESC -> stringEscape = true
            else -> {
                stringEscape = false
                if (osc.length < MAX_OSC_LENGTH) osc.appendCodePoint(cp)
            }
        }
    }

    private fun finishOsc() {
        stringEscape = false
        state = State.GROUND
        handler.oscDispatch(osc.toString())
        osc.clear()
    }

    private companion object {
        const val ESC = 0x1B
        const val BEL = 0x07
        const val CAN = 0x18
        const val SUB = 0x1A
        const val DEL = 0x7F
        const val REPLACEMENT = 0xFFFD
        const val MAX_CODE_POINT = 0x10FFFF
        val SURROGATES = 0xD800..0xDFFF
        const val MAX_PARAM = 65_535
        const val MAX_PARAMS = 32
        const val MAX_OSC_LENGTH = 4_096
    }
}
