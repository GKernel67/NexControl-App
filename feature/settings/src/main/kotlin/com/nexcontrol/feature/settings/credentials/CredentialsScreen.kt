package com.nexcontrol.feature.settings.credentials

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Token
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.repository.CredentialRepository
import com.nexcontrol.core.model.Credential
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.NexExtendedFab
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.util.relativeTime
import com.nexcontrol.feature.settings.R
import com.nexcontrol.protocol.ssh.SshKeys
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class CredentialsViewModel @Inject constructor(
    repository: CredentialRepository,
    private val service: CredentialService,
) : ViewModel() {
    val credentials: StateFlow<List<Credential>> =
        repository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    /** Emits false when deletion was refused because the credential is still referenced. */
    val deleteResults = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)

    fun delete(credential: Credential) = viewModelScope.launch { deleteResults.emit(service.deleteIfUnused(credential.id)) }

    fun generate(name: String, onGenerated: (String) -> Unit) = viewModelScope.launch {
        val key = withContext(Dispatchers.Default) { SshKeys.generateEd25519(name) }
        service.create(CredentialKind.PRIVATE_KEY, name, key.privateKeyPem, null, publicInfo = key.publicKeyLine)
        onGenerated(key.publicKeyLine)
    }

    private companion object { const val STOP_MS = 5_000L }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CredentialsScreen(onBack: () -> Unit, viewModel: CredentialsViewModel = hiltViewModel()) {
    val credentials by viewModel.credentials.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    var confirmDelete by remember { mutableStateOf<Credential?>(null) }
    var askName by rememberSaveable { mutableStateOf(false) }
    val inUse = stringResource(R.string.credentials_in_use)
    val copied = stringResource(R.string.public_key_copied)
    val generated = stringResource(R.string.credentials_generated)

    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.deleteResults.collect { deleted -> if (!deleted) snackbar.showSnackbar(inUse) }
    }

    fun copy(text: String) = scope.launch {
        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("public key", text)))
        snackbar.showSnackbar(copied)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.credentials_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) }
                },
            )
        },
        floatingActionButton = {
            NexExtendedFab(
                text = stringResource(R.string.credentials_generate),
                icon = Icons.Outlined.Key,
                onClick = { askName = true },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (credentials.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Key,
                title = stringResource(R.string.credentials_empty_title),
                message = stringResource(R.string.credentials_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(credentials, key = { it.id.value }) { credential ->
                    ItemRow(
                        title = credential.label,
                        icon = when (credential.kind) {
                            CredentialKind.PASSWORD -> Icons.Outlined.Password
                            CredentialKind.PRIVATE_KEY -> Icons.Outlined.Key
                            CredentialKind.TOKEN -> Icons.Outlined.Token
                            CredentialKind.CERTIFICATE -> Icons.Outlined.WorkspacePremium
                        },
                        subtitle = stringResource(
                            when (credential.kind) {
                                CredentialKind.PASSWORD -> R.string.credential_kind_password
                                CredentialKind.PRIVATE_KEY -> R.string.credential_kind_key
                                CredentialKind.TOKEN -> R.string.credential_kind_token
                                CredentialKind.CERTIFICATE -> R.string.credential_kind_certificate
                            },
                        ) + " · " + relativeTime(credential.createdAt),
                        monospaceSubtitle = false,
                        onClick = { if (credential.publicInfo.isNotBlank()) copy(credential.publicInfo) },
                        meta = if (credential.publicInfo.isNotBlank()) {
                            { Text(credential.publicInfo.take(PREVIEW), style = CodeTextStyle, maxLines = 1) }
                        } else {
                            null
                        },
                        trailing = {
                            Row {
                                if (credential.publicInfo.isNotBlank()) {
                                    IconButton(onClick = { copy(credential.publicInfo) }) {
                                        Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_public_key))
                                    }
                                }
                                IconButton(onClick = { confirmDelete = credential }) {
                                    Icon(Icons.Outlined.Delete, stringResource(com.nexcontrol.core.ui.R.string.ui_delete))
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    confirmDelete?.let { credential ->
        ConfirmationDialog(
            title = stringResource(R.string.credentials_delete_title, credential.label),
            message = stringResource(R.string.credentials_delete_message),
            confirmLabel = stringResource(com.nexcontrol.core.ui.R.string.ui_delete),
            onConfirm = {
                viewModel.delete(credential)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
        )
    }
    if (askName) {
        var name by rememberSaveable { mutableStateOf("nexcontrol-key") }
        AlertDialog(
            onDismissRequest = { askName = false },
            title = { Text(stringResource(R.string.credentials_generate)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(value = name, onValueChange = { name = it.take(64) }, label = { Text(stringResource(R.string.credentials_key_name)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    askName = false
                    viewModel.generate(name.trim()) { publicKey ->
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("public key", publicKey)))
                            snackbar.showSnackbar(generated)
                        }
                    }
                }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_confirm)) }
            },
            dismissButton = { TextButton(onClick = { askName = false }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) } },
        )
    }
}

private const val PREVIEW = 64

