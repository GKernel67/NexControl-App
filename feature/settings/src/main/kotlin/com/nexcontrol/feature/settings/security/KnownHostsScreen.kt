package com.nexcontrol.feature.settings.security

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.feature.settings.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class KnownHostsViewModel @Inject constructor(private val repository: KnownHostRepository) : ViewModel() {
    val hosts: StateFlow<List<KnownHost>> =
        repository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun forget(host: KnownHost) = viewModelScope.launch { repository.delete(host.host, host.port, host.kind) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnownHostsScreen(onBack: () -> Unit, viewModel: KnownHostsViewModel = hiltViewModel()) {
    val hosts by viewModel.hosts.collectAsStateWithLifecycle()
    var forget by remember { mutableStateOf<KnownHost?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.known_hosts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) }
                },
            )
        },
    ) { padding ->
        if (hosts.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.VerifiedUser,
                title = stringResource(R.string.known_hosts_empty_title),
                message = stringResource(R.string.known_hosts_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(hosts, key = { "${it.kind}:${it.host}:${it.port}" }) { host ->
                    ItemRow(
                        title = HostAddress.format(host.host, host.port),
                        icon = when (host.kind) {
                            KnownHostKind.SSH -> Icons.Outlined.Terminal
                            KnownHostKind.RDP_TLS -> Icons.Outlined.DesktopWindows
                            KnownHostKind.WEB_TLS -> Icons.Outlined.Language
                        },
                        subtitle = host.keyType,
                        monospaceSubtitle = false,
                        onClick = {},
                        meta = { Text(host.fingerprint, style = CodeTextStyle, maxLines = 2) },
                        trailing = {
                            IconButton(onClick = { forget = host }) {
                                Icon(Icons.Outlined.Delete, stringResource(R.string.known_hosts_remove))
                            }
                        },
                    )
                }
            }
        }
    }
    forget?.let { host ->
        ConfirmationDialog(
            title = stringResource(R.string.known_hosts_remove_title, HostAddress.format(host.host, host.port)),
            message = stringResource(R.string.known_hosts_remove_message),
            confirmLabel = stringResource(R.string.known_hosts_remove),
            onConfirm = {
                viewModel.forget(host)
                forget = null
            },
            onDismiss = { forget = null },
        )
    }
}
