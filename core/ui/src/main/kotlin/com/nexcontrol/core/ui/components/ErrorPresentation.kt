package com.nexcontrol.core.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.ui.R
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing

/** User-facing explanation of an [ErrorKind]: never a stack trace. */
data class ErrorText(@StringRes val title: Int, @StringRes val message: Int, val checks: List<Int>)

fun ErrorKind.text(): ErrorText = when (this) {
    ErrorKind.TIMEOUT -> ErrorText(
        R.string.error_timeout_title, R.string.error_timeout_message,
        listOf(R.string.check_host_address, R.string.check_port, R.string.check_firewall, R.string.check_vpn),
    )
    ErrorKind.AUTHENTICATION_FAILED -> ErrorText(
        R.string.error_auth_title, R.string.error_auth_message,
        listOf(R.string.check_username_password, R.string.check_key, R.string.check_account_enabled),
    )
    ErrorKind.DNS_FAILURE -> ErrorText(
        R.string.error_dns_title, R.string.error_dns_message_generic,
        listOf(R.string.check_dns_spelling, R.string.check_vpn, R.string.check_wifi_mobile),
    )
    ErrorKind.NETWORK_UNAVAILABLE -> ErrorText(
        R.string.error_network_title, R.string.error_network_message,
        listOf(R.string.check_wifi_mobile, R.string.check_vpn),
    )
    ErrorKind.CONNECTION_REFUSED -> ErrorText(
        R.string.error_refused_title, R.string.error_refused_message,
        listOf(R.string.check_host_address, R.string.check_port, R.string.check_firewall, R.string.check_server_running),
    )
    ErrorKind.HOST_UNREACHABLE -> ErrorText(
        R.string.error_unreachable_title, R.string.error_unreachable_message,
        listOf(R.string.check_host_address, R.string.check_vpn, R.string.check_wifi_mobile),
    )
    ErrorKind.TLS_FAILURE -> ErrorText(
        R.string.error_tls_title, R.string.error_tls_message,
        listOf(R.string.check_tls_settings, R.string.check_port, R.string.check_device_clock),
    )
    ErrorKind.CERTIFICATE_UNTRUSTED -> ErrorText(
        R.string.error_cert_title, R.string.error_cert_message,
        listOf(R.string.check_server_cert, R.string.check_tls_settings, R.string.check_device_clock),
    )
    ErrorKind.HOST_KEY_CHANGED -> ErrorText(R.string.error_hostkey_title, R.string.error_hostkey_message, emptyList())
    ErrorKind.PROTOCOL_ERROR -> ErrorText(
        R.string.error_protocol_title, R.string.error_protocol_message,
        listOf(R.string.check_port, R.string.check_server_running),
    )
    ErrorKind.UNEXPECTED_DISCONNECT -> ErrorText(
        R.string.error_disconnect_title, R.string.error_disconnect_message,
        listOf(R.string.check_wifi_mobile, R.string.check_server_running),
    )
    ErrorKind.PERMISSION_DENIED -> ErrorText(R.string.error_permission_title, R.string.error_permission_message, emptyList())
    ErrorKind.NOT_FOUND -> ErrorText(R.string.error_not_found_title, R.string.error_not_found_message, emptyList())
    ErrorKind.DATABASE_NOT_FOUND -> ErrorText(
        R.string.error_database_not_found_title, R.string.error_database_not_found_message,
        listOf(R.string.check_database_name, R.string.check_username_password),
    )
    ErrorKind.INVALID_INPUT -> ErrorText(R.string.error_invalid_title, R.string.error_invalid_message, emptyList())
    ErrorKind.UNSUPPORTED -> ErrorText(R.string.error_unsupported_title, R.string.error_unsupported_message, emptyList())
    ErrorKind.CLEARTEXT_BLOCKED -> ErrorText(R.string.error_cleartext_title, R.string.error_cleartext_message, emptyList())
    ErrorKind.CANCELLED -> ErrorText(R.string.error_cancelled_title, R.string.error_cancelled_message, emptyList())
    ErrorKind.UNKNOWN -> ErrorText(R.string.error_unknown_title, R.string.error_unknown_message, emptyList())
}

@Composable
fun errorTitle(error: NexException): String = stringResource(error.kind.text().title)

@Composable
fun errorMessage(error: NexException): String =
    if (error.kind == ErrorKind.DNS_FAILURE && error.host != null) {
        stringResource(R.string.error_dns_message, error.host!!)
    } else {
        stringResource(error.kind.text().message)
    }

/**
 * Explains a failure in plain language with a checklist. Technical detail is available behind an
 * explicit toggle for administrators, already sanitised by the protocol layer.
 */
@Composable
fun ErrorPanel(
    error: NexException,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    extraAction: (@Composable () -> Unit)? = null,
) {
    val text = error.kind.text()
    var showDetails by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Icon(
                    imageVector = when (error.kind) {
                        ErrorKind.NETWORK_UNAVAILABLE -> Icons.Outlined.WifiOff
                        ErrorKind.HOST_KEY_CHANGED, ErrorKind.CERTIFICATE_UNTRUSTED, ErrorKind.TLS_FAILURE -> Icons.Outlined.GppBad
                        else -> Icons.Outlined.ErrorOutline
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    stringResource(text.title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(errorMessage(error), color = MaterialTheme.colorScheme.onErrorContainer)
            if (text.checks.isNotEmpty()) {
                Text(
                    stringResource(R.string.ui_check_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                text.checks.forEach {
                    // The bullet in its own column, so a second line starts under the first one's text.
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text("•", color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(stringResource(it), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
            if (showDetails && error.technicalDetail.isNotBlank()) {
                Text(error.technicalDetail, style = CodeTextStyle, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            // Flows, so a button that does not fit moves to the next line instead of squeezing its label.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), itemVerticalAlignment = Alignment.CenterVertically) {
                if (onRetry != null) FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.ui_retry)) }
                extraAction?.invoke()
                if (error.technicalDetail.isNotBlank()) {
                    TextButton(onClick = { showDetails = !showDetails }) {
                        Text(stringResource(R.string.ui_technical_details))
                    }
                }
            }
        }
    }
}
