import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.domain.testing.InMemorySettingsRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.LockTimeout
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricGate
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.platform.BiometricPurpose
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.platform.LockState
import com.nexcontrol.core.platform.PinResult
import com.nexcontrol.core.security.PinHasher
import com.nexcontrol.core.security.Secret
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Returns queued results and records what the lock manager asked for. */
private class FakeBiometricGate(var capability: BiometricCapability = BiometricCapability(BiometricCapability.Status.AVAILABLE, BiometricKind.FINGERPRINT)) : BiometricGate {
    val results = ArrayDeque<BiometricResult>()
    var authenticateCalls = 0
    var enrollCalls = 0
    var disableCalls = 0

    override fun capability() = capability

    override suspend fun enroll(activity: FragmentActivity): BiometricResult {
        enrollCalls++
        return results.removeFirstOrNull() ?: BiometricResult.Success
    }

    override suspend fun authenticate(activity: FragmentActivity, purpose: BiometricPurpose): BiometricResult {
        authenticateCalls++
        return results.removeFirstOrNull() ?: BiometricResult.Success
    }

    override suspend fun disable() {
        disableCalls++
    }
}

private val noOwner = object : LifecycleOwner {
    override val lifecycle get() = throw UnsupportedOperationException()
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AppLockManagerTest {
    private val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    private val clock = Clock.fixed(Instant.parse("2026-10-13T10:00:00Z"), ZoneOffset.UTC)
    private val hasher = PinHasher(PinHasher.Params(memoryKiB = 64, iterations = 1, parallelism = 1))
    private var elapsed = 1_000_000L

    private class Setup(val manager: AppLockManager, val settings: InMemorySettingsRepository, val gate: FakeBiometricGate)

    private suspend fun setup(scope: CoroutineScope, settings: AppSettings = AppSettings(appLockEnabled = true, biometricUnlock = true)): Setup {
        val repository = InMemorySettingsRepository(settings)
        val gate = FakeBiometricGate()
        val manager = AppLockManager(repository, hasher, clock, gate, scope, { elapsed })
        manager.setPin(Secret.of("1234"))
        manager.load()
        return Setup(manager, repository, gate)
    }

    @Test
    fun biometricSuccessUnlocksAndResetsPinAttempts() = runTest {
        val s = setup(backgroundScope)
        assertEquals(LockState.LOCKED, s.manager.state.value)
        repeat(2) { assertIs<PinResult.Wrong>(s.manager.verifyPin(Secret.of("0000"))) }
        assertEquals(2, s.settings.pinAttemptState().failedAttempts)

        assertEquals(BiometricResult.Success, s.manager.unlockWithBiometrics(activity))

        assertEquals(LockState.UNLOCKED, s.manager.state.value)
        assertEquals(0, s.settings.pinAttemptState().failedAttempts)
    }

    @Test
    fun pinUnlockTakesTheSamePath() = runTest {
        val s = setup(backgroundScope)
        assertIs<PinResult.Wrong>(s.manager.verifyPin(Secret.of("0000")))
        assertEquals(PinResult.Success, s.manager.verifyPin(Secret.of("1234")))
        assertEquals(LockState.UNLOCKED, s.manager.state.value)
        assertEquals(0, s.settings.pinAttemptState().failedAttempts)
    }

    @Test
    fun biometricErrorsLeaveTheAppLocked() = runTest {
        val s = setup(backgroundScope)
        val errors = listOf(
            BiometricResult.Cancelled(byUser = true),
            BiometricResult.Cancelled(byUser = false),
            BiometricResult.Failed,
            BiometricResult.Unavailable,
            BiometricResult.Busy,
            BiometricResult.Lockout,
        )
        errors.forEach { error ->
            s.gate.results += error
            s.manager.unlockWithBiometrics(activity)
            assertEquals(LockState.LOCKED, s.manager.state.value, "$error")
        }
    }

    @Test
    fun cancellingStopsTheAutomaticPromptUntilTheNextLock() = runTest {
        val s = setup(backgroundScope)
        s.gate.results += BiometricResult.Cancelled(byUser = false)
        s.manager.unlockWithBiometrics(activity)
        assertFalse(s.manager.biometricSession.value.dismissed, "the system cancelling (app left) is not the user's choice")

        s.gate.results += BiometricResult.Cancelled(byUser = true)
        s.manager.unlockWithBiometrics(activity)
        assertTrue(s.manager.biometricSession.value.dismissed)

        s.manager.verifyPin(Secret.of("1234"))
        s.manager.lockNow()
        assertFalse(s.manager.biometricSession.value.dismissed, "a new lock prompts again")
    }

    @Test
    fun lockoutHidesBiometricsUntilThePinIsUsed() = runTest {
        val s = setup(backgroundScope)
        s.gate.results += BiometricResult.Lockout
        s.manager.unlockWithBiometrics(activity)
        assertTrue(s.manager.biometricSession.value.lockedOut)
        assertFalse(s.manager.biometricUnlockUsable())

        assertEquals(BiometricResult.Unavailable, s.manager.unlockWithBiometrics(activity))
        assertEquals(1, s.gate.authenticateCalls, "no prompt while locked out")

        assertEquals(PinResult.Success, s.manager.verifyPin(Secret.of("1234")))
        assertFalse(s.manager.biometricSession.value.lockedOut)
        assertTrue(s.manager.biometricUnlockUsable())
    }

    @Test
    fun invalidatedKeyTurnsBiometricsOffAndRequiresThePin() = runTest {
        val s = setup(backgroundScope)
        s.gate.results += BiometricResult.KeyInvalidated
        assertEquals(BiometricResult.KeyInvalidated, s.manager.unlockWithBiometrics(activity))

        assertEquals(LockState.LOCKED, s.manager.state.value)
        val settings = s.settings.current()
        assertFalse(settings.biometricUnlock)
        assertTrue(settings.biometricsChanged)
        assertEquals(1, s.gate.disableCalls, "the dead key and its token are deleted")

        assertEquals(BiometricResult.Unavailable, s.manager.unlockWithBiometrics(activity))
        assertEquals(1, s.gate.authenticateCalls, "only the PIN works now")
        assertEquals(PinResult.Success, s.manager.verifyPin(Secret.of("1234")))
        assertEquals(LockState.UNLOCKED, s.manager.state.value)

        // One tap to turn it back on: a new key, confirmed by one prompt.
        assertEquals(BiometricResult.Success, s.manager.enableBiometrics(activity))
        assertTrue(s.settings.current().biometricUnlock)
        assertFalse(s.settings.current().biometricsChanged)
    }

    @Test
    fun enablingBiometricsNeedsAPinAndAConfirmedPrompt() = runTest {
        val s = setup(backgroundScope, AppSettings(appLockEnabled = true))
        s.gate.results += BiometricResult.Cancelled(byUser = true)
        assertEquals(BiometricResult.Cancelled(byUser = true), s.manager.enableBiometrics(activity))
        assertFalse(s.settings.current().biometricUnlock)

        assertEquals(BiometricResult.Success, s.manager.enableBiometrics(activity))
        assertTrue(s.settings.current().biometricUnlock)

        s.manager.disableLock()
        assertEquals(BiometricResult.Unavailable, s.manager.enableBiometrics(activity))
        assertEquals(2, s.gate.enrollCalls, "no PIN, no biometric unlock")
    }

    @Test
    fun disablingThePinDisablesBiometrics() = runTest {
        val s = setup(backgroundScope)
        s.manager.disableLock()
        val settings = s.settings.current()
        assertFalse(settings.appLockEnabled)
        assertFalse(settings.biometricUnlock)
        assertNull(s.settings.pinHash())
        assertEquals(1, s.gate.disableCalls)
        assertEquals(LockState.UNLOCKED, s.manager.state.value)
        assertEquals(BiometricResult.Unavailable, s.manager.unlockWithBiometrics(activity))
        assertEquals(0, s.gate.authenticateCalls)
    }

    @Test
    fun sensitiveActionConfirmationNeverChangesTheLockState() = runTest {
        val s = setup(backgroundScope)
        s.manager.verifyPin(Secret.of("1234"))
        assertTrue(s.manager.sensitiveActionsNeedUnlock())
        s.gate.results += BiometricResult.Cancelled(byUser = true)
        assertEquals(BiometricResult.Cancelled(byUser = true), s.manager.confirmWithBiometrics(activity))
        assertEquals(LockState.UNLOCKED, s.manager.state.value)

        s.settings.update { it.copy(requireUnlockForSensitiveActions = false) }
        assertFalse(s.manager.sensitiveActionsNeedUnlock())
    }

    private fun TestScope.background(manager: AppLockManager, seconds: Long) {
        manager.onStop(noOwner)
        runCurrent()
        elapsed += seconds * 1000
        manager.onStart(noOwner)
        runCurrent()
    }

    @Test
    fun lockTimeoutBehaviourIsUnchanged() = runTest {
        val s = setup(backgroundScope, AppSettings(appLockEnabled = true, lockTimeout = LockTimeout.AFTER_1_MINUTE))
        s.manager.verifyPin(Secret.of("1234"))

        background(s.manager, seconds = 30)
        assertEquals(LockState.UNLOCKED, s.manager.state.value, "within the timeout")
        background(s.manager, seconds = 61)
        assertEquals(LockState.LOCKED, s.manager.state.value, "past the timeout")

        s.manager.verifyPin(Secret.of("1234"))
        s.settings.update { it.copy(lockTimeout = LockTimeout.IMMEDIATELY) }
        runCurrent()
        s.manager.onStop(noOwner)
        runCurrent()
        assertEquals(LockState.LOCKED, s.manager.state.value, "immediately on leaving")

        s.manager.verifyPin(Secret.of("1234"))
        s.settings.update { it.copy(lockTimeout = LockTimeout.NEVER) }
        runCurrent()
        background(s.manager, seconds = 24 * 3600)
        assertEquals(LockState.UNLOCKED, s.manager.state.value, "never")
    }

    @Test
    fun returningPastTheTimeoutLocksBeforeAnythingElseRuns() = runTest {
        val s = setup(backgroundScope, AppSettings(appLockEnabled = true, lockTimeout = LockTimeout.AFTER_1_MINUTE))
        s.manager.verifyPin(Secret.of("1234"))
        runCurrent()
        s.manager.onStop(noOwner)
        elapsed += 120_000
        s.manager.onStart(noOwner)
        // No dispatcher turn in between: the lock screen must be there for the very first frame.
        assertEquals(LockState.LOCKED, s.manager.state.value)
    }
}
