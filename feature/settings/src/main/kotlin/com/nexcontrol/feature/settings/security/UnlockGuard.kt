package com.nexcontrol.feature.settings.security

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.platform.BiometricSession
import com.nexcontrol.core.platform.PinResult
import com.nexcontrol.core.security.Secret
import com.nexcontrol.feature.settings.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UnlockGuardViewModel @Inject constructor(
    private val lockManager: AppLockManager,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val session: StateFlow<BiometricSession> = lockManager.biometricSession

    private val _capability = MutableStateFlow(BiometricCapability.None)
    val capability: StateFlow<BiometricCapability> = _capability.asStateFlow()

    fun refreshCapability() {
        _capability.value = lockManager.biometricCapability()
    }

    suspend fun needsUnlock(): Boolean = lockManager.sensitiveActionsNeedUnlock()

    suspend fun verifyPin(pin: Secret): PinResult = lockManager.verifyPin(pin)

    suspend fun confirmWithBiometrics(activity: FragmentActivity): BiometricResult = lockManager.confirmWithBiometrics(activity)
}

/**
 * Asks for the PIN or biometrics again before a sensitive action (export a backup, turn the app lock off)
 * when "Require unlock for sensitive actions" is on. The action runs only after a successful check.
 */
@Stable
class UnlockGuard(private val scope: CoroutineScope, private val needsUnlock: suspend () -> Boolean) {
    /** The action waiting for confirmation; the dialog is shown while it is set. */
    var pending: (() -> Unit)? by mutableStateOf(null)
        private set

    fun require(action: () -> Unit) {
        scope.launch { if (needsUnlock()) pending = action else action() }
    }

    fun finish(confirmed: Boolean) {
        val action = pending
        pending = null
        if (confirmed) action?.invoke()
    }
}

@Composable
fun rememberUnlockGuard(viewModel: UnlockGuardViewModel = hiltViewModel()): UnlockGuard {
    val scope = rememberCoroutineScope()
    return remember(viewModel, scope) { UnlockGuard(scope, viewModel::needsUnlock) }
}

/**
 * The confirmation itself: the lock screen's own PIN pad and biometric button in a full-screen dialog
 * (✕ cancels). Biometrics are prompted once when the dialog appears.
 */
@Composable
fun UnlockGuardDialog(guard: UnlockGuard, viewModel: UnlockGuardViewModel = hiltViewModel()) {
    if (guard.pending == null) return
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val capability by viewModel.capability.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as? FragmentActivity
    val scope = rememberCoroutineScope()
    val pinFocus = remember { FocusRequester() }
    var prompting by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.refreshCapability() }
    val option = biometricOption(settings, capability, session).takeIf { activity != null }

    suspend fun prompt() {
        if (prompting || activity == null) return
        prompting = true
        try {
            when (val result = viewModel.confirmWithBiometrics(activity)) {
                BiometricResult.Success -> guard.finish(confirmed = true)
                is BiometricResult.Cancelled -> if (result.byUser) runCatching { pinFocus.requestFocus() }
                else -> Unit
            }
        } finally {
            prompting = false
        }
    }

    Dialog(
        onDismissRequest = { guard.finish(confirmed = false) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(option != null) {
            if (option == null) return@LaunchedEffect
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            prompt()
        }
        PinUnlock(
            title = stringResource(R.string.reauth_title),
            notice = lockMessage(wrongPin = false, settings, session).takeIf { it == LockMessage.BIOMETRIC_LOCKOUT } ?: LockMessage.ENTER_PIN,
            biometric = option,
            verify = viewModel::verifyPin,
            onVerified = { guard.finish(confirmed = true) },
            onBiometric = { scope.launch { prompt() } },
            pinFocus = pinFocus,
            onClose = { guard.finish(confirmed = false) },
        )
    }
}
