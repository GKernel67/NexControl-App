package com.nexcontrol.core.platform

import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity

/** Which strong biometric the device offers, for the lock screen's icon and wording. */
enum class BiometricKind { FINGERPRINT, FACE, GENERIC }

/** What the device can do for strong (Class 3) biometrics right now. */
data class BiometricCapability(
    val status: Status,
    val kind: BiometricKind = BiometricKind.GENERIC,
    /**
     * The device also has face unlock, but only Class 2 (weak): it is not offered for NexControl, and the
     * user is told why instead of being silently given fingerprint only.
     */
    val weakFaceIgnored: Boolean = false,
    /** The platform's own button label for strong biometrics ("Use fingerprint"), API 31+; null → app strings. */
    val buttonLabel: String? = null,
) {
    enum class Status {
        /** Strong biometrics are enrolled and usable. */
        AVAILABLE,

        /** A strong sensor exists but nothing is enrolled: offer the system enrolment screen. */
        NOT_ENROLLED,

        /** No strong sensor: biometric unlock is not offered at all. */
        NO_HARDWARE,

        /** The sensor exists but cannot be used right now (busy, security update required, unknown). */
        UNAVAILABLE,
    }

    val available: Boolean get() = status == Status.AVAILABLE

    companion object {
        val None = BiometricCapability(Status.NO_HARDWARE)
    }
}

/** Why a prompt is shown; selects its title and its negative button. */
enum class BiometricPurpose { UNLOCK, ENABLE, CONFIRM_ACTION }

sealed interface BiometricResult {
    /** Unlock/confirm: the authenticated key decrypted the stored token. Enable: a new token was stored. */
    data object Success : BiometricResult

    /** "Use PIN", a dismissed prompt or a timeout ([byUser]), or the system cancelled it (app left the screen). */
    data class Cancelled(val byUser: Boolean) : BiometricResult

    /** Too many failed attempts (temporarily or until the device is unlocked): only the PIN works now. */
    data object Lockout : BiometricResult

    /** No usable sensor or nothing enrolled right now: fall back to the PIN without a message. */
    data object Unavailable : BiometricResult

    /** A fingerprint or face was added or removed since biometric unlock was set up; its key is gone for good. */
    data object KeyInvalidated : BiometricResult

    /** A prompt is already showing; a second one is never stacked on top. */
    data object Busy : BiometricResult

    /** Any other failure, including a cipher that did not decrypt the stored token. */
    data object Failed : BiometricResult
}

/**
 * Biometric unlock bound to a Keystore key, not to a callback: [authenticate] succeeds only when the
 * cipher returned by the system prompt decrypts the token stored by [enroll]. Behind an interface so
 * the lock policy and screens can be tested with a fake.
 */
interface BiometricGate {
    /** Cheap; call again after the user returns from the system's enrolment screen. */
    fun capability(): BiometricCapability

    /** Creates a new key and token, confirmed by one prompt. Biometric unlock may be switched on after [BiometricResult.Success]. */
    suspend fun enroll(activity: FragmentActivity): BiometricResult

    /** Prompts and verifies the token. Never shows a second prompt while one is open. */
    suspend fun authenticate(activity: FragmentActivity, purpose: BiometricPurpose = BiometricPurpose.UNLOCK): BiometricResult

    /** Deletes the key and the stored token. */
    suspend fun disable()
}

/**
 * Maps a [BiometricPrompt] error code to what the app does about it. A single unrecognised touch is not an
 * error at all (onAuthenticationFailed): the system prompt gives that feedback itself and keeps listening.
 */
fun biometricErrorResult(code: Int): BiometricResult = when (code) {
    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
    BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_TIMEOUT,
    -> BiometricResult.Cancelled(byUser = true)
    BiometricPrompt.ERROR_CANCELED -> BiometricResult.Cancelled(byUser = false)
    BiometricPrompt.ERROR_LOCKOUT,
    BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
    -> BiometricResult.Lockout
    BiometricPrompt.ERROR_HW_UNAVAILABLE,
    BiometricPrompt.ERROR_HW_NOT_PRESENT,
    BiometricPrompt.ERROR_NO_BIOMETRICS,
    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
    BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED,
    -> BiometricResult.Unavailable
    else -> BiometricResult.Failed
}
