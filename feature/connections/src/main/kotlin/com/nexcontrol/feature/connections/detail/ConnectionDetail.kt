package com.nexcontrol.feature.connections.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.EngineSupport
import com.nexcontrol.core.ui.components.EnvironmentBadge
import com.nexcontrol.core.ui.components.label
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.util.relativeTime
import com.nexcontrol.feature.connections.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ConnectionDetailViewModel @Inject constructor(
    private val connections: ConnectionRepository,
) : ViewModel() {
    private val id = MutableStateFlow<ConnectionId?>(null)
    val connection: StateFlow<Connection?> = id
        .flatMapLatest { value -> if (value == null) flowOf(null) else connections.observe(value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    fun load(connectionId: ConnectionId) {
        id.value = connectionId
    }

    fun duplicate(copyLabel: String, onDone: () -> Unit) {
        val source = connection.value ?: return
        viewModelScope.launch {
            val now = Instant.now()
            connections.upsert(
                source.copy(
                    id = ConnectionId.random(),
                    name = "${source.name} $copyLabel",
                    favorite = false,
                    createdAt = now,
                    updatedAt = now,
                    lastConnectedAt = null,
                ),
            )
            onDone()
        }
    }

    private companion object {
        const val STOP_MS = 5_000L
    }
}

/**
 * Shown when tapping a connection whose protocol has no session screen yet (RDP, databases, IoT hubs):
 * status and details with Edit/Duplicate, rather than dropping the user into a form.
 */
@Composable
fun ConnectionDetailCard(
    connectionId: ConnectionId,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
    onConnect: (Connection) -> Unit,
    viewModel: ConnectionDetailViewModel = hiltViewModel(),
) {
    androidx.compose.runtime.LaunchedEffect(connectionId) { viewModel.load(connectionId) }
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val c = connection
    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
        Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (c == null) {
                Text(stringResource(R.string.detail_not_found))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.detail_close)) }
                return@Column
            }
            Text(c.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(c.kind.label(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                EnvironmentBadge(c.environment)
            }
            Text(c.endpointSummary, style = CodeTextStyle)
            Text(
                c.lastConnectedAt?.let { stringResource(R.string.connections_last_connected, relativeTime(it)) }
                    ?: stringResource(R.string.detail_never_connected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val database = c.config as? DatabaseConfig
            val canConnect = database?.engine?.support == EngineSupport.SUPPORTED
            Button(onClick = { onConnect(c) }, enabled = canConnect, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (canConnect) R.string.detail_connect else R.string.detail_connect_unavailable))
            }
            if (!canConnect) Text(
                stringResource(R.string.detail_connect_unavailable_hint, c.kind.label()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val copyLabel = stringResource(R.string.detail_copy_suffix)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onEdit) { Text(stringResource(R.string.action_edit)) }
                OutlinedButton(onClick = { viewModel.duplicate(copyLabel, onDismiss) }) { Text(stringResource(R.string.detail_duplicate)) }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.detail_close)) }
            }
        }
    }
}
