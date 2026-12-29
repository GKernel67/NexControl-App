package com.nexcontrol.core.security

import com.nexcontrol.core.model.LockTimeout
import kotlin.math.min

/**
 * Pure state machine for the application lock. The Android layer feeds it lifecycle events and
 * renders the lock screen while [isLocked] is true; keeping the policy here makes it unit-testable.
 */
class AppLockController(initiallyLocked: Boolean) {

    var isLocked: Boolean = initiallyLocked
        private set

    private var backgroundedAt: Long? = null

    fun onBackgrounded(nowMillis: Long, enabled: Boolean, timeout: LockTimeout) {
        if (!enabled) return
        backgroundedAt = nowMillis
        if (timeout == LockTimeout.IMMEDIATELY) isLocked = true
    }

    /** Returns true when the lock screen must be shown. */
    fun onForegrounded(nowMillis: Long, enabled: Boolean, timeout: LockTimeout): Boolean {
        if (!enabled) {
            isLocked = false
            backgroundedAt = null
            return false
        }
        val since = backgroundedAt
        backgroundedAt = null
        val limit = timeout.millis
        if (since != null && limit != null && nowMillis - since >= limit) isLocked = true
        // A clock that went backwards must not be a way around the lock.
        if (since != null && limit != null && nowMillis < since) isLocked = true
        return isLocked
    }

    fun lockNow() {
        isLocked = true
    }

    fun unlock() {
        isLocked = false
    }
}

/** Persisted brute-force protection for PIN entry. */
data class PinAttemptState(val failedAttempts: Int = 0, val lockedUntilMillis: Long = 0) {

    fun remainingLockoutMillis(nowMillis: Long): Long = (lockedUntilMillis - nowMillis).coerceAtLeast(0)

    fun registerFailure(nowMillis: Long): PinAttemptState {
        val failures = failedAttempts + 1
        val lockout = if (failures >= FREE_ATTEMPTS) {
            val exponent = min(failures - FREE_ATTEMPTS, MAX_EXPONENT)
            min(BASE_LOCKOUT_MILLIS shl exponent, MAX_LOCKOUT_MILLIS)
        } else {
            0L
        }
        return PinAttemptState(failures, if (lockout > 0) nowMillis + lockout else 0)
    }

    fun registerSuccess(): PinAttemptState = PinAttemptState()

    companion object {
        const val FREE_ATTEMPTS = 5
        const val BASE_LOCKOUT_MILLIS = 30_000L
        const val MAX_LOCKOUT_MILLIS = 15 * 60_000L
        private const val MAX_EXPONENT = 10
    }
}
