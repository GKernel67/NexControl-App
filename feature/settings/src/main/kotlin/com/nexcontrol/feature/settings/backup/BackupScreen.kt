package com.nexcontrol.feature.settings.backup

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.backup.BackupService
import com.nexcontrol.core.domain.backup.BackupSummary
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.security.BackupCrypto
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.ui.components.ConstrainedContent
import com.nexcontrol.core.ui.components.SecretField
import com.nexcontrol.core.ui.components.SectionHeader
import com.nexcontrol.core.ui.components.SwitchRow
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R
import com.nexcontrol.feature.settings.security.UnlockGuardDialog
import com.nexcontrol.feature.settings.security.rememberUnlockGuard
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class BackupUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val pendingImport: Uri? = null,
    val summary: BackupSummary? = null,
)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backup: BackupService,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    fun export(target: Uri, passphrase: String, includeSecrets: Boolean, doneText: String) = run {
        val bytes = backup.export(Secret.of(passphrase), includeSecrets, appVersion())
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: error("Cannot write file")
        }
        _state.update { it.copy(message = doneText) }
    }

    fun inspect(source: Uri, passphrase: String) = run {
        val bytes = read(source)
        val summary = withContext(Dispatchers.Default) { backup.inspect(bytes, Secret.of(passphrase)) }
        _state.update { it.copy(pendingImport = source, summary = summary) }
    }

    fun restore(passphrase: String, doneText: String) = run {
        val source = _state.value.pendingImport ?: return@run
        backup.import(read(source), Secret.of(passphrase))
        _state.update { it.copy(pendingImport = null, summary = null, message = doneText) }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(busy = true) }
        try {
            block()
        } catch (e: BackupCrypto.InvalidBackupException) {
            _state.update { it.copy(message = e.message) }
        } catch (e: Exception) {
            NexLog.w(TAG, e) { "Backup operation failed" }
            _state.update { it.copy(message = e.message ?: e.javaClass.simpleName) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            require(bytes.size <= MAX_BACKUP_BYTES) { "Backup file is too large" }
            bytes
        } ?: error("Cannot read file")
    }

    private fun appVersion(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "unknown"

    private companion object {
        const val TAG = "Backup"
        const val MAX_BACKUP_BYTES = 32 * 1024 * 1024
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var passphrase by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var includeSecrets by rememberSaveable { mutableStateOf(false) }
    var importPassphrase by rememberSaveable { mutableStateOf("") }
    val doneExport = stringResource(R.string.backup_done)
    val doneImport = stringResource(R.string.backup_restored)

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) viewModel.export(uri, passphrase, includeSecrets, doneExport)
    }
    // Exporting is a sensitive action: with "Require unlock for sensitive actions" the PIN or biometrics come first.
    val guard = rememberUnlockGuard()
    UnlockGuardDialog(guard)
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.inspect(uri, importPassphrase)
    }
    val tooShort = passphrase.isNotEmpty() && passphrase.length < BackupCrypto.MIN_PASSPHRASE_LENGTH
    val mismatch = confirm.isNotEmpty() && confirm != passphrase

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.backup_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ConstrainedContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (state.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.backup_working), style = MaterialTheme.typography.bodySmall)
                }
                SectionHeader(stringResource(R.string.backup_export))
                Text(stringResource(R.string.backup_export_desc), style = MaterialTheme.typography.bodyMedium)
                SecretField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = stringResource(R.string.backup_passphrase),
                    supportingText = stringResource(if (tooShort) R.string.backup_passphrase_short else R.string.backup_passphrase_hint),
                    isError = tooShort,
                )
                SecretField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = stringResource(R.string.backup_passphrase_confirm),
                    supportingText = if (mismatch) stringResource(R.string.backup_passphrase_mismatch) else null,
                    isError = mismatch,
                )
                SwitchRow(
                    stringResource(R.string.backup_include_secrets),
                    includeSecrets,
                    { includeSecrets = it },
                    description = stringResource(R.string.backup_include_secrets_desc),
                )
                Button(
                    onClick = { guard.require { createFile.launch("nexcontrol-backup.nxbk") } },
                    enabled = !state.busy && passphrase.length >= BackupCrypto.MIN_PASSPHRASE_LENGTH && passphrase == confirm,
                ) { Text(stringResource(R.string.backup_create)) }

                HorizontalDivider(Modifier.padding(vertical = Spacing.md))
                SectionHeader(stringResource(R.string.backup_import))
                Text(stringResource(R.string.backup_import_desc), style = MaterialTheme.typography.bodyMedium)
                SecretField(value = importPassphrase, onValueChange = { importPassphrase = it }, label = stringResource(R.string.backup_passphrase))
                OutlinedButton(onClick = { openFile.launch(arrayOf("*/*")) }, enabled = !state.busy && importPassphrase.isNotEmpty()) {
                    Text(stringResource(R.string.backup_choose_file))
                }
                state.summary?.let { s ->
                    Card {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Text(stringResource(R.string.backup_summary, s.connections, s.devices, s.routines, s.snippets, s.credentialsWithSecrets))
                            Button(onClick = { viewModel.restore(importPassphrase, doneImport) }, enabled = !state.busy) {
                                Text(stringResource(R.string.backup_restore))
                            }
                        }
                    }
                }
            }
        }
    }
}
