import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.settings.onboarding.OnboardingScreen
import com.nexcontrol.feature.settings.security.PinPad
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class SecurityUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun pinPadNeverRevealsDigits() {
        val digits = mutableListOf<Int>()
        var submitted = false
        compose.setContent {
            var length by remember { mutableIntStateOf(0) }
            NexControlTheme {
                PinPad(length, onDigit = { digits += it; length++ }, onDelete = { length-- }, onSubmit = { submitted = true })
            }
        }
        listOf("1", "9", "8", "4").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithContentDescription("4 of up to 12 digits entered").assertIsDisplayed()
        compose.onNodeWithContentDescription("Unlock").performClick()
        assertEquals(listOf(1, 9, 8, 4), digits)
        assertTrue(submitted)
    }

    @Test
    fun onboardingCanBeSkippedEntirely() {
        var finished = false
        val added = mutableListOf<ConnectionKind>()
        compose.setContent {
            NexControlTheme { OnboardingScreen(onSetupPin = {}, onAddConnection = { added += it }, onFinish = { finished = true }) }
        }
        compose.onNodeWithText("Get started").performClick()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Start using NexControl").performClick()
        assertTrue(finished)
        assertTrue(added.isEmpty())
    }

    @Test
    fun onboardingSkipIsAlwaysAvailableAndDotsAnnounceTheStep() {
        var finished = false
        compose.setContent {
            NexControlTheme { OnboardingScreen(onSetupPin = {}, onAddConnection = {}, onFinish = { finished = true }) }
        }
        compose.onNodeWithContentDescription("Page 1 of 4").assertIsDisplayed()
        compose.onNodeWithText("Get started").performClick()
        compose.onNodeWithContentDescription("Page 2 of 4").assertIsDisplayed()
        compose.onNodeWithText("Skip").performClick()
        assertTrue(finished)
    }
}
