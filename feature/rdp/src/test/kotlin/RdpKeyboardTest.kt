import com.nexcontrol.feature.rdp.input.KeySink
import com.nexcontrol.feature.rdp.input.ModifierKey
import com.nexcontrol.feature.rdp.input.ModifierState
import com.nexcontrol.feature.rdp.input.RdpKeyboard
import com.nexcontrol.protocol.freerdp.VirtualKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** IME and key sequences in, RDP keyboard events out. */
class RdpKeyboardTest {
    private class Recorder : KeySink {
        val events = mutableListOf<String>()
        override fun key(virtualKey: Int, down: Boolean) {
            events += "${if (down) "+" else "-"}0x%x".format(virtualKey)
        }
        override fun unicode(codeUnit: Char) {
            events += "u:$codeUnit"
        }
        /** What the remote side would show, interpreting Backspace. */
        fun text(): String = buildString {
            for (e in events) {
                when {
                    e.startsWith("u:") -> append(e.substring(2))
                    e == "+0x%x".format(VirtualKeys.BACK) -> if (isNotEmpty()) setLength(length - 1)
                    e == "+0x%x".format(VirtualKeys.RETURN) -> append('\n')
                    e == "+0x%x".format(VirtualKeys.TAB) -> append('\t')
                }
            }
        }
    }

    private val sink = Recorder()
    private var now = 0L
    private val keyboard = RdpKeyboard(sink) { now }

    @Test
    fun gboardWordPredictionIsSentOnceNotRetyped() {
        // Gboard composes the word as you type it, then commits it (with a space).
        listOf("h", "he", "hel", "hell", "hello").forEach { keyboard.setComposingText(it) }
        keyboard.commitText("hello")
        keyboard.commitText(" ")
        assertEquals("hello ", sink.text())
        assertEquals(6, sink.events.count { it.startsWith("u:") }, "every character exactly once: ${sink.events}")
    }

    @Test
    fun autocorrectionReplacesOnlyWhatChanged() {
        listOf("t", "te", "teh").forEach { keyboard.setComposingText(it) }
        keyboard.commitText("the")
        assertEquals("the", sink.text())
        assertEquals(2, sink.events.count { it == "+0x8" }, "two backspaces to turn 'teh' into 'the'")
    }

    @Test
    fun cjkCompositionCommitsTheChosenCharacter() {
        listOf("n", "ni").forEach { keyboard.setComposingText(it) }
        keyboard.commitText("你")
        assertEquals("你", sink.text())
    }

    @Test
    fun emojiAreSentAsSurrogatePairs() {
        keyboard.commitText("ok 😀!")
        assertEquals(listOf("u:o", "u:k", "u: ", "u:\uD83D", "u:\uDE00", "u:!"), sink.events)
        assertEquals("ok 😀!", sink.text())
    }

    @Test
    fun enterAndTabAreKeysNotText() {
        keyboard.commitText("a\tb\n")
        assertTrue("+0x%x".format(VirtualKeys.TAB) in sink.events)
        assertTrue("+0x%x".format(VirtualKeys.RETURN) in sink.events)
        keyboard.editorAction()
        assertEquals(2, sink.events.count { it == "+0x%x".format(VirtualKeys.RETURN) })
    }

    @Test
    fun deleteSurroundingTextSendsBackspacesAndDeletes() {
        keyboard.commitText("abc")
        keyboard.deleteSurroundingText(2, 1)
        assertEquals(2, sink.events.count { it == "+0x8" })
        assertEquals(1, sink.events.count { it == "+0x%x".format(VirtualKeys.DELETE) })
    }

    @Test
    fun fastTypingKeepsEveryCharacterInOrder() {
        val paragraph = "The quick brown fox jumps over the lazy dog 0123456789, again and again; " +
            "Sphinx of black quartz, judge my vow. Pack my box with five dozen liquor jugs! How vexingly quick daft zebras jump?"
        paragraph.forEach { keyboard.commitText(it.toString()) }
        assertEquals(paragraph, sink.text())
    }

    @Test
    fun stickyCtrlTurnsTheNextLetterIntoAShortcutOnce() {
        keyboard.tapModifier(ModifierKey.CTRL)
        keyboard.commitText("cv")
        assertEquals(listOf("+0xa2", "+0x43", "-0x43", "-0xa2", "u:v"), sink.events)
        assertEquals(ModifierState.OFF, keyboard.modifiers.value.getValue(ModifierKey.CTRL))
    }

    @Test
    fun stickyShiftAppliesToTheNextKeyFromTheBar() {
        keyboard.tapModifier(ModifierKey.SHIFT)
        keyboard.tap(VirtualKeys.END)
        assertEquals(listOf("+0xa0", "+0x%x".format(VirtualKeys.END), "-0x%x".format(VirtualKeys.END), "-0xa0"), sink.events)
    }

    @Test
    fun doubleTapLocksAModifierUntilTappedAgain() {
        keyboard.tapModifier(ModifierKey.ALT)
        now += 100
        keyboard.tapModifier(ModifierKey.ALT)
        assertEquals(ModifierState.LOCKED, keyboard.modifiers.value.getValue(ModifierKey.ALT))
        keyboard.tap(VirtualKeys.TAB)
        keyboard.tap(VirtualKeys.TAB)
        assertEquals(ModifierState.LOCKED, keyboard.modifiers.value.getValue(ModifierKey.ALT))
        now += 1000
        keyboard.tapModifier(ModifierKey.ALT)
        assertEquals(ModifierState.OFF, keyboard.modifiers.value.getValue(ModifierKey.ALT))
    }

    @Test
    fun injectedShortcutWithoutItsModifierKeyEventStillArrivesAsAShortcut() {
        // e.g. Ctrl+D delivered as one key event with META_CTRL_ON while the soft keyboard is open.
        keyboard.softKey('D'.code, setOf(ModifierKey.CTRL))
        assertEquals(listOf("+0xa2", "+0x44", "-0x44", "-0xa2"), sink.events)
        sink.events.clear()
        // The modifier was sent as its own key (held): it is not pressed a second time.
        keyboard.hardwareKey(VirtualKeys.LCONTROL, true)
        keyboard.softKey('D'.code, setOf(ModifierKey.CTRL))
        keyboard.hardwareKey(VirtualKeys.LCONTROL, false)
        assertEquals(listOf("+0xa2", "+0x44", "-0x44", "-0xa2"), sink.events)
    }

    @Test
    fun ctrlAltDeleteIsBalanced() {
        keyboard.ctrlAltDelete()
        assertEquals(listOf("+0xa2", "+0xa4", "+0x12e", "-0x12e", "-0xa4", "-0xa2"), sink.events)
    }

    @Test
    fun releaseAllLiftsHeldHardwareKeysSoNothingSticks() {
        keyboard.hardwareKey(VirtualKeys.LCONTROL, true)
        keyboard.hardwareKey(VirtualKeys.LSHIFT, true)
        keyboard.tapModifier(ModifierKey.WIN)
        keyboard.releaseAll()
        assertTrue("-0xa2" in sink.events && "-0xa0" in sink.events)
        assertTrue(keyboard.modifiers.value.values.all { it == ModifierState.OFF })
        sink.events.clear()
        keyboard.releaseAll()
        assertTrue(sink.events.isEmpty(), "nothing held any more")
    }
}
