import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricCapability.Status
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.platform.BiometricSession
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.settings.security.LockMessage
import com.nexcontrol.feature.settings.security.LockScreenContent
import com.nexcontrol.feature.settings.security.LockScreenState
import com.nexcontrol.feature.settings.security.biometricOption
import com.nexcontrol.feature.settings.security.lockMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(AndroidJUnit4::class)
class LockScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val biometricsOn = AppSettings(appLockEnabled = true, biometricUnlock = true)
    private val fingerprint = BiometricCapability(Status.AVAILABLE, BiometricKind.FINGERPRINT)

    private fun show(
        settings: AppSettings = biometricsOn,
        capability: BiometricCapability = fingerprint,
        session: BiometricSession = BiometricSession(),
        pinLockoutSeconds: Int = 0,
        onDigit: (Int) -> Unit = {},
        onBiometric: () -> Unit = {},
        focus: FocusRequester? = null,
    ) {
        val state = LockScreenState(
            message = lockMessage(wrongPin = false, settings, session),
            pinLockoutSeconds = pinLockoutSeconds,
            biometric = biometricOption(settings, capability, session),
        )
        compose.setContent {
            NexControlTheme {
                LockScreenContent(state, onDigit, {}, {}, onBiometric, focus ?: remember { FocusRequester() })
            }
        }
    }

    @Test
    fun biometricAvailableOffersTheDeviceButton() {
        var prompts = 0
        show(onBiometric = { prompts++ })
        compose.onNodeWithText("Enter your PIN").assertIsDisplayed()
        compose.onNodeWithText("Use fingerprint").assertIsDisplayed().performClick()
        assertEquals(1, prompts)
    }

    @Test
    fun theButtonUsesThePlatformWordingAndTheRightKind() {
        assertEquals("Use face", biometricOption(biometricsOn, BiometricCapability(Status.AVAILABLE, BiometricKind.FACE, buttonLabel = "Use face"), BiometricSession())?.label)
        show(capability = BiometricCapability(Status.AVAILABLE, BiometricKind.FACE))
        compose.onNodeWithText("Use face unlock").assertIsDisplayed()
    }

    @Test
    fun lockoutHidesBiometricsUntilThePinIsUsed() {
        show(session = BiometricSession(lockedOut = true))
        compose.onNodeWithText("Too many attempts, use your PIN").assertIsDisplayed()
        compose.onNodeWithText("Use fingerprint").assertDoesNotExist()
    }

    @Test
    fun nothingEnrolledMeansPinOnly() {
        assertNull(biometricOption(biometricsOn, BiometricCapability(Status.NOT_ENROLLED, BiometricKind.FINGERPRINT), BiometricSession()))
        show(capability = BiometricCapability(Status.NOT_ENROLLED, BiometricKind.FINGERPRINT))
        compose.onNodeWithText("Enter your PIN").assertIsDisplayed()
        compose.onNodeWithText("Use fingerprint").assertDoesNotExist()
    }

    @Test
    fun noHardwareMeansPinOnly() {
        assertNull(biometricOption(biometricsOn, BiometricCapability.None, BiometricSession()))
        show(capability = BiometricCapability.None)
        compose.onNodeWithText("Use biometrics").assertDoesNotExist()
        compose.onNodeWithText("Use fingerprint").assertDoesNotExist()
    }

    @Test
    fun changedBiometricsExplainWhyThePinIsNeeded() {
        val settings = AppSettings(appLockEnabled = true, biometricUnlock = false, biometricsChanged = true)
        assertEquals(LockMessage.BIOMETRICS_CHANGED, lockMessage(false, settings, BiometricSession()))
        show(settings = settings)
        compose.onNodeWithText(
            "Biometrics were changed on this device. Unlock with your PIN to turn biometric unlock back on.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Use fingerprint").assertDoesNotExist()
    }

    @Test
    fun biometricsSwitchedOffMeansPinOnly() {
        assertNull(biometricOption(AppSettings(appLockEnabled = true), fingerprint, BiometricSession()))
    }

    @Test
    fun aWrongPinWinsOverBiometricNotices() {
        assertEquals(LockMessage.WRONG_PIN, lockMessage(true, biometricsOn, BiometricSession(lockedOut = true)))
    }

    @Test
    fun aPinLockoutDisablesThePad() {
        show(pinLockoutSeconds = 30)
        compose.onNodeWithText("Too many attempts. Try again in 30 s.").assertIsDisplayed()
        compose.onNodeWithText("5").assertIsNotEnabled()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theFocusedPadTakesAHardwareKeyboard() {
        val digits = mutableListOf<Int>()
        val focus = FocusRequester()
        show(onDigit = { digits += it }, focus = focus)
        compose.runOnIdle { focus.requestFocus() }
        compose.onRoot().performKeyInput {
            pressKey(Key.Four)
            pressKey(Key.NumPad2)
        }
        compose.runOnIdle { assertEquals(listOf(4, 2), digits) }
    }
}
