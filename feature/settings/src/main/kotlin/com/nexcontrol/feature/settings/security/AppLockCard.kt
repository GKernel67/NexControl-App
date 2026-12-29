package com.nexcontrol.feature.settings.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.LockTimeout
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricCapability.Status
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.ui.components.ChoiceChips
import com.nexcontrol.core.ui.components.SwitchRow
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R

enum class UnlockMethod { PIN, PIN_AND_BIOMETRICS }

/** Everything the App lock card needs, so it can be rendered and tested without the view model. */
data class AppLockCardState(
    val settings: AppSettings,
    val hasPin: Boolean,
    val capability: BiometricCapability,
    /** A string resource explaining why enabling biometrics did not work; null when there is nothing to say. */
    val biometricProblem: Int? = null,
    val busy: Boolean = false,
) {
    val lockOn: Boolean get() = settings.appLockEnabled && hasPin

    /** The method row is only shown when the device can do strong biometrics or they are still switched on. */
    val showMethod: Boolean get() = lockOn && (capability.available || settings.biometricUnlock)
}

class AppLockCardActions(
    val onLockChange: (Boolean) -> Unit = {},
    val onUnlockMethod: (UnlockMethod) -> Unit = {},
    val onSetUpBiometrics: () -> Unit = {},
    val onTimeout: (LockTimeout) -> Unit = {},
    val onRequireUnlockChange: (Boolean) -> Unit = {},
    val onChangePin: () -> Unit = {},
    val onLockNow: () -> Unit = {},
)

/**
 * PIN and biometrics as one "App lock" card: lock on/off, unlock method (PIN, or PIN + biometrics), lock
 * timeout, sensitive-action re-authentication, change PIN and lock now. Biometrics never appear without
 * a PIN; with no strong sensor the method is simply not offered (no disabled switch).
 */
@Composable
fun AppLockCard(state: AppLockCardState, actions: AppLockCardActions, modifier: Modifier = Modifier) {
    val s = state.settings
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                SwitchRow(
                    stringResource(R.string.settings_app_lock),
                    state.lockOn,
                    actions.onLockChange,
                    description = stringResource(R.string.settings_app_lock_desc),
                    modifier = Modifier.weight(1f),
                )
            }
            if (!state.lockOn) return@Column
            HorizontalDivider()
            if (state.showMethod) {
                Text(stringResource(R.string.settings_unlock_method), style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    UnlockMethod.entries.forEachIndexed { index, method ->
                        val selected = (method == UnlockMethod.PIN_AND_BIOMETRICS) == s.biometricUnlock
                        SegmentedButton(
                            selected = selected,
                            onClick = { if (!selected) actions.onUnlockMethod(method) },
                            enabled = !state.busy && (method == UnlockMethod.PIN || state.capability.available),
                            shape = SegmentedButtonDefaults.itemShape(index, UnlockMethod.entries.size),
                            icon = { SegmentedButtonDefaults.Icon(selected) { Icon(method.icon(state.capability.kind), contentDescription = null) } },
                            modifier = Modifier.heightIn(min = Spacing.touchTarget),
                        ) {
                            Text(stringResource(method.label(state.capability.kind)), maxLines = 1)
                        }
                    }
                }
            } else if (state.capability.status == Status.NOT_ENROLLED) {
                Note(stringResource(R.string.settings_biometric_not_enrolled))
                OutlinedButton(onClick = actions.onSetUpBiometrics, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
                    Text(stringResource(R.string.biometric_set_up_fingerprint))
                }
            } else if (state.capability.status == Status.UNAVAILABLE) {
                Note(stringResource(R.string.biometric_enable_unavailable))
            }
            if (state.capability.weakFaceIgnored) Note(stringResource(R.string.biometric_weak_face))
            if (s.biometricsChanged) Note(stringResource(R.string.settings_biometrics_changed))
            state.biometricProblem?.let {
                Text(
                    stringResource(it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            ChoiceChips(
                label = stringResource(R.string.settings_lock_timeout),
                options = LockTimeout.entries,
                selected = s.lockTimeout,
                optionLabel = {
                    stringResource(
                        when (it) {
                            LockTimeout.IMMEDIATELY -> R.string.lock_immediately
                            LockTimeout.AFTER_1_MINUTE -> R.string.lock_1
                            LockTimeout.AFTER_5_MINUTES -> R.string.lock_5
                            LockTimeout.AFTER_15_MINUTES -> R.string.lock_15
                            LockTimeout.NEVER -> R.string.lock_never
                        },
                    )
                },
                onSelect = actions.onTimeout,
            )
            SwitchRow(
                stringResource(R.string.settings_require_unlock),
                s.requireUnlockForSensitiveActions,
                actions.onRequireUnlockChange,
                description = stringResource(R.string.settings_require_unlock_desc),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = actions.onChangePin, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
                    Text(stringResource(R.string.settings_change_pin))
                }
                TextButton(onClick = actions.onLockNow, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
                    Icon(Icons.Outlined.Lock, contentDescription = null)
                    Text(stringResource(R.string.settings_lock_now), Modifier.padding(start = Spacing.sm))
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun UnlockMethod.label(kind: BiometricKind): Int = when (this) {
    UnlockMethod.PIN -> R.string.unlock_method_pin
    UnlockMethod.PIN_AND_BIOMETRICS -> when (kind) {
        BiometricKind.FINGERPRINT -> R.string.unlock_method_pin_fingerprint
        BiometricKind.FACE -> R.string.unlock_method_pin_face
        BiometricKind.GENERIC -> R.string.unlock_method_pin_biometrics
    }
}

private fun UnlockMethod.icon(kind: BiometricKind): ImageVector = when (this) {
    UnlockMethod.PIN -> Icons.Outlined.Password
    UnlockMethod.PIN_AND_BIOMETRICS -> kind.icon
}
