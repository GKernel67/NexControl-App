package com.nexcontrol.feature.ssh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.SecretField
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.ssh.R
import com.nexcontrol.feature.ssh.session.SessionPrompt
import com.nexcontrol.protocol.ssh.HostKeyRequest

/** Renders whichever prompt the connecting session is waiting on. */
@Composable
fun SessionPromptDialog(prompt: SessionPrompt) {
    when (prompt) {
        is SessionPrompt.HostKey -> HostKeyDialog(prompt)
        is SessionPrompt.Secretive -> SecretPromptDialog(prompt)
    }
}

@Composable
private fun HostKeyDialog(prompt: SessionPrompt.HostKey) {
    val request = prompt.request
    val target = HostAddress.format(request.host, request.port)
    when (request) {
        is HostKeyRequest.Unknown -> AlertDialog(
            onDismissRequest = { prompt.answer.complete(false) },
            title = { Text(stringResource(R.string.ssh_hostkey_unknown_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(R.string.ssh_hostkey_unknown_message, target))
                    Text(request.keyType, style = MaterialTheme.typography.labelLarge)
                    Text(request.fingerprint, style = CodeTextStyle)
                }
            },
            confirmButton = { TextButton(onClick = { prompt.answer.complete(true) }) { Text(stringResource(R.string.ssh_hostkey_trust)) } },
            dismissButton = { TextButton(onClick = { prompt.answer.complete(false) }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) } },
        )
        // A changed key could be an attack: show both fingerprints and require the host to be typed.
        is HostKeyRequest.Changed -> ConfirmationDialog(
            title = stringResource(R.string.ssh_hostkey_changed_title),
            message = stringResource(R.string.ssh_hostkey_changed_message, target),
            details = "${stringResource(R.string.ssh_hostkey_previous)}: ${request.previous.keyType}\n${request.previous.fingerprint}\n\n" +
                "${stringResource(R.string.ssh_hostkey_presented)}: ${request.keyType}\n${request.fingerprint}",
            confirmLabel = stringResource(R.string.ssh_hostkey_replace),
            typedConfirmation = request.host,
            onConfirm = { prompt.answer.complete(true) },
            onDismiss = { prompt.answer.complete(false) },
        )
    }
}

@Composable
private fun SecretPromptDialog(prompt: SessionPrompt.Secretive) {
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { prompt.answer.complete(null) },
        title = { Text(stringResource(R.string.ssh_password_title, prompt.title)) },
        text = {
            if (prompt.echo) {
                OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(prompt.prompt) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                SecretField(value = value, onValueChange = { value = it }, label = prompt.prompt.trim().removeSuffix(":"))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prompt.answer.complete(Secret.of(value))
                value = ""
            }) { Text(stringResource(R.string.ssh_connect)) }
        },
        dismissButton = { TextButton(onClick = { prompt.answer.complete(null) }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) } },
    )
}

@Composable
fun TextInputDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit, monospace: Boolean = false, error: String? = null) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                textStyle = if (monospace) CodeTextStyle else MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) } },
    )
}
