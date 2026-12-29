import android.view.KeyEvent
import com.nexcontrol.protocol.freerdp.PointerFlags
import com.nexcontrol.protocol.freerdp.VirtualKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VirtualKeysTest {
    @Test
    fun navigationKeysAreExtendedSoTheyAreNotSentAsNumpadKeys() {
        listOf(VirtualKeys.LEFT, VirtualKeys.UP, VirtualKeys.RIGHT, VirtualKeys.DOWN, VirtualKeys.DELETE, VirtualKeys.HOME, VirtualKeys.END, VirtualKeys.INSERT, VirtualKeys.PRIOR, VirtualKeys.NEXT, VirtualKeys.LWIN)
            .forEach { assertTrue(it and VirtualKeys.EXTENDED != 0, "0x%x must carry KBDEXT".format(it)) }
        assertEquals(0x25 or 0x100, VirtualKeys.LEFT)
        assertEquals(0x2E or 0x100, VirtualKeys.DELETE)
    }

    @Test
    fun modifiersUseSidedCodesThatWinprCanTranslate() {
        assertEquals(0xA2, VirtualKeys.LCONTROL)
        assertEquals(0xA4, VirtualKeys.LMENU)
        assertEquals(0xA0, VirtualKeys.LSHIFT)
        assertEquals(VirtualKeys.LCONTROL, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_CTRL_LEFT))
        assertEquals(VirtualKeys.RMENU, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_ALT_RIGHT))
    }

    @Test
    fun mapsSpecialKeysAndLeavesTextToUnicode() {
        assertEquals(VirtualKeys.BACK, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_DEL))
        assertEquals(VirtualKeys.DELETE, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_FORWARD_DEL))
        assertEquals(VirtualKeys.RETURN, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_ENTER))
        assertEquals(VirtualKeys.ESCAPE, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(0x70, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_F1))
        assertEquals(0x7B, VirtualKeys.fromAndroid(KeyEvent.KEYCODE_F12))
        assertEquals(0x7B, VirtualKeys.function(12))
        assertNull(VirtualKeys.fromAndroid(KeyEvent.KEYCODE_A))
        assertNull(VirtualKeys.fromAndroid(KeyEvent.KEYCODE_1))
    }

    @Test
    fun wheelFlagsEncodeOneNotchInEachDirection() {
        assertEquals(0x0200 or 0x0078, PointerFlags.WHEEL_UP)
        assertEquals(0x0200 or 0x0100 or 0x0088, PointerFlags.WHEEL_DOWN)
        assertEquals(0x8000 or 0x1000, PointerFlags.LEFT or PointerFlags.DOWN)
    }
}

class HardwareKeyMappingTest {
    @Test
    fun physicalKeysMapToTheirUsLayoutVirtualKeys() {
        assertEquals(0x41, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_A))
        assertEquals(0x5A, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_Z))
        assertEquals(0x30, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_0))
        assertEquals(0x60 + 7, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_NUMPAD_7))
        assertEquals(0xBC, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_COMMA))
        assertEquals(0xDE, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_APOSTROPHE))
        assertEquals(0x6F or VirtualKeys.EXTENDED, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_NUMPAD_DIVIDE))
        // Special keys keep their extended scancodes.
        assertEquals(VirtualKeys.UP, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(VirtualKeys.LCONTROL, VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_CTRL_LEFT))
        kotlin.test.assertNull(VirtualKeys.fromAndroidHardware(android.view.KeyEvent.KEYCODE_VOLUME_UP))
    }
}
