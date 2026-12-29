package com.nexcontrol.feature.rdp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.SecretField
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.rdp.R
import com.nexcontrol.feature.rdp.session.CredentialAnswer
import com.nexcontrol.feature.rdp.session.RdpPrompt
import com.nexcontrol.protocol.rdp.RdpCertificate

/** Renders whichever question the connecting session is waiting on. */
@Composable
fun RdpPromptDialog(prompt: RdpPrompt) {
    when (prompt) {
        is RdpPrompt.Certificate -> CertificateDialog(prompt)
        is RdpPrompt.Credentials -> CredentialsDialog(prompt)
    }
}

@Composable
private fun CertificateDialog(prompt: RdpPrompt.Certificate) {
    val cert = prompt.certificate
    val target = HostAddress.format(cert.host, cert.port)
    val details = certificateDetails(cert)
    val previous = prompt.previousFingerprint
    if (previous == null) {
        AlertDialog(
            onDismissRequest = { prompt.answer.complete(false) },
            title = { Text(stringResource(R.string.rdp_cert_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(R.string.rdp_cert_message, target))
                    if (cert.hostnameMismatch) {
                        Text(stringResource(R.string.rdp_cert_mismatch), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(details, style = CodeTextStyle)
                }
            },
            confirmButton = { TextButton(onClick = { prompt.answer.complete(true) }) { Text(stringResource(R.string.rdp_cert_trust)) } },
            dismissButton = {
                TextButton(onClick = { prompt.answer.complete(false) }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) }
            },
        )
    } else {
        // A different certificate than the trusted one could be an attack: show both and require typing the host.
        ConfirmationDialog(
            title = stringResource(R.string.rdp_cert_changed_title),
            message = stringResource(R.string.rdp_cert_changed_message, target),
            details = "${stringResource(R.string.rdp_cert_previous)}:\n$previous\n\n${stringResource(R.string.rdp_cert_presented)}:\n$details",
            confirmLabel = stringResource(R.string.rdp_cert_replace),
            typedConfirmation = cert.host,
            onConfirm = { prompt.answer.complete(true) },
            onDismiss = { prompt.answer.complete(false) },
        )
    }
}

@Composable
private fun certificateDetails(cert: RdpCertificate): String = buildString {
    if (cert.commonName.isNotBlank()) appendLine("${stringResource(R.string.rdp_cert_name)}: ${cert.commonName}")
    if (cert.subject.isNotBlank()) appendLine("${stringResource(R.string.rdp_cert_subject)}: ${cert.subject}")
    if (cert.issuer.isNotBlank()) appendLine("${stringResource(R.string.rdp_cert_issuer)}: ${cert.issuer}")
    append("SHA-256: ${cert.fingerprint}")
}

@Composable
private fun CredentialsDialog(prompt: RdpPrompt.Credentials) {
    var username by rememberSaveable { mutableStateOf(prompt.username) }
    var domain by rememberSaveable { mutableStateOf(prompt.domain) }
    // Not saveable: the password must not end up in the saved instance state.
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    val submit = {
        prompt.answer.complete(CredentialAnswer(username.trim(), domain.trim(), password.toCharArray()))
        password = ""
    }
    AlertDialog(
        onDismissRequest = { prompt.answer.complete(null) },
        title = {
            Text(
                if (prompt.gateway) {
                    stringResource(R.string.rdp_credentials_gateway_title)
                } else {
                    stringResource(R.string.rdp_credentials_title, prompt.target)
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.rdp_username)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text(stringResource(R.string.rdp_domain)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                SecretField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.rdp_password),
                    imeAction = ImeAction.Done,
                    onDone = { if (username.isNotBlank()) submit() },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = username.isNotBlank()) { Text(stringResource(R.string.rdp_connect)) }
        },
        dismissButton = {
            TextButton(onClick = { prompt.answer.complete(null) }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) }
        },
    )
}
