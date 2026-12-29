import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.rdp.input.KeySink
import com.nexcontrol.feature.rdp.input.RdpKeyboard
import com.nexcontrol.feature.rdp.ui.RdpExtraKeys
import com.nexcontrol.protocol.freerdp.VirtualKeys
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class RdpExtraKeysTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private var now = 0L
    private val keyboard = RdpKeyboard(
        object : KeySink {
            override fun key(virtualKey: Int, down: Boolean) {
                events += "${if (down) "+" else "-"}0x%x".format(virtualKey)
            }

            override fun unicode(codeUnit: Char) {
                events += "u:$codeUnit"
            }
        },
    ) { now }

    private fun show() = compose.setContent { NexControlTheme { RdpExtraKeys(keyboard) } }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test
    fun stickyCtrlCombinesWithTheNextKey() {
        show()
        compose.onNodeWithContentDescription("Ctrl").performClick().assert(state("On for the next key"))
        compose.onNodeWithContentDescription("Esc").performClick()
        assertEquals(listOf("+0xa2", "+0x1b", "-0x1b", "-0xa2"), events)
        compose.onNodeWithContentDescription("Ctrl").assert(state("Off"))
    }

    @Test
    fun doubleTapLocksShiftUntilTappedAgain() {
        show()
        compose.onNodeWithContentDescription("Shift").performClick()
        now += 100
        compose.onNodeWithContentDescription("Shift").performClick().assert(state("Locked"))
        compose.onNodeWithContentDescription("End").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Shift").performScrollTo().assert(state("Locked"))
        now += 1_000
        compose.onNodeWithContentDescription("Shift").performClick().assert(state("Off"))
        val end = "0x%x".format(VirtualKeys.END)
        assertEquals(listOf("+0xa0", "+$end", "-$end", "-0xa0"), events)
    }

    @Test
    fun functionKeysAreOnTheSecondPage() {
        show()
        compose.onNodeWithText("F5").assertDoesNotExist()
        compose.onNodeWithContentDescription("Function keys F1 to F12").performClick()
        compose.onNodeWithText("F5").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("+0x74", "-0x74"), events)
    }

    @Test
    fun ctrlAltDelIsOneButton() {
        show()
        compose.onNodeWithContentDescription("Ctrl+Alt+Del").performScrollTo().performClick()
        val del = "0x%x".format(VirtualKeys.DELETE)
        assertEquals(listOf("+0xa2", "+0xa4", "+$del", "-$del", "-0xa4", "-0xa2"), events)
    }
}
