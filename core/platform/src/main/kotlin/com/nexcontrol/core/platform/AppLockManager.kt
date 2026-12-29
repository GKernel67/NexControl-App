package com.nexcontrol.core.platform

import android.os.SystemClock
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.LockTimeout
import com.nexcontrol.core.security.AppLockController
import com.nexcontrol.core.security.PinAttemptState
import com.nexcontrol.core.security.PinHasher
import com.nexcontrol.core.security.Secret
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

enum class LockState { LOADING, LOCKED, UNLOCKED }

sealed interface PinResult {
    data object Success : PinResult
    data class Wrong(val lockedForMillis: Long) : PinResult
    data class LockedOut(val remainingMillis: Long) : PinResult
}

/** Biometric unlock in the current lock session (from locking until the next unlock). */
data class BiometricSession(
    /** Too many failed attempts: biometrics stay hidden until the PIN has been used. */
    val lockedOut: Boolean = false,
    /** The user chose "Use PIN" or dismissed the prompt: no automatic prompt again until the app locks again. */
    val dismissed: Boolean = false,
)

/**
 * Applies the app-lock policy to the real process lifecycle. Uses the monotonic clock for the
 * background timeout (wall clock changes cannot bypass it) and the wall clock only for persisted
 * PIN lockouts, which must survive restarts.
 *
 * The PIN is the root of trust. Biometric unlock is a faster way in that only exists while a PIN does,
 * and a verified PIN and a verified biometric unlock take the same path ([unlockVerified]).
 */
@Singleton
class AppLockManager internal constructor(
    private val settings: SettingsRepository,
    private val pinHasher: PinHasher,
    private val clock: Clock,
    private val biometrics: BiometricGate,
    private val scope: CoroutineScope,
    private val elapsedRealtime: () -> Long,
) : DefaultLifecycleObserver {

    @Inject
    constructor(settings: SettingsRepository, pinHasher: PinHasher, clock: Clock, biometrics: BiometricGate) : this(
        settings,
        pinHasher,
        clock,
        biometrics,
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        SystemClock::elapsedRealtime,
    )

    private val controller = AppLockController(initiallyLocked = true)
    private val _state = MutableStateFlow(LockState.LOADING)
    private val _biometricSession = MutableStateFlow(BiometricSession())

    /**
     * The settings as last read, kept hot so a return from the background is judged synchronously in
     * onStart: the lock screen is in place before the first frame, so neither the previous screen nor the
     * target of a launcher shortcut is ever drawn unlocked.
     */
    private val latestSettings = settings.settings.stateIn(scope, SharingStarted.Eagerly, null)

    @Volatile
    private var pinSet: Boolean? = null

    /** LOADING until settings are read; the UI keeps the splash screen up meanwhile. */
    val state: StateFlow<LockState> = _state.asStateFlow()

    val biometricSession: StateFlow<BiometricSession> = _biometricSession.asStateFlow()

    fun start() {
        scope.launch { load() }
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    internal suspend fun load() {
        val enabled = settings.current().appLockEnabled && hasPin()
        synchronized(controller) {
            if (!enabled) controller.unlock()
            publish()
        }
    }

    private data class LockPolicy(val enabled: Boolean, val timeout: LockTimeout)

    private fun cachedPolicy(): LockPolicy? {
        val s = latestSettings.value ?: return null
        val pin = pinSet ?: return null
        return LockPolicy(s.appLockEnabled && pin, s.lockTimeout)
    }

    private suspend fun freshPolicy(): LockPolicy {
        val s = settings.current()
        return LockPolicy(s.appLockEnabled && hasPin(), s.lockTimeout)
    }

    /** Runs [apply] now when the policy is known, else as soon as the settings are read. */
    private fun withPolicy(apply: (LockPolicy) -> Unit) {
        val cached = cachedPolicy()
        if (cached != null) apply(cached) else scope.launch { apply(freshPolicy()) }
    }

    /** Callers hold the controller's lock: PIN checks finish on a background thread, lifecycle events arrive on main. */
    private fun publish() {
        val next = if (controller.isLocked) LockState.LOCKED else LockState.UNLOCKED
        // Each time the app locks, the lock screen may prompt for biometrics once more.
        if (next == LockState.LOCKED && _state.value != LockState.LOCKED) _biometricSession.update { it.copy(dismissed = false) }
        _state.value = next
    }

    override fun onStop(owner: LifecycleOwner) {
        val now = elapsedRealtime()
        withPolicy { policy ->
            synchronized(controller) {
                controller.onBackgrounded(now, policy.enabled, policy.timeout)
                if (_state.value != LockState.LOADING) publish()
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        val now = elapsedRealtime()
        withPolicy { policy ->
            synchronized(controller) {
                controller.onForegrounded(now, policy.enabled, policy.timeout)
                if (_state.value != LockState.LOADING) publish()
            }
        }
    }

    suspend fun hasPin(): Boolean = (settings.pinHash() != null).also { pinSet = it }

    suspend fun verifyPin(pin: Secret): PinResult = withContext(Dispatchers.Default) {
        try {
            val now = clock.millis()
            val attempts = settings.pinAttemptState()
            val remaining = attempts.remainingLockoutMillis(now)
            if (remaining > 0) return@withContext PinResult.LockedOut(remaining)
            val hash = settings.pinHash() ?: return@withContext PinResult.Success
            if (pinHasher.verify(pin, hash)) {
                unlockVerified()
                PinResult.Success
            } else {
                val next = attempts.registerFailure(now)
                settings.setPinAttemptState(next)
                NexLog.w(TAG) { "Incorrect PIN (attempt ${next.failedAttempts})" }
                PinResult.Wrong(next.remainingLockoutMillis(now))
            }
        } finally {
            pin.wipe()
        }
    }

    /** What the device offers for strong biometrics now (for icons, labels and the settings card). */
    fun biometricCapability(): BiometricCapability = biometrics.capability()

    /** True when the lock screen may offer biometrics: switched on, not changed on the device, not locked out. */
    suspend fun biometricUnlockUsable(): Boolean {
        val s = settings.current()
        return s.appLockEnabled && s.biometricUnlock && !s.biometricsChanged && !_biometricSession.value.lockedOut && hasPin()
    }

    /** Shows the biometric prompt on the lock screen; unlocks only when the Keystore token verifies. */
    suspend fun unlockWithBiometrics(activity: FragmentActivity): BiometricResult {
        if (!biometricUnlockUsable()) return BiometricResult.Unavailable
        val result = biometrics.authenticate(activity, BiometricPurpose.UNLOCK)
        when (result) {
            BiometricResult.Success -> unlockVerified()
            BiometricResult.Failed -> _biometricSession.update { it.copy(dismissed = true) }
            is BiometricResult.Cancelled -> if (result.byUser) _biometricSession.update { it.copy(dismissed = true) }
            else -> onBiometricProblem(result)
        }
        return result
    }

    /**
     * Re-authentication before a sensitive action while unlocked. Never changes the lock state; the PIN
     * alternative is [verifyPin], so both go through the same attempt counter and lockout.
     */
    suspend fun confirmWithBiometrics(activity: FragmentActivity): BiometricResult {
        if (!biometricUnlockUsable()) return BiometricResult.Unavailable
        val result = biometrics.authenticate(activity, BiometricPurpose.CONFIRM_ACTION)
        onBiometricProblem(result)
        return result
    }

    /** Whether a sensitive action must be confirmed with the PIN or biometrics first. */
    suspend fun sensitiveActionsNeedUnlock(): Boolean {
        val s = settings.current()
        return s.requireUnlockForSensitiveActions && s.appLockEnabled && hasPin()
    }

    /** Creates the biometric key after one confirming prompt. Needs a PIN: biometrics never replace it. */
    suspend fun enableBiometrics(activity: FragmentActivity): BiometricResult {
        if (!hasPin() || !settings.current().appLockEnabled) return BiometricResult.Unavailable
        val result = biometrics.enroll(activity)
        if (result == BiometricResult.Success) {
            settings.update { it.copy(biometricUnlock = true, biometricsChanged = false) }
            _biometricSession.value = BiometricSession()
        }
        return result
    }

    suspend fun disableBiometrics() {
        biometrics.disable()
        settings.update { it.copy(biometricUnlock = false, biometricsChanged = false) }
    }

    /** "Not now" on the offer to turn biometric unlock back on after the device's biometrics changed. */
    suspend fun dismissBiometricsChanged() {
        settings.update { it.copy(biometricsChanged = false) }
    }

    suspend fun setPin(pin: Secret) = withContext(Dispatchers.Default) {
        try {
            settings.setPinHash(pinHasher.hash(pin))
            pinSet = true
            settings.setPinAttemptState(PinAttemptState())
        } finally {
            pin.wipe()
        }
    }

    /** Turning the PIN off turns biometric unlock off too: it cannot exist without the PIN. */
    suspend fun disableLock() {
        settings.setPinHash(null)
        pinSet = false
        biometrics.disable()
        settings.update { it.copy(appLockEnabled = false, biometricUnlock = false, biometricsChanged = false) }
        synchronized(controller) {
            controller.unlock()
            publish()
        }
    }

    fun lockNow() {
        synchronized(controller) {
            controller.lockNow()
            publish()
        }
    }

    /** The one way in for a verified PIN or a verified biometric: clears the PIN attempt counter, then unlocks. */
    private suspend fun unlockVerified() {
        settings.setPinAttemptState(PinAttemptState())
        synchronized(controller) {
            _biometricSession.value = BiometricSession()
            controller.unlock()
            publish()
        }
    }

    private suspend fun onBiometricProblem(result: BiometricResult) {
        when (result) {
            BiometricResult.Lockout -> _biometricSession.update { it.copy(lockedOut = true) }
            // A fingerprint or face was added or removed: the key is gone. The PIN is required once, then
            // biometric unlock can be switched back on (new key).
            BiometricResult.KeyInvalidated -> {
                biometrics.disable()
                settings.update { it.copy(biometricUnlock = false, biometricsChanged = true) }
            }
            else -> Unit
        }
    }

    private companion object { const val TAG = "AppLock" }
}
