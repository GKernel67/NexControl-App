package com.nexcontrol.feature.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.GlobalSearch
import com.nexcontrol.core.domain.SearchResult
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.Snippet
import com.nexcontrol.core.ui.components.AvailabilityIndicator
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.EnvironmentBadge
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.components.SearchField
import com.nexcontrol.core.ui.components.SectionHeader
import com.nexcontrol.core.ui.components.icon
import com.nexcontrol.core.ui.components.label
import com.nexcontrol.core.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class SearchViewModel @Inject constructor(search: GlobalSearch) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    @OptIn(FlowPreview::class)
    val results: StateFlow<List<SearchResult>> = search.search(_query.debounce(DEBOUNCE_MS))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    fun setQuery(value: String) {
        _query.value = value
    }

    private companion object {
        const val DEBOUNCE_MS = 120L
        const val STOP_MS = 5_000L
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchRoute(
    onBack: () -> Unit,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: (Routine) -> Unit,
    onOpenSnippet: (Snippet) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.search_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(
                query = query,
                onQueryChange = viewModel::setQuery,
                placeholder = stringResource(R.string.search_placeholder),
                modifier = Modifier.padding(horizontal = Spacing.lg).focusRequester(focus),
            )
            when {
                query.isBlank() -> EmptyState(
                    icon = Icons.Outlined.Search,
                    title = stringResource(R.string.search_hint_title),
                    message = stringResource(R.string.search_hint_message),
                )
                results.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.search_no_results, query),
                    message = "",
                )
                else -> SearchResults(results, onOpenConnection, onOpenDevice, onOpenRoutine, onOpenSnippet)
            }
        }
    }
}

@Composable
private fun SearchResults(
    results: List<SearchResult>,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: (Routine) -> Unit,
    onOpenSnippet: (Snippet) -> Unit,
) {
    val groups = results.groupBy { it::class }
    LazyColumn {
        groups.forEach { (type, items) ->
            item(key = type.simpleName) {
                SectionHeader(
                    stringResource(
                        when (items.first()) {
                            is SearchResult.ConnectionResult -> R.string.search_connections
                            is SearchResult.DeviceResult -> R.string.search_devices
                            is SearchResult.RoutineResult -> R.string.search_routines
                            is SearchResult.SnippetResult -> R.string.search_snippets
                        },
                    ),
                )
            }
            items(items, key = { "${type.simpleName}:${it.title}:${it.hashCode()}" }) { result ->
                when (result) {
                    is SearchResult.ConnectionResult -> ItemRow(
                        title = result.connection.name,
                        icon = result.connection.kind.icon,
                        iconDescription = result.connection.kind.label(),
                        subtitle = "${result.connection.kind.label()} • ${result.connection.endpointSummary}",
                        onClick = { onOpenConnection(result.connection) },
                        trailing = { EnvironmentBadge(result.connection.environment) },
                    )
                    is SearchResult.DeviceResult -> ItemRow(
                        title = result.device.name,
                        icon = result.device.type.icon,
                        subtitle = listOfNotNull(result.roomName, result.device.provider.displayName).joinToString(" • "),
                        monospaceSubtitle = false,
                        onClick = { onOpenDevice(result.device) },
                        trailing = { AvailabilityIndicator(result.device.lastKnownState.availability) },
                    )
                    is SearchResult.RoutineResult -> ItemRow(
                        title = result.routine.name,
                        icon = Icons.Outlined.AutoMode,
                        subtitle = stringResource(if (result.routine.enabled) R.string.search_routine_enabled else R.string.search_routine_disabled),
                        monospaceSubtitle = false,
                        onClick = { onOpenRoutine(result.routine) },
                    )
                    is SearchResult.SnippetResult -> ItemRow(
                        title = result.snippet.name,
                        icon = Icons.Outlined.Code,
                        subtitle = result.snippet.command,
                        onClick = { onOpenSnippet(result.snippet) },
                    )
                }
            }
        }
    }
}
