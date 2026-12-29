package com.nexcontrol.feature.settings

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.SecurityInfo
import com.nexcontrol.core.domain.VaultProtection
import com.nexcontrol.core.domain.repository.CommandHistoryRepository
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.feature.settings.security.enableProblem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val lockManager: AppLockManager,
    private val commandHistory: CommandHistoryRepository,
    private val securityInfo: SecurityInfo,
) : ViewModel() {

    val settings: StateFlow<AppSettings?> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    private val _vault = MutableStateFlow(VaultProtection.UNKNOWN)
    val vault: StateFlow<VaultProtection> = _vault.asStateFlow()

    private val _hasPin = MutableStateFlow(false)
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    init {
        viewModelScope.launch {
            _vault.value = withContext(Dispatchers.Default) { securityInfo.vaultProtection() }
            _hasPin.value = lockManager.hasPin()
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { settingsRepository.update(transform) }

    fun disableLock() = viewModelScope.launch {
        lockManager.disableLock()
        _hasPin.value = false
    }

    fun lockNow() = lockManager.lockNow()

    private val _capability = MutableStateFlow(BiometricCapability.None)
    val capability: StateFlow<BiometricCapability> = _capability.asStateFlow()

    /** Enabling biometrics in progress, or why it did not work (a string resource). */
    data class BiometricUi(val busy: Boolean = false, val problem: Int? = null)

    private val _biometric = MutableStateFlow(BiometricUi())
    val biometric: StateFlow<BiometricUi> = _biometric.asStateFlow()

    fun refreshCapability() {
        _capability.value = lockManager.biometricCapability()
    }

    /** One confirming prompt creates the key; only then does the card show "PIN + biometrics". */
    fun enableBiometrics(activity: FragmentActivity) = viewModelScope.launch {
        _biometric.value = BiometricUi(busy = true)
        val result = lockManager.enableBiometrics(activity)
        _biometric.value = BiometricUi(problem = enableProblem(result))
        refreshCapability()
    }

    fun disableBiometrics() = viewModelScope.launch {
        lockManager.disableBiometrics()
        _biometric.value = BiometricUi()
    }

    fun clearCommandHistory() = viewModelScope.launch { commandHistory.clearAll() }

    fun refreshPin() = viewModelScope.launch { _hasPin.value = lockManager.hasPin() }

    private companion object { const val STOP_MS = 5_000L }
}
