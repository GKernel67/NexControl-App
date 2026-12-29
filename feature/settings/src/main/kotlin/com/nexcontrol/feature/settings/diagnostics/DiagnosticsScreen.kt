package com.nexcontrol.feature.settings.diagnostics

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.SecurityInfo
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.logging.DiagnosticReport
import com.nexcontrol.core.logging.RingBufferSink
import com.nexcontrol.core.platform.NetworkMonitor
import com.nexcontrol.core.ui.components.SwitchRow
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val logBuffer: RingBufferSink,
    private val settings: SettingsRepository,
    private val connections: ConnectionRepository,
    private val devices: DeviceRepository,
    private val routines: RoutineRepository,
    private val sessions: SessionRegistry,
    private val network: NetworkMonitor,
    private val securityInfo: SecurityInfo,
) : ViewModel() {
    private val _report = MutableStateFlow("")
    val report: StateFlow<String> = _report.asStateFlow()
    private val _mask = MutableStateFlow(true)
    val mask: StateFlow<Boolean> = _mask.asStateFlow()

    init {
        viewModelScope.launch {
            _mask.value = settings.current().maskAddressesInDiagnostics
            regenerate()
        }
    }

    fun setMask(value: Boolean) = viewModelScope.launch {
        _mask.value = value
        settings.update { it.copy(maskAddressesInDiagnostics = value) }
        regenerate()
    }

    fun clearLog() = viewModelScope.launch {
        logBuffer.clear()
        regenerate()
    }

    private suspend fun regenerate() {
        val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val connectionList = connections.observeAll().first()
        val net = network.current()
        // Counts and categories only: no names, hosts or identifiers of the user's infrastructure.
        val environment = mapOf(
            "app.version" to (packageInfo?.versionName ?: "unknown"),
            "android.sdk" to Build.VERSION.SDK_INT.toString(),
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "network" to "${net.transport} online=${net.online} metered=${net.metered}",
            "vault.protection" to securityInfo.vaultProtection().name,
        )
        val modules = mapOf(
            "connections" to connectionList.groupingBy { it.kind }.eachCount().toString(),
            "devices" to devices.observeAll().first().size.toString(),
            "routines" to routines.observeAll().first().let { "${it.size} (${it.count { r -> r.enabled }} enabled)" },
            "sessions" to sessions.sessions.value.groupingBy { "${it.kind}:${it.state}" }.eachCount().toString(),
        )
        _report.value = DiagnosticReport(environment, modules, logBuffer.snapshot(), Instant.now(), _mask.value).render()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit, viewModel: DiagnosticsViewModel = hiltViewModel()) {
    val report by viewModel.report.collectAsStateWithLifecycle()
    val mask by viewModel.mask.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val copied = stringResource(R.string.diagnostics_copied)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(stringResource(R.string.diagnostics_explanation), style = MaterialTheme.typography.bodyMedium)
            SwitchRow(stringResource(R.string.diagnostics_mask), mask, viewModel::setMask)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                    context.startActivity(Intent.createChooser(send, null))
                }) {
                    Icon(Icons.Outlined.Share, contentDescription = null)
                    Text(stringResource(R.string.diagnostics_share), Modifier.padding(start = Spacing.sm))
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("diagnostics", report)))
                        snackbar.showSnackbar(copied)
                    }
                }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                    Text(stringResource(R.string.diagnostics_copy), Modifier.padding(start = Spacing.sm))
                }
                OutlinedButton(onClick = viewModel::clearLog) { Text(stringResource(R.string.diagnostics_clear)) }
            }
            Card(Modifier.fillMaxWidth().weight(1f)) {
                SelectionContainer {
                    Text(
                        report,
                        style = CodeTextStyle,
                        modifier = Modifier.padding(Spacing.md).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}
