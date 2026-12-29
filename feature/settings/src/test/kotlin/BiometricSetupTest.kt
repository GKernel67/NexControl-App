import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricCapability.Status
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.settings.R
import com.nexcontrol.feature.settings.security.BiometricOfferStep
import com.nexcontrol.feature.settings.security.enableProblem
import com.nexcontrol.feature.settings.security.offerBiometricsAfterPin
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class BiometricSetupTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(capability: BiometricCapability, problem: Int? = null) = compose.setContent {
        NexControlTheme {
            BiometricOfferStep(
                capability = capability,
                busy = false,
                problem = problem,
                onEnable = { calls += "enable" },
                onSetUp = { calls += "setUp" },
                onNotNow = { calls += "notNow" },
            )
        }
    }

    @Test
    fun offersEnableAndNotNowAfterThePin() {
        show(BiometricCapability(Status.AVAILABLE, BiometricKind.FINGERPRINT))
        compose.onNodeWithText("Unlock with biometrics?").assertIsDisplayed()
        compose.onNodeWithText("Open NexControl with your fingerprint", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Enable").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf("enable", "notNow"), calls)
    }

    @Test
    fun nothingEnrolledOffersTheSystemEnrolment() {
        show(BiometricCapability(Status.NOT_ENROLLED, BiometricKind.FINGERPRINT))
        compose.onNodeWithText("Enable").assertDoesNotExist()
        compose.onNodeWithText("Set up fingerprint").assertIsDisplayed().performClick()
        assertEquals(listOf("setUp"), calls)
    }

    @Test
    fun weakFaceIsExplainedNotSilentlyDropped() {
        show(BiometricCapability(Status.AVAILABLE, BiometricKind.FINGERPRINT, weakFaceIgnored = true))
        compose.onNodeWithText("Face unlock on this phone isn't secure enough for NexControl; fingerprint works.").assertIsDisplayed()
    }

    @Test
    fun aFailedEnableSaysWhy() {
        show(BiometricCapability(Status.AVAILABLE, BiometricKind.FACE), problem = enableProblem(BiometricResult.Lockout))
        compose.onNodeWithText("Too many attempts", substring = true).assertIsDisplayed()
        assertNull(enableProblem(BiometricResult.Cancelled(byUser = true)), "cancelling needs no message")
        assertEquals(R.string.biometric_enable_failed, enableProblem(BiometricResult.Failed))
    }

    @Test
    fun theStepIsOfferedOnlyWhenItCanHelp() {
        val off = AppSettings(appLockEnabled = true)
        assertTrue(offerBiometricsAfterPin(off, BiometricCapability(Status.AVAILABLE)))
        assertTrue(offerBiometricsAfterPin(off, BiometricCapability(Status.NOT_ENROLLED)))
        assertFalse(offerBiometricsAfterPin(off, BiometricCapability.None), "no sensor: skipped")
        assertFalse(offerBiometricsAfterPin(off, BiometricCapability(Status.UNAVAILABLE)))
        assertFalse(offerBiometricsAfterPin(off.copy(biometricUnlock = true), BiometricCapability(Status.AVAILABLE)), "changing the PIN keeps biometrics")
    }
}
