import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.feature.ssh.terminal.TerminalView
import com.nexcontrol.feature.ssh.terminal.TerminalViewListener
import com.nexcontrol.protocol.terminal.KeyModifiers
import com.nexcontrol.protocol.terminal.TerminalEmulator
import com.nexcontrol.protocol.terminal.TerminalKey
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TerminalViewTest {
    private val sent = mutableListOf<String>()
    private var grid: Pair<Int, Int>? = null
    private var sticky = KeyModifiers.NONE

    private val listener = object : TerminalViewListener {
        override fun onInput(bytes: ByteArray) { sent += String(bytes) }
        override fun onTyped(text: String) = Unit
        override fun onEditingKey(key: TerminalKey, modifiers: KeyModifiers) = Unit
        override fun onLineCancelled() = Unit
        override fun onGridSizeChanged(columns: Int, rows: Int) { grid = columns to rows }
        override fun onFontSizeChanged(sp: Float) = Unit
        override fun onCopy(text: String) = Unit
        override fun onPasteRequested() = Unit
        override fun takeStickyModifiers(): KeyModifiers = sticky.also { sticky = KeyModifiers.NONE }
    }

    private fun view(): TerminalView = TerminalView(ApplicationProvider.getApplicationContext(), listener).apply {
        emulator = TerminalEmulator(80, 24)
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, 1600)
    }

    @Test
    fun reportsGridSizeFromLayout() {
        view()
        val (cols, rows) = grid!!
        assertTrue(cols > 10 && rows > 4)
    }

    @Test
    fun hardwareKeysAreEncoded() {
        val v = view()
        v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        v.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F5))
        assertEquals(listOf("\u001b[A", "\u0003", "\u001b[15~"), sent)
    }

    @Test
    fun imeTextIsSentAndStickyCtrlApplies() {
        val v = view()
        val connection = v.onCreateInputConnection(EditorInfo())
        connection.commitText("ls -la\n", 1)
        sticky = KeyModifiers(ctrl = true)
        connection.commitText("d", 1)
        assertEquals(listOf("ls -la\r", "\u0004"), sent)
    }

    @Test
    fun imeDisablesSuggestionsAndLearning() {
        val info = EditorInfo()
        view().onCreateInputConnection(info)
        assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertTrue(info.inputType and android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
    }
}
