package com.nexcontrol.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.LockTimeout
import com.nexcontrol.core.model.NotificationCategory
import com.nexcontrol.core.model.ThemeMode
import com.nexcontrol.core.model.ThemePalette
import com.nexcontrol.core.security.PinAttemptState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Preferences-backed settings. The PIN is stored only as an Argon2id hash; the app never needs the PIN
 * itself after verification.
 */
class DataStoreSettingsRepository @Inject constructor(
    private val store: DataStore<Preferences>,
) : SettingsRepository {

    private object Keys {
        val onboarding = booleanPreferencesKey("onboarding_completed")
        val theme = stringPreferencesKey("theme_mode")
        val themePalette = stringPreferencesKey("theme_palette")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val lockEnabled = booleanPreferencesKey("app_lock_enabled")
        val biometric = booleanPreferencesKey("biometric_unlock")
        val biometricsChanged = booleanPreferencesKey("biometrics_changed")
        val sensitiveReauth = booleanPreferencesKey("require_unlock_sensitive")
        val lockTimeout = stringPreferencesKey("lock_timeout")
        val secureScreen = booleanPreferencesKey("secure_screen")
        val suggestions = booleanPreferencesKey("command_suggestions")
        val suggestionsHistory = booleanPreferencesKey("suggestions_history")
        val safeMode = booleanPreferencesKey("sql_safe_mode")
        val reducedMotion = booleanPreferencesKey("reduced_motion")
        val advanced = booleanPreferencesKey("show_advanced")
        val notifications = stringSetPreferencesKey("notifications")
        val liveMonitoring = booleanPreferencesKey("live_automation_monitoring")
        val maskAddresses = booleanPreferencesKey("mask_addresses")
        val pinHash = stringPreferencesKey("pin_hash")
        val pinFailures = intPreferencesKey("pin_failures")
        val pinLockedUntil = longPreferencesKey("pin_locked_until")
        val biometricToken = stringPreferencesKey("biometric_token")
    }

    override val settings: Flow<AppSettings> = store.data.map(::toSettings)

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val updated = transform(toSettings(prefs))
            prefs[Keys.onboarding] = updated.onboardingCompleted
            prefs[Keys.theme] = updated.themeMode.name
            prefs[Keys.themePalette] = updated.themePalette.name
            prefs[Keys.dynamicColor] = updated.dynamicColor
            prefs[Keys.lockEnabled] = updated.appLockEnabled
            prefs[Keys.biometric] = updated.biometricUnlock
            prefs[Keys.biometricsChanged] = updated.biometricsChanged
            prefs[Keys.sensitiveReauth] = updated.requireUnlockForSensitiveActions
            prefs[Keys.lockTimeout] = updated.lockTimeout.name
            prefs[Keys.secureScreen] = updated.secureScreen
            prefs[Keys.suggestions] = updated.commandSuggestions
            prefs[Keys.suggestionsHistory] = updated.suggestionsFromHistory
            prefs[Keys.safeMode] = updated.sqlSafeModeDefault
            prefs[Keys.reducedMotion] = updated.reducedMotion
            prefs[Keys.advanced] = updated.showAdvancedSettings
            prefs[Keys.notifications] = updated.enabledNotifications.map { it.name }.toSet()
            prefs[Keys.liveMonitoring] = updated.liveAutomationMonitoring
            prefs[Keys.maskAddresses] = updated.maskAddressesInDiagnostics
        }
    }

    override suspend fun pinHash(): String? = store.data.first()[Keys.pinHash]

    override suspend fun setPinHash(encoded: String?) {
        store.edit { prefs ->
            if (encoded == null) prefs.remove(Keys.pinHash) else prefs[Keys.pinHash] = encoded
        }
    }

    override suspend fun pinAttemptState(): PinAttemptState {
        val prefs = store.data.first()
        return PinAttemptState(prefs[Keys.pinFailures] ?: 0, prefs[Keys.pinLockedUntil] ?: 0)
    }

    override suspend fun setPinAttemptState(state: PinAttemptState) {
        store.edit { prefs ->
            prefs[Keys.pinFailures] = state.failedAttempts
            prefs[Keys.pinLockedUntil] = state.lockedUntilMillis
        }
    }

    override suspend fun biometricToken(): String? = store.data.first()[Keys.biometricToken]

    override suspend fun setBiometricToken(encoded: String?) {
        store.edit { prefs ->
            if (encoded == null) prefs.remove(Keys.biometricToken) else prefs[Keys.biometricToken] = encoded
        }
    }

    private fun toSettings(p: Preferences): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            onboardingCompleted = p[Keys.onboarding] ?: defaults.onboardingCompleted,
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: defaults.themeMode,
            themePalette = p[Keys.themePalette]?.let { runCatching { ThemePalette.valueOf(it) }.getOrNull() } ?: defaults.themePalette,
            dynamicColor = p[Keys.dynamicColor] ?: defaults.dynamicColor,
            appLockEnabled = p[Keys.lockEnabled] ?: defaults.appLockEnabled,
            biometricUnlock = p[Keys.biometric] ?: defaults.biometricUnlock,
            biometricsChanged = p[Keys.biometricsChanged] ?: defaults.biometricsChanged,
            requireUnlockForSensitiveActions = p[Keys.sensitiveReauth] ?: defaults.requireUnlockForSensitiveActions,
            lockTimeout = p[Keys.lockTimeout]?.let { runCatching { LockTimeout.valueOf(it) }.getOrNull() } ?: defaults.lockTimeout,
            secureScreen = p[Keys.secureScreen] ?: defaults.secureScreen,
            commandSuggestions = p[Keys.suggestions] ?: defaults.commandSuggestions,
            suggestionsFromHistory = p[Keys.suggestionsHistory] ?: defaults.suggestionsFromHistory,
            sqlSafeModeDefault = p[Keys.safeMode] ?: defaults.sqlSafeModeDefault,
            reducedMotion = p[Keys.reducedMotion] ?: defaults.reducedMotion,
            showAdvancedSettings = p[Keys.advanced] ?: defaults.showAdvancedSettings,
            enabledNotifications = p[Keys.notifications]
                ?.mapNotNull { runCatching { NotificationCategory.valueOf(it) }.getOrNull() }?.toSet()
                ?: defaults.enabledNotifications,
            liveAutomationMonitoring = p[Keys.liveMonitoring] ?: defaults.liveAutomationMonitoring,
            maskAddressesInDiagnostics = p[Keys.maskAddresses] ?: defaults.maskAddressesInDiagnostics,
        )
    }
}
