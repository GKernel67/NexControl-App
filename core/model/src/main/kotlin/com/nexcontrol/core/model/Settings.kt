package com.nexcontrol.core.model

enum class LockTimeout(val millis: Long?) {
    IMMEDIATELY(0),
    AFTER_1_MINUTE(60_000),
    AFTER_5_MINUTES(5 * 60_000),
    AFTER_15_MINUTES(15 * 60_000),
    NEVER(null),
}

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
enum class ThemePalette { BLUE, AMBER, GREEN, VIOLET }

enum class NotificationCategory { CONNECTIVITY, DATABASE, DEVICES, AUTOMATION, SESSIONS }

data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themePalette: ThemePalette = ThemePalette.BLUE,
    val dynamicColor: Boolean = false,
    val appLockEnabled: Boolean = false,
    val biometricUnlock: Boolean = false,
    /**
     * Biometric unlock was switched off because a fingerprint or face was added or removed on the device
     * (its Keystore key was invalidated); the PIN is required once and re-enabling is offered.
     */
    val biometricsChanged: Boolean = false,
    /** Ask for the PIN or biometrics again before a sensitive action (backup export, turning the lock off). */
    val requireUnlockForSensitiveActions: Boolean = true,
    val lockTimeout: LockTimeout = LockTimeout.AFTER_1_MINUTE,
    /** FLAG_SECURE: hide content in Recents and block screenshots. */
    val secureScreen: Boolean = true,
    val commandSuggestions: Boolean = true,
    val suggestionsFromHistory: Boolean = true,
    val sqlSafeModeDefault: Boolean = true,
    val reducedMotion: Boolean = false,
    val showAdvancedSettings: Boolean = false,
    val enabledNotifications: Set<NotificationCategory> = NotificationCategory.entries.toSet(),
    val liveAutomationMonitoring: Boolean = false,
    val maskAddressesInDiagnostics: Boolean = true,
)
