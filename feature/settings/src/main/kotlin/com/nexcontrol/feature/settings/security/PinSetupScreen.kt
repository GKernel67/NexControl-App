package com.nexcontrol.feature.settings.security

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.security.PinHasher
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PinSetupViewModel @Inject constructor(
    private val lockManager: AppLockManager,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _capability = MutableStateFlow(lockManager.biometricCapability())
    val capability: StateFlow<BiometricCapability> = _capability.asStateFlow()

    fun refreshCapability() {
        _capability.value = lockManager.biometricCapability()
    }

    suspend fun save(pin: Secret) {
        lockManager.setPin(pin)
        settings.update { it.copy(appLockEnabled = true) }
    }

    suspend fun shouldOfferBiometrics(): Boolean = offerBiometricsAfterPin(settings.current(), lockManager.biometricCapability())

    suspend fun enableBiometrics(activity: FragmentActivity): BiometricResult = lockManager.enableBiometrics(activity)
}

/**
 * Two-step PIN creation; digits live only in a wipeable buffer until hashed with Argon2id. Then, when the
 * device can do strong biometrics, "Unlock with biometrics?" (used from Settings and from onboarding).
 * A task on top of the app, so it closes with ✕.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinSetupScreen(onDone: () -> Unit, onBack: () -> Unit, viewModel: PinSetupViewModel = hiltViewModel()) {
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current as? FragmentActivity
    val capability by viewModel.capability.collectAsStateWithLifecycle()
    val entry = remember { StringBuilder() }
    var first by remember { mutableStateOf<CharArray?>(null) }
    var length by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    // The PIN is saved before the biometric step, so that step survives recreation; PIN digits never do.
    var offeringBiometrics by rememberSaveable { mutableStateOf(false) }
    var enabling by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }

    LifecycleResumeEffect(viewModel) {
        viewModel.refreshCapability()
        onPauseOrDispose { }
    }
    val enrol = rememberBiometricEnrollment(onReturn = viewModel::refreshCapability)

    fun wipe(sb: StringBuilder) {
        for (i in sb.indices) sb.setCharAt(i, '\u0000')
        sb.setLength(0)
    }

    fun submit() {
        val current = CharArray(entry.length) { entry[it] }
        wipe(entry)
        length = 0
        val firstEntry = first
        if (firstEntry == null) {
            first = current
            error = false
        } else if (firstEntry.contentEquals(current)) {
            firstEntry.fill('\u0000')
            first = null
            scope.launch {
                viewModel.save(Secret.of(current))
                current.fill('\u0000')
                if (viewModel.shouldOfferBiometrics()) offeringBiometrics = true else onDone()
            }
        } else {
            firstEntry.fill('\u0000')
            current.fill('\u0000')
            first = null
            error = true
        }
    }

    // Leaving the biometric step finishes the flow (the PIN is already set); it never returns to PIN entry.
    BackHandler(enabled = offeringBiometrics, onBack = onDone)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = if (offeringBiometrics) onDone else onBack) {
                        Icon(Icons.Filled.Close, stringResource(com.nexcontrol.core.ui.R.string.ui_close))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
        ) {
            if (offeringBiometrics) {
                BiometricOfferStep(
                    capability = capability,
                    busy = enabling,
                    problem = problem,
                    onEnable = {
                        val host = activity ?: return@BiometricOfferStep
                        scope.launch {
                            enabling = true
                            problem = null
                            try {
                                val result = viewModel.enableBiometrics(host)
                                if (result == BiometricResult.Success) onDone() else problem = enableProblem(result)
                            } finally {
                                enabling = false
                            }
                        }
                    },
                    onSetUp = enrol,
                    onNotNow = onDone,
                )
                return@Column
            }
            Text(
                stringResource(if (first == null) R.string.pin_create_title else R.string.pin_confirm_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                stringResource(if (error) R.string.pin_mismatch else R.string.pin_create_message),
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            PinPad(
                length = length,
                onDigit = { d ->
                    if (entry.length < PinHasher.MAX_PIN_LENGTH) {
                        entry.append(('0'.code + d).toChar())
                        length = entry.length
                    }
                },
                onDelete = {
                    if (entry.isNotEmpty()) {
                        entry.setLength(entry.length - 1)
                        length = entry.length
                    }
                },
                onSubmit = { if (length >= PinHasher.MIN_PIN_LENGTH) submit() },
            )
        }
    }
}
