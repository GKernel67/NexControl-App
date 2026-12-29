package com.nexcontrol.protocol.freerdp

import android.view.KeyEvent

/** Pointer event flags of the RDP input PDU (MS-RDPBCGR 2.2.8.1.1.3.1.1.3). */
object PointerFlags {
    const val WHEEL_NEGATIVE = 0x0100
    const val WHEEL = 0x0200
    const val HWHEEL = 0x0400
    const val MOVE = 0x0800
    const val LEFT = 0x1000
    const val RIGHT = 0x2000
    const val MIDDLE = 0x4000
    const val DOWN = 0x8000

    /** One wheel notch (120 units); negative rotation is sent as its 9-bit two's complement. */
    const val WHEEL_UP = WHEEL or 0x0078
    const val WHEEL_DOWN = WHEEL or WHEEL_NEGATIVE or 0x0088
}

/**
 * Windows virtual-key codes as FreeRDP expects them in `freerdp_send_key_event`. Keys that live on the
 * extended part of the keyboard (arrows, navigation block, Windows keys) carry [EXTENDED]; without it
 * winpr maps them to the numeric keypad. Modifiers use the left/right-specific codes because winpr's
 * scancode table has no entry for the generic VK_CONTROL/VK_MENU/VK_SHIFT.
 */
object VirtualKeys {
    const val EXTENDED = 0x0100

    const val BACK = 0x08
    const val TAB = 0x09
    const val RETURN = 0x0D
    const val PAUSE = 0x13
    const val CAPITAL = 0x14
    const val ESCAPE = 0x1B
    const val SPACE = 0x20
    const val PRIOR = 0x21 or EXTENDED
    const val NEXT = 0x22 or EXTENDED
    const val END = 0x23 or EXTENDED
    const val HOME = 0x24 or EXTENDED
    const val LEFT = 0x25 or EXTENDED
    const val UP = 0x26 or EXTENDED
    const val RIGHT = 0x27 or EXTENDED
    const val DOWN = 0x28 or EXTENDED
    const val SNAPSHOT = 0x2C or EXTENDED
    const val INSERT = 0x2D or EXTENDED
    const val DELETE = 0x2E or EXTENDED
    const val LWIN = 0x5B or EXTENDED
    const val RWIN = 0x5C or EXTENDED
    const val APPS = 0x5D or EXTENDED
    const val F1 = 0x70
    const val LSHIFT = 0xA0
    const val RSHIFT = 0xA1
    const val LCONTROL = 0xA2
    const val RCONTROL = 0xA3 or EXTENDED
    const val LMENU = 0xA4
    const val RMENU = 0xA5 or EXTENDED

    fun function(n: Int): Int {
        require(n in 1..MAX_FUNCTION_KEY) { "F$n" }
        return F1 + n - 1
    }

    private const val MAX_FUNCTION_KEY = 12

    /**
     * Maps a hardware/IME key code to a virtual key, or null when the key is better sent as Unicode
     * text (letters, digits and punctuation, which then follow the server's keyboard layout).
     */
    fun fromAndroid(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_DEL -> BACK
        KeyEvent.KEYCODE_FORWARD_DEL -> DELETE
        KeyEvent.KEYCODE_TAB -> TAB
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> RETURN
        KeyEvent.KEYCODE_ESCAPE -> ESCAPE
        KeyEvent.KEYCODE_SPACE -> SPACE
        KeyEvent.KEYCODE_PAGE_UP -> PRIOR
        KeyEvent.KEYCODE_PAGE_DOWN -> NEXT
        KeyEvent.KEYCODE_MOVE_HOME -> HOME
        KeyEvent.KEYCODE_MOVE_END -> END
        KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
        KeyEvent.KEYCODE_DPAD_UP -> UP
        KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
        KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
        KeyEvent.KEYCODE_INSERT -> INSERT
        KeyEvent.KEYCODE_SYSRQ -> SNAPSHOT
        KeyEvent.KEYCODE_BREAK -> PAUSE
        KeyEvent.KEYCODE_CAPS_LOCK -> CAPITAL
        KeyEvent.KEYCODE_META_LEFT -> LWIN
        KeyEvent.KEYCODE_META_RIGHT -> RWIN
        KeyEvent.KEYCODE_MENU -> APPS
        KeyEvent.KEYCODE_SHIFT_LEFT -> LSHIFT
        KeyEvent.KEYCODE_SHIFT_RIGHT -> RSHIFT
        KeyEvent.KEYCODE_CTRL_LEFT -> LCONTROL
        KeyEvent.KEYCODE_CTRL_RIGHT -> RCONTROL
        KeyEvent.KEYCODE_ALT_LEFT -> LMENU
        KeyEvent.KEYCODE_ALT_RIGHT -> RMENU
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> F1 + (keyCode - KeyEvent.KEYCODE_F1)
        else -> null
    }

    /**
     * Every key of a physical keyboard, including letters, digits and punctuation: hardware keys are sent
     * as scancodes (via their US-layout virtual key) so shortcuts, key repeat and the server's own keyboard
     * layout behave like a real keyboard on the remote machine.
     */
    fun fromAndroidHardware(keyCode: Int): Int? = fromAndroid(keyCode) ?: when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 'A'.code + (keyCode - KeyEvent.KEYCODE_A)
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0'.code + (keyCode - KeyEvent.KEYCODE_0)
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> NUMPAD0 + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> MULTIPLY
        KeyEvent.KEYCODE_NUMPAD_ADD -> ADD
        KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> SUBTRACT
        KeyEvent.KEYCODE_NUMPAD_DOT -> DECIMAL
        KeyEvent.KEYCODE_NUMPAD_DIVIDE -> DIVIDE
        KeyEvent.KEYCODE_NUM_LOCK -> NUMLOCK
        KeyEvent.KEYCODE_SCROLL_LOCK -> SCROLL
        KeyEvent.KEYCODE_SEMICOLON -> OEM_1
        KeyEvent.KEYCODE_EQUALS -> OEM_PLUS
        KeyEvent.KEYCODE_COMMA -> OEM_COMMA
        KeyEvent.KEYCODE_MINUS -> OEM_MINUS
        KeyEvent.KEYCODE_PERIOD -> OEM_PERIOD
        KeyEvent.KEYCODE_SLASH -> OEM_2
        KeyEvent.KEYCODE_GRAVE -> OEM_3
        KeyEvent.KEYCODE_LEFT_BRACKET -> OEM_4
        KeyEvent.KEYCODE_BACKSLASH -> OEM_5
        KeyEvent.KEYCODE_RIGHT_BRACKET -> OEM_6
        KeyEvent.KEYCODE_APOSTROPHE -> OEM_7
        else -> null
    }

    const val NUMPAD0 = 0x60
    const val MULTIPLY = 0x6A
    const val ADD = 0x6B
    const val SUBTRACT = 0x6D
    const val DECIMAL = 0x6E
    const val DIVIDE = 0x6F or EXTENDED
    const val NUMLOCK = 0x90
    const val SCROLL = 0x91
    const val OEM_1 = 0xBA
    const val OEM_PLUS = 0xBB
    const val OEM_COMMA = 0xBC
    const val OEM_MINUS = 0xBD
    const val OEM_PERIOD = 0xBE
    const val OEM_2 = 0xBF
    const val OEM_3 = 0xC0
    const val OEM_4 = 0xDB
    const val OEM_5 = 0xDC
    const val OEM_6 = 0xDD
    const val OEM_7 = 0xDE
}
