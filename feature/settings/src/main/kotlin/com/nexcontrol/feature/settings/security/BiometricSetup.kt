package com.nexcontrol.feature.settings.security

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.platform.BiometricCapability
import com.nexcontrol.core.platform.BiometricEnrollment
import com.nexcontrol.core.platform.BiometricKind
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R

/** Offered right after a PIN is created: when the device has (or could enrol) strong biometrics and they are off. */
fun offerBiometricsAfterPin(settings: AppSettings, capability: BiometricCapability): Boolean =
    !settings.biometricUnlock &&
        (capability.status == BiometricCapability.Status.AVAILABLE || capability.status == BiometricCapability.Status.NOT_ENROLLED)

/** What to tell the user after "Enable" did not switch biometrics on; null when nothing needs saying. */
fun enableProblem(result: BiometricResult): Int? = when (result) {
    BiometricResult.Success, is BiometricResult.Cancelled -> null
    BiometricResult.Lockout -> R.string.biometric_enable_lockout
    BiometricResult.Unavailable -> R.string.biometric_enable_unavailable
    BiometricResult.KeyInvalidated, BiometricResult.Busy, BiometricResult.Failed -> R.string.biometric_enable_failed
}

/**
 * Opens the system screen for enrolling a fingerprint (or another strong biometric) and calls [onReturn]
 * when the user comes back, so the caller can re-read what the device offers.
 */
@Composable
fun rememberBiometricEnrollment(onReturn: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onReturn() }
    return {
        BiometricEnrollment.intents().firstOrNull { intent ->
            try {
                launcher.launch(intent)
                true
            } catch (e: ActivityNotFoundException) {
                false
            }
        }
    }
}

/** The step after creating a PIN: "Unlock with biometrics?" with Enable (one confirming prompt) or Not now. */
@Composable
fun BiometricOfferStep(
    capability: BiometricCapability,
    busy: Boolean,
    problem: Int?,
    onEnable: () -> Unit,
    onSetUp: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.widthIn(max = 480.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Icon(
                capability.kind.icon,
                contentDescription = null,
                modifier = Modifier.padding(Spacing.xl).size(72.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Text(
            stringResource(R.string.biometric_offer_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(
                when (capability.kind) {
                    BiometricKind.FINGERPRINT -> R.string.biometric_offer_message_fingerprint
                    BiometricKind.FACE -> R.string.biometric_offer_message_face
                    BiometricKind.GENERIC -> R.string.biometric_offer_message_generic
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (capability.weakFaceIgnored) {
            Text(
                stringResource(R.string.biometric_weak_face),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (capability.status == BiometricCapability.Status.NOT_ENROLLED) {
            Text(
                stringResource(R.string.biometric_offer_not_enrolled),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        problem?.let {
            Text(
                stringResource(it),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (capability.status == BiometricCapability.Status.NOT_ENROLLED) {
            Button(onClick = onSetUp, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)) {
                Text(stringResource(R.string.biometric_set_up_fingerprint))
            }
        } else {
            Button(onClick = onEnable, enabled = !busy && capability.available, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget)) {
                Text(stringResource(R.string.biometric_offer_enable))
            }
        }
        TextButton(onClick = onNotNow, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
            Text(stringResource(R.string.action_not_now))
        }
    }
}
