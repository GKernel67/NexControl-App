import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.core.model.RdpOrientation
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.rdp.session.RdpStats
import com.nexcontrol.feature.rdp.ui.RdpToolbar
import com.nexcontrol.feature.rdp.ui.RdpToolbarActions
import com.nexcontrol.feature.rdp.ui.RdpToolbarState
import com.nexcontrol.feature.rdp.ui.ZoomPreset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class RdpToolbarTest {
    @get:Rule
    val compose = createComposeRule()

    private class Recorder : RdpToolbarActions {
        val calls = mutableListOf<String>()
        var onToggleMode: () -> Unit = {}
        var onToggleKeyboard: () -> Unit = {}
        override fun toggleKeyboard() {
            calls += "keyboard"
            onToggleKeyboard()
        }
        override fun toggleMode() {
            calls += "mode"
            onToggleMode()
        }
        override fun toggleExtraKeys() {
            calls += "extraKeys"
        }
        override fun zoom(preset: ZoomPreset) {
            calls += "zoom:$preset"
        }
        override fun orientation(orientation: RdpOrientation) {
            calls += "orientation:$orientation"
        }
        override fun toggleClipboard() {
            calls += "clipboard"
        }
        override fun ctrlAltDelete() {
            calls += "cad"
        }
        override fun toggleStats() {
            calls += "stats"
        }
        override fun toggleLowBandwidth() {
            calls += "lowBandwidth"
        }
        override fun toggleFullScreen() {
            calls += "fullScreen"
        }
        override fun toggleMouseCapture() {
            calls += "capture"
        }
        override fun pictureInPicture() {
            calls += "pip"
        }
        override fun editConnection() {
            calls += "edit"
        }
        override fun home() {
            calls += "home"
        }
        override fun disconnect() {
            calls += "disconnect"
        }
    }

    private val actions = Recorder()

    /** The toolbar with live state, wired like the session screen does it. */
    private fun show(initial: RdpToolbarState = RdpToolbarState()) = compose.setContent {
        NexControlTheme {
            var state by remember { mutableStateOf(initial) }
            actions.onToggleMode = {
                state = state.copy(mode = if (state.mode == RdpInputMode.MOUSE) RdpInputMode.TOUCH else RdpInputMode.MOUSE)
            }
            actions.onToggleKeyboard = { state = state.copy(keyboardShown = !state.keyboardShown) }
            RdpToolbar(state, actions)
        }
    }

    @Test
    fun switchesBetweenMouseAndTouchMode() {
        show(RdpToolbarState(mode = RdpInputMode.MOUSE))
        compose.onNodeWithContentDescription("Mouse mode. Switch to touch mode").performClick()
        compose.onNodeWithContentDescription("Touch mode. Switch to mouse mode").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Mouse mode. Switch to touch mode").assertIsDisplayed()
        assertEquals(listOf("mode", "mode"), actions.calls)
    }

    @Test
    fun keyboardButtonReflectsTheKeyboardState() {
        show()
        compose.onNodeWithContentDescription("Show keyboard").performClick()
        compose.onNodeWithContentDescription("Hide keyboard").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show extra keys").performClick()
        assertEquals(listOf("keyboard", "extraKeys"), actions.calls)
    }

    @Test
    fun zoomMenuOffersFitActualSizeAndFill() {
        show(RdpToolbarState(zoomPercent = 54))
        compose.onNodeWithContentDescription("Zoom, 54%").performClick()
        compose.onNodeWithText("Actual size (1:1)").performClick()
        compose.onNodeWithContentDescription("Zoom, 54%").performClick()
        compose.onNodeWithText("Fill screen").performClick()
        assertEquals(listOf("zoom:ONE_TO_ONE", "zoom:FILL"), actions.calls)
    }

    @Test
    fun moreMenuHoldsSessionActions() {
        show()
        fun choose(item: String) {
            compose.onNodeWithContentDescription("More options").performClick()
            compose.onNodeWithText(item).performScrollTo().performClick()
        }
        choose("Landscape")
        choose("Ctrl+Alt+Del")
        choose("Share clipboard")
        choose("Connection statistics")
        choose("Low bandwidth mode")
        choose("Disconnect")
        assertEquals(listOf("orientation:LANDSCAPE", "cad", "clipboard", "stats", "lowBandwidth", "disconnect"), actions.calls)
    }

    /** Phone in landscape: everything is in sight without scrolling, Disconnect above all. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun moreMenuFitsALandscapePhone() {
        show(RdpToolbarState(pictureInPictureSupported = true))
        compose.onNodeWithContentDescription("More options").performClick()
        listOf("Share clipboard", "Capture physical mouse", "Picture-in-picture", "Edit connection", "Disconnect").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("Landscape").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Disconnect").performClick()
        assertEquals(listOf("orientation:LANDSCAPE", "disconnect"), actions.calls)
    }

    @Test
    fun collapsesToTheHandleAndShowsConnectionQuality() {
        show(RdpToolbarState(quality = RdpStats.Quality.GOOD))
        compose.onNodeWithContentDescription("Move toolbar. Connection quality: good").assertIsDisplayed()
        compose.onNodeWithContentDescription("Collapse toolbar").performClick()
        compose.onNodeWithContentDescription("Show keyboard").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand toolbar").performClick()
        compose.onNodeWithContentDescription("Show keyboard").assertIsDisplayed()
    }
}
