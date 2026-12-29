package com.nexcontrol.feature.settings.security

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.platform.BiometricSession
import com.nexcontrol.core.platform.PinResult
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LockViewModel @Inject constructor(
    private val lockManager: AppLockManager,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val session: StateFlow<BiometricSession> = lockManager.biometricSession

    private val _capability = MutableStateFlow(lockManager.biometricCapability())
    val capability: StateFlow<BiometricCapability> = _capability.asStateFlow()

    /** The device's biometrics can change while NexControl is in the background (enrolment in system settings). */
    fun refreshCapability() {
        _capability.value = lockManager.biometricCapability()
    }

    suspend fun verifyPin(pin: Secret): PinResult = lockManager.verifyPin(pin)

    suspend fun unlockWithBiometrics(activity: FragmentActivity): BiometricResult = lockManager.unlockWithBiometrics(activity)

    suspend fun enableBiometrics(activity: FragmentActivity): BiometricResult = lockManager.enableBiometrics(activity)

    fun dismissBiometricsChanged() {
        viewModelScope.launch { lockManager.dismissBiometricsChanged() }
    }
}

/** The line under the title; PIN problems win over biometric notices. */
enum class LockMessage { ENTER_PIN, WRONG_PIN, BIOMETRIC_LOCKOUT, BIOMETRICS_CHANGED }

/** How the biometric button looks: the device's own wording (API 31+) or ours for [kind]. */
@Immutable
data class BiometricOption(val kind: BiometricKind, val label: String? = null)

@Immutable
data class LockScreenState(
    val pinLength: Int = 0,
    val message: LockMessage = LockMessage.ENTER_PIN,
    /** Seconds left in a PIN lockout after too many wrong PINs; the pad is disabled meanwhile. */
    val pinLockoutSeconds: Int = 0,
    /** Null when biometrics are not offered right now (off, locked out, changed, nothing enrolled, no sensor). */
    val biometric: BiometricOption? = null,
)

/**
 * Biometrics are offered only while switched on, not changed on the device since, usable right now (strong
 * biometrics enrolled) and not locked out after too many attempts. Otherwise the lock screen is PIN only.
 */
fun biometricOption(settings: AppSettings?, capability: BiometricCapability, session: BiometricSession): BiometricOption? =
    BiometricOption(capability.kind, capability.buttonLabel).takeIf {
        settings != null && settings.appLockEnabled && settings.biometricUnlock && !settings.biometricsChanged &&
            capability.available && !session.lockedOut
    }

fun lockMessage(wrongPin: Boolean, settings: AppSettings?, session: BiometricSession): LockMessage = when {
    wrongPin -> LockMessage.WRONG_PIN
    session.lockedOut -> LockMessage.BIOMETRIC_LOCKOUT
    settings?.biometricsChanged == true -> LockMessage.BIOMETRICS_CHANGED
    else -> LockMessage.ENTER_PIN
}

/**
 * Full-screen lock. Rendered *instead of* app content, so nothing sensitive is composed behind it.
 * The PIN is accumulated in a CharArray-backed builder and wiped after each attempt.
 *
 * Biometrics are prompted automatically once the activity is resumed and has window focus: on a cold
 * start and on every return to the locked app. Choosing "Use PIN" (or dismissing the prompt) stops the
 * automatic prompt until the app locks again; the button stays for a manual retry.
 */
@Composable
fun LockScreen(viewModel: LockViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val capability by viewModel.capability.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as? FragmentActivity
    val scope = rememberCoroutineScope()
    var prompting by remember { mutableStateOf(false) }
    val pinFocus = remember { FocusRequester() }

    val option = biometricOption(settings, capability, session).takeIf { activity != null }
    val biometricOffered = option != null

    suspend fun promptBiometric() {
        if (prompting || activity == null) return
        prompting = true
        try {
            val result = viewModel.unlockWithBiometrics(activity)
            // "Use PIN" or a dismissed prompt: straight to the PIN pad, without a message.
            if (result is BiometricResult.Cancelled && result.byUser) runCatching { pinFocus.requestFocus() }
        } finally {
            prompting = false
        }
    }

    // A fingerprint may have been enrolled (or removed) while NexControl was in the background.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshCapability()
        onPauseOrDispose { }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(lifecycleOwner, biometricOffered, session.dismissed) {
        if (!biometricOffered || session.dismissed) return@LaunchedEffect
        // Restarts on every resume (cold start, return after the timeout) and is cancelled when the activity
        // pauses, which also cancels a prompt still on screen; never prompts before the window has focus.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            promptBiometric()
        }
    }

    PinUnlock(
        title = stringResource(R.string.lock_title),
        notice = lockMessage(wrongPin = false, settings, session),
        biometric = option,
        verify = viewModel::verifyPin,
        onVerified = {},
        onBiometric = { scope.launch { promptBiometric() } },
        pinFocus = pinFocus,
    )
}

/**
 * PIN entry shared by the lock screen and the "Confirm it's you" dialog: the digits live in a wipeable
 * buffer, and [verify] goes through the lock manager (one attempt counter and lockout for both).
 */
@Composable
internal fun PinUnlock(
    title: String,
    notice: LockMessage,
    biometric: BiometricOption?,
    verify: suspend (Secret) -> PinResult,
    onVerified: () -> Unit,
    onBiometric: () -> Unit,
    pinFocus: FocusRequester,
    onClose: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val pin = remember { StringBuilder() }
    var length by remember { mutableIntStateOf(0) }
    var wrongPin by remember { mutableStateOf(false) }
    var lockedUntil by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    fun clearPin() {
        for (i in pin.indices) pin.setCharAt(i, '\u0000')
        pin.setLength(0)
        length = 0
    }

    fun submit() {
        if (length == 0) return
        val secret = Secret.of(CharArray(pin.length) { pin[it] })
        clearPin()
        scope.launch {
            when (val result = verify(secret)) {
                PinResult.Success -> {
                    wrongPin = false
                    onVerified()
                }
                is PinResult.Wrong -> {
                    wrongPin = true
                    lockedUntil = System.currentTimeMillis() + result.lockedForMillis
                }
                is PinResult.LockedOut -> lockedUntil = System.currentTimeMillis() + result.remainingMillis
            }
        }
    }

    LaunchedEffect(lockedUntil) {
        while (System.currentTimeMillis() < lockedUntil) {
            now = System.currentTimeMillis()
            delay(TICK_MS)
        }
        now = System.currentTimeMillis()
    }

    LockScreenContent(
        state = LockScreenState(
            pinLength = length,
            message = if (wrongPin) LockMessage.WRONG_PIN else notice,
            pinLockoutSeconds = ((lockedUntil - now) / 1000).toInt().coerceAtLeast(0),
            biometric = biometric,
        ),
        onDigit = { d ->
            if (pin.length < MAX_PIN) {
                pin.append(('0'.code + d).toChar())
                length = pin.length
                wrongPin = false
            }
        },
        onDelete = {
            if (pin.isNotEmpty()) {
                pin.setCharAt(pin.length - 1, '\u0000')
                pin.setLength(pin.length - 1)
                length = pin.length
            }
        },
        onSubmit = ::submit,
        onBiometric = onBiometric,
        pinFocus = pinFocus,
        title = title,
        onClose = onClose,
    )
}

@Composable
fun LockScreenContent(
    state: LockScreenState,
    onDigit: (Int) -> Unit,
    onDelete: () -> Unit,
    onSubmit: () -> Unit,
    onBiometric: () -> Unit,
    pinFocus: FocusRequester = remember { FocusRequester() },
    title: String = stringResource(R.string.lock_title),
    onClose: (() -> Unit)? = null,
) {
    val padEnabled = state.pinLockoutSeconds == 0
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                val problem = state.pinLockoutSeconds > 0 || state.message == LockMessage.WRONG_PIN || state.message == LockMessage.BIOMETRIC_LOCKOUT
                Text(
                    when {
                        state.pinLockoutSeconds > 0 -> stringResource(R.string.pin_locked_out, state.pinLockoutSeconds)
                        else -> stringResource(
                            when (state.message) {
                                LockMessage.ENTER_PIN -> R.string.pin_enter
                                LockMessage.WRONG_PIN -> R.string.pin_wrong
                                LockMessage.BIOMETRIC_LOCKOUT -> R.string.lock_biometric_lockout
                                LockMessage.BIOMETRICS_CHANGED -> R.string.lock_biometrics_changed
                            },
                        )
                    },
                    color = if (problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
                // Focusable so "Use PIN" can move focus here and a hardware keyboard can type the PIN.
                val padLabel = stringResource(R.string.pin_pad_label)
                Box(
                    Modifier
                        .semantics { contentDescription = padLabel }
                        .focusRequester(pinFocus)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || !padEnabled) return@onPreviewKeyEvent false
                            val digit = DIGIT_KEYS.indexOfFirst { event.key in it }
                            when {
                                digit >= 0 -> onDigit(digit)
                                event.key == Key.Backspace -> onDelete()
                                event.key == Key.Enter || event.key == Key.NumPadEnter -> onSubmit()
                                else -> return@onPreviewKeyEvent false
                            }
                            true
                        }
                        .focusable(),
                ) {
                    PinPad(length = state.pinLength, onDigit = onDigit, onDelete = onDelete, onSubmit = onSubmit, enabled = padEnabled)
                }
                state.biometric?.let { option ->
                    OutlinedButton(onClick = onBiometric, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
                        Icon(option.kind.icon, contentDescription = null)
                        Text(option.label ?: stringResource(option.kind.buttonLabel), Modifier.padding(start = Spacing.sm))
                    }
                }
            }
            if (onClose != null) {
                IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).padding(Spacing.sm)) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(com.nexcontrol.core.ui.R.string.ui_close))
                }
            }
        }
    }
}

/**
 * Shown once the app is unlocked with the PIN after the device's biometrics changed: one tap creates a
 * new key (confirmed by one prompt), or "Not now".
 */
@Composable
fun BiometricsChangedPrompt(viewModel: LockViewModel = hiltViewModel()) {
    val activity = LocalActivity.current as? FragmentActivity
    val capability by viewModel.capability.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshCapability()
        onPauseOrDispose { }
    }
    val host = activity?.takeIf { capability.available }
    AlertDialog(
        onDismissRequest = viewModel::dismissBiometricsChanged,
        icon = { Icon(capability.kind.icon, contentDescription = null) },
        title = { Text(stringResource(R.string.reenable_biometrics_title)) },
        text = { Text(stringResource(if (host != null) R.string.reenable_biometrics_message else R.string.reenable_biometrics_enrol_first)) },
        confirmButton = {
            if (host != null) {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                viewModel.enableBiometrics(host)
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.reenable_biometrics_confirm)) }
            }
        },
        dismissButton = { TextButton(onClick = viewModel::dismissBiometricsChanged) { Text(stringResource(R.string.action_not_now)) } },
    )
}

/** The icon for a biometric kind: fingerprint, face, or a generic "verified" shield. */
val BiometricKind.icon: ImageVector
    get() = when (this) {
        BiometricKind.FINGERPRINT -> Icons.Outlined.Fingerprint
        BiometricKind.FACE -> Icons.Outlined.Face
        BiometricKind.GENERIC -> Icons.Outlined.VerifiedUser
    }

/** Our wording when the platform does not provide its own (before Android 12). */
val BiometricKind.buttonLabel: Int
    get() = when (this) {
        BiometricKind.FINGERPRINT -> R.string.biometric_use_fingerprint
        BiometricKind.FACE -> R.string.biometric_use_face
        BiometricKind.GENERIC -> R.string.pin_use_biometric
    }

private val DIGIT_KEYS = listOf(
    setOf(Key.Zero, Key.NumPad0), setOf(Key.One, Key.NumPad1), setOf(Key.Two, Key.NumPad2), setOf(Key.Three, Key.NumPad3),
    setOf(Key.Four, Key.NumPad4), setOf(Key.Five, Key.NumPad5), setOf(Key.Six, Key.NumPad6), setOf(Key.Seven, Key.NumPad7),
    setOf(Key.Eight, Key.NumPad8), setOf(Key.Nine, Key.NumPad9),
)

private const val MAX_PIN = 12
private const val TICK_MS = 500L
