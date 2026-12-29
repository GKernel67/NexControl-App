import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricCapability.Status
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.settings.security.AppLockCard
import com.nexcontrol.feature.settings.security.AppLockCardActions
import com.nexcontrol.feature.settings.security.AppLockCardState
import com.nexcontrol.feature.settings.security.UnlockGuard
import com.nexcontrol.feature.settings.security.UnlockMethod
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class AppLockCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val actions = AppLockCardActions(
        onLockChange = { events += "lock:$it" },
        onUnlockMethod = { events += "method:$it" },
        onSetUpBiometrics = { events += "setUp" },
        onRequireUnlockChange = { events += "require:$it" },
        onChangePin = { events += "changePin" },
        onLockNow = { events += "lockNow" },
    )
    private val lockOn = AppSettings(appLockEnabled = true)
    private val fingerprint = BiometricCapability(Status.AVAILABLE, BiometricKind.FINGERPRINT)

    private fun show(state: AppLockCardState) = compose.setContent {
        NexControlTheme { Column(Modifier.verticalScroll(rememberScrollState())) { AppLockCard(state, actions) } }
    }

    @Test
    fun lockOffShowsOnlyTheSwitch() {
        show(AppLockCardState(AppSettings(), hasPin = false, capability = fingerprint))
        compose.onNodeWithText("App lock").assertIsDisplayed()
        compose.onNodeWithText("PIN + fingerprint").assertDoesNotExist()
        compose.onNodeWithText("Lock after").assertDoesNotExist()
        compose.onNodeWithText("App lock").performClick()
        assertEquals(listOf("lock:true"), events)
    }

    @Test
    fun pinAndBiometricsAreOneChoice() {
        show(AppLockCardState(lockOn, hasPin = true, capability = fingerprint))
        compose.onNodeWithText("PIN").assertIsSelected()
        compose.onNodeWithText("PIN + fingerprint").performClick()
        compose.onNodeWithText("Lock after").assertIsDisplayed()
        compose.onNodeWithText("Change PIN").performScrollTo().performClick()
        compose.onNodeWithText("Lock now").performScrollTo().performClick()
        assertEquals(listOf("method:${UnlockMethod.PIN_AND_BIOMETRICS}", "changePin", "lockNow"), events)
    }

    @Test
    fun switchingBackToPinOnly() {
        show(AppLockCardState(lockOn.copy(biometricUnlock = true), hasPin = true, capability = BiometricCapability(Status.AVAILABLE, BiometricKind.FACE)))
        compose.onNodeWithText("PIN + face").assertIsSelected()
        compose.onNodeWithText("PIN").performClick()
        assertEquals(listOf("method:${UnlockMethod.PIN}"), events)
    }

    @Test
    fun nothingEnrolledOffersSetUpInsteadOfADisabledSwitch() {
        show(AppLockCardState(lockOn, hasPin = true, capability = BiometricCapability(Status.NOT_ENROLLED, BiometricKind.FINGERPRINT)))
        compose.onNodeWithText("PIN + fingerprint").assertDoesNotExist()
        compose.onNodeWithText("Set up fingerprint").assertIsDisplayed().performClick()
        assertEquals(listOf("setUp"), events)
    }

    @Test
    fun noHardwareHidesBiometricsEntirely() {
        show(AppLockCardState(lockOn, hasPin = true, capability = BiometricCapability.None))
        compose.onNodeWithText("Unlock with").assertDoesNotExist()
        compose.onNodeWithText("Set up fingerprint").assertDoesNotExist()
        compose.onNodeWithText("PIN + biometrics").assertDoesNotExist()
        compose.onNodeWithText("Lock after").assertIsDisplayed()
    }

    @Test
    fun weakFaceAndChangedBiometricsAreExplained() {
        show(
            AppLockCardState(
                lockOn.copy(biometricsChanged = true),
                hasPin = true,
                capability = fingerprint.copy(weakFaceIgnored = true),
            ),
        )
        compose.onNodeWithText("Face unlock on this phone isn't secure enough for NexControl; fingerprint works.").assertIsDisplayed()
        compose.onNodeWithText("Biometrics were changed on this device", substring = true).assertIsDisplayed()
        compose.onNodeWithText("PIN").assertIsSelected()
    }

    @Test
    fun busyEnablingDisablesTheChoice() {
        show(AppLockCardState(lockOn, hasPin = true, capability = fingerprint, busy = true))
        compose.onNodeWithText("PIN + fingerprint").assertIsNotEnabled()
    }

    @Test
    fun sensitiveActionToggleDefaultsOn() {
        show(AppLockCardState(lockOn, hasPin = true, capability = fingerprint))
        compose.onNodeWithText("Require unlock for sensitive actions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Require unlock for sensitive actions").performClick()
        assertEquals(listOf("require:false"), events)
    }

    @Test
    fun guardRunsTheActionOnlyAfterConfirmation() {
        val scope = TestScope(UnconfinedTestDispatcher())
        var ran = 0
        val open = UnlockGuard(scope) { false }
        open.require { ran++ }
        assertEquals(1, ran, "no re-authentication needed: runs at once")

        val guarded = UnlockGuard(scope) { true }
        guarded.require { ran++ }
        assertNotNull(guarded.pending)
        guarded.finish(confirmed = false)
        assertNull(guarded.pending)
        assertEquals(1, ran, "cancelled: never runs")

        guarded.require { ran++ }
        guarded.finish(confirmed = true)
        assertEquals(2, ran)
        assertTrue(guarded.pending == null)
    }
}
