package com.nexcontrol.feature.connections.list

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.ui.components.AdaptiveContainer
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.ConnectionKindTile
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.EnvironmentBadge
import com.nexcontrol.core.ui.components.FavoriteToggle
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.NexDropdownMenu
import com.nexcontrol.core.ui.components.NexExtendedFab
import com.nexcontrol.core.ui.components.NexBottomSheet
import com.nexcontrol.core.ui.components.SearchField
import com.nexcontrol.core.ui.components.SectionHeader
import com.nexcontrol.core.ui.components.SheetOption
import com.nexcontrol.core.ui.components.StatusIndicator
import com.nexcontrol.core.ui.components.StatusKind
import com.nexcontrol.core.ui.components.WidthClass
import com.nexcontrol.core.ui.components.icon
import com.nexcontrol.core.ui.components.label
import com.nexcontrol.core.ui.components.rememberHaptics
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.util.relativeTime
import com.nexcontrol.feature.connections.R
import com.nexcontrol.feature.connections.editor.ConnectionEditorRoute
import com.nexcontrol.feature.connections.editor.EditorArgs
import com.nexcontrol.feature.connections.editor.folderPath
import kotlinx.coroutines.launch

/** A one-shot request from another screen (quick action, launcher shortcut, search): show [filter], open the kind picker. */
data class ConnectionsRequest(val filter: KindFilter? = null, val pickKind: Boolean = false)

/**
 * The unified connection manager. On expanded widths it becomes list | editor; on phones the editor
 * is a separate destination ([onEdit]/[onCreate]). [initialFilter] applies to a new tab only: the
 * filter, search query and folders the user chose survive switching tabs and coming back.
 */
@Composable
fun ConnectionsRoute(
    initialFilter: KindFilter,
    onConnect: (Connection) -> Unit,
    onEdit: (ConnectionId) -> Unit,
    onCreate: (ConnectionKind) -> Unit,
    request: ConnectionsRequest? = null,
    onRequestHandled: () -> Unit = {},
    viewModel: ConnectionsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showKindPicker by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.applyInitialFilter(initialFilter) }
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        r.filter?.let(viewModel::setFilter)
        if (r.pickKind) showKindPicker = true
        onRequestHandled()
    }
    var paneArgs by remember { mutableStateOf<EditorArgs?>(null) }
    AdaptiveContainer { width ->
        if (width == WidthClass.EXPANDED) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(0.42f)) {
                    ConnectionsScreen(
                        state = state,
                        viewModel = viewModel,
                        onConnect = onConnect,
                        onEdit = { paneArgs = EditorArgs(it.id, it.kind) },
                        onCreate = { paneArgs = EditorArgs(null, it) },
                        showKindPicker = showKindPicker,
                        onShowKindPicker = { showKindPicker = it },
                        selectedId = paneArgs?.connectionId,
                    )
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(0.58f).fillMaxHeight()) {
                    val args = paneArgs
                    if (args == null) {
                        EmptyState(
                            icon = Icons.Outlined.TouchApp,
                            title = stringResource(R.string.connections_pane_empty_title),
                            message = stringResource(R.string.connections_pane_empty_message),
                            actionLabel = stringResource(R.string.connections_new),
                            onAction = { showKindPicker = true },
                        )
                    } else {
                        // A pane, not a page: ✕ closes it, there is nothing to go "back" to.
                        key(args) { ConnectionEditorRoute(args = args, onDone = { paneArgs = null }, showBack = true, closeIcon = true) }
                    }
                }
            }
        } else {
            ConnectionsScreen(state, viewModel, onConnect, { onEdit(it.id) }, onCreate, showKindPicker, { showKindPicker = it })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionsScreen(
    state: ConnectionsUiState,
    viewModel: ConnectionsViewModel,
    onConnect: (Connection) -> Unit,
    onEdit: (Connection) -> Unit,
    onCreate: (ConnectionKind) -> Unit,
    showKindPicker: Boolean,
    onShowKindPicker: (Boolean) -> Unit,
    selectedId: ConnectionId? = null,
) {
    var folderDialog by remember { mutableStateOf<Folder?>(null) }
    var deleteFolder by remember { mutableStateOf<Folder?>(null) }
    var moveConnection by remember { mutableStateOf<Connection?>(null) }
    val copySuffix = stringResource(R.string.copy_suffix)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val undoLabel = stringResource(com.nexcontrol.core.ui.R.string.ui_undo)
    val deletedTemplate = stringResource(R.string.connections_deleted)
    val reduced = LocalReducedMotion.current

    // Delete is reversible: the row disappears at once and Undo is offered; the connection (and any credential
    // only it used) is removed when the snackbar goes away without Undo, or when the screen does.
    fun delete(connection: Connection) {
        haptics.confirm()
        viewModel.requestDelete(connection.id)
        scope.launch {
            var undone = false
            try {
                val result = snackbar.showSnackbar(
                    message = deletedTemplate.format(connection.name),
                    actionLabel = undoLabel,
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
                undone = result == SnackbarResult.ActionPerformed
            } finally {
                if (undone) viewModel.undoDelete(connection.id) else viewModel.commitDelete(connection.id)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.connections_title)) },
                actions = {
                    IconButton(onClick = { folderDialog = Folder(FolderId.random(), "") }) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = stringResource(R.string.action_new_folder))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            NexExtendedFab(
                text = stringResource(R.string.connections_new),
                icon = Icons.Filled.Add,
                onClick = {
                    when (state.filter) {
                        KindFilter.SSH -> onCreate(ConnectionKind.SSH)
                        KindFilter.RDP -> onCreate(ConnectionKind.RDP)
                        KindFilter.DATABASE -> onCreate(ConnectionKind.DATABASE)
                        KindFilter.IOT_HUB -> onCreate(ConnectionKind.IOT_HUB)
                        KindFilter.WEB -> onCreate(ConnectionKind.WEB)
                        else -> onShowKindPicker(true)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(
                query = state.query,
                onQueryChange = viewModel::setQuery,
                placeholder = stringResource(R.string.connections_search),
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
            FilterRow(state.filter, viewModel::setFilter)
            Crossfade(
                targetState = when {
                    state.loading -> ListContent.LOADING
                    state.totalConnections == 0 -> ListContent.EMPTY
                    state.rows.isEmpty() -> ListContent.NO_RESULTS
                    else -> ListContent.ROWS
                },
                animationSpec = if (reduced) snap() else tween(CROSSFADE_MS),
                label = "connections content",
            ) { content ->
                when (content) {
                    ListContent.LOADING -> LoadingState()
                    ListContent.EMPTY -> EmptyForFilter(state.filter, onCreate) { onShowKindPicker(true) }
                    ListContent.NO_RESULTS -> NoResults(state.query, state.filter) {
                        viewModel.setQuery("")
                        viewModel.setFilter(KindFilter.ALL)
                    }
                    ListContent.ROWS -> LazyColumn(Modifier.fillMaxSize()) {
                        items(state.rows, key = { it.key }) { row ->
                            val placement = if (reduced) Modifier else Modifier.animateItem()
                            when (row) {
                                is TreeRow.Header -> SectionHeader(
                                    stringResource(if (row.title == HeaderKind.FAVORITES) R.string.connections_favorites_section else R.string.connections_title),
                                    modifier = placement,
                                )
                                is TreeRow.FolderRow -> FolderRowItem(
                                    row = row,
                                    onToggle = { viewModel.toggleFolder(row.folder.id) },
                                    onRename = { folderDialog = row.folder },
                                    onAddSubfolder = { folderDialog = Folder(FolderId.random(), "", parentId = row.folder.id) },
                                    onDelete = { deleteFolder = row.folder },
                                    modifier = placement,
                                )
                                is TreeRow.ConnectionRow -> SwipeableConnectionRow(
                                    row = row,
                                    selected = row.connection.id == selectedId,
                                    onConnect = { onConnect(row.connection) },
                                    onEdit = { onEdit(row.connection) },
                                    onFavorite = {
                                        haptics.toggle(it)
                                        viewModel.toggleFavorite(row.connection.id, it)
                                    },
                                    onDuplicate = { viewModel.duplicate(row.connection.id, copySuffix) },
                                    onMove = { moveConnection = row.connection },
                                    onDelete = { delete(row.connection) },
                                    onMenu = haptics::longPress,
                                    modifier = placement,
                                )
                            }
                        }
                        item { Spacer(Modifier.heightIn(min = 88.dp)) }
                    }
                }
            }
        }
    }

    if (showKindPicker) {
        KindPickerSheet(onDismiss = { onShowKindPicker(false) }) {
            onShowKindPicker(false)
            onCreate(it)
        }
    }
    folderDialog?.let { folder ->
        FolderNameDialog(folder, onDismiss = { folderDialog = null }) {
            viewModel.saveFolder(it)
            folderDialog = null
        }
    }
    deleteFolder?.let { folder ->
        // Kept as a confirmation: deleting a folder re-parents its contents, which Undo could not put back exactly.
        ConfirmationDialog(
            title = stringResource(R.string.folder_delete_title, folder.name),
            message = stringResource(R.string.folder_delete_message),
            confirmLabel = stringResource(R.string.action_delete_folder),
            onConfirm = {
                viewModel.deleteFolder(folder.id)
                deleteFolder = null
            },
            onDismiss = { deleteFolder = null },
        )
    }
    moveConnection?.let { connection ->
        MoveToFolderSheet(state.folders, connection.folderId, onDismiss = { moveConnection = null }) { target ->
            viewModel.moveToFolder(connection, target)
            moveConnection = null
        }
    }
}

private enum class ListContent { LOADING, EMPTY, NO_RESULTS, ROWS }

@Composable
private fun FilterRow(selected: KindFilter, onSelect: (KindFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(KindFilter.entries) { filter ->
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = {
                    Text(
                        when (filter) {
                            KindFilter.ALL -> stringResource(R.string.connections_filter_all)
                            KindFilter.SSH -> ConnectionKind.SSH.label()
                            KindFilter.RDP -> ConnectionKind.RDP.label()
                            KindFilter.DATABASE -> ConnectionKind.DATABASE.label()
                            KindFilter.IOT_HUB -> ConnectionKind.IOT_HUB.label()
                            KindFilter.WEB -> ConnectionKind.WEB.label()
                            KindFilter.FAVORITES -> stringResource(R.string.connections_filter_favorites)
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun EmptyForFilter(filter: KindFilter, onCreate: (ConnectionKind) -> Unit, onPickKind: () -> Unit) {
    val (title, message, action, kind) = when (filter) {
        KindFilter.SSH -> listOf(R.string.connections_empty_ssh_title, R.string.connections_empty_ssh_message, R.string.connections_add_ssh, ConnectionKind.SSH)
        KindFilter.RDP -> listOf(R.string.connections_empty_rdp_title, R.string.connections_empty_rdp_message, R.string.connections_add_rdp, ConnectionKind.RDP)
        KindFilter.DATABASE -> listOf(R.string.connections_empty_db_title, R.string.connections_empty_db_message, R.string.connections_add_db, ConnectionKind.DATABASE)
        KindFilter.WEB -> listOf(R.string.connections_empty_web_title, R.string.connections_empty_web_message, R.string.connections_add_web, ConnectionKind.WEB)
        KindFilter.IOT_HUB -> listOf(R.string.connections_empty_hub_title, R.string.connections_empty_hub_message, R.string.connections_add_hub, ConnectionKind.IOT_HUB)
        else -> listOf(R.string.connections_empty_title, R.string.connections_empty_message, R.string.connections_new, null)
    }
    EmptyState(
        icon = (kind as? ConnectionKind)?.icon ?: Icons.Outlined.Lan,
        title = stringResource(title as Int),
        message = stringResource(message as Int),
        actionLabel = stringResource(action as Int),
        onAction = { (kind as? ConnectionKind)?.let(onCreate) ?: onPickKind() },
    )
}

/** Says what was searched for, and offers the one action that helps. */
@Composable
private fun NoResults(query: String, filter: KindFilter, onClear: () -> Unit) {
    val scope = filterName(filter)
    EmptyState(
        icon = Icons.Outlined.SearchOff,
        title = stringResource(R.string.connections_no_results),
        message = if (query.isNotBlank()) {
            stringResource(R.string.connections_no_results_query, query, scope)
        } else {
            stringResource(R.string.connections_no_results_filter, scope)
        },
        actionLabel = stringResource(R.string.connections_clear_filters),
        actionIcon = Icons.Outlined.FilterAltOff,
        onAction = onClear,
    )
}

@Composable
private fun filterName(filter: KindFilter): String = when (filter) {
    KindFilter.ALL -> stringResource(R.string.connections_filter_all_lower)
    KindFilter.SSH -> ConnectionKind.SSH.label()
    KindFilter.RDP -> ConnectionKind.RDP.label()
    KindFilter.DATABASE -> ConnectionKind.DATABASE.label()
    KindFilter.IOT_HUB -> ConnectionKind.IOT_HUB.label()
    KindFilter.WEB -> ConnectionKind.WEB.label()
    KindFilter.FAVORITES -> stringResource(R.string.connections_filter_favorites)
}

@Composable
private fun FolderRowItem(
    row: TreeRow.FolderRow,
    onToggle: () -> Unit,
    onRename: () -> Unit,
    onAddSubfolder: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val name = row.folder.name
    val toggleLabel = stringResource(if (row.expanded) R.string.action_collapse else R.string.action_expand, name)
    val reduced = LocalReducedMotion.current
    val chevron by animateFloatAsState(if (row.expanded) 90f else 0f, if (reduced) snap() else tween(CHEVRON_MS), label = "folder chevron")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spacing.touchTarget)
            .indentGuides(row.depth)
            .clickable(onClickLabel = toggleLabel, role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = "${row.count}" }
            .padding(start = Spacing.lg + INDENT * row.depth, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.rotate(chevron))
        Icon(if (row.expanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                "${row.count}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(com.nexcontrol.core.ui.R.string.ui_more_options))
            }
            NexDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.action_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.action_new_subfolder)) }, onClick = { menu = false; onAddSubfolder() })
                DropdownMenuItem(text = { Text(stringResource(R.string.action_delete_folder)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

/** Thin vertical guides, one per nesting level, so it is clear which folder a row belongs to. */
@Composable
private fun Modifier.indentGuides(depth: Int): Modifier {
    if (depth == 0) return this
    val color = MaterialTheme.colorScheme.outlineVariant
    return drawBehind {
        val stroke = 1.dp.toPx()
        repeat(depth) { level ->
            val x = (Spacing.lg + INDENT * level + GUIDE_OFFSET).toPx()
            val position = if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
            drawLine(color, Offset(position, 0f), Offset(position, size.height), stroke)
        }
    }
}

/**
 * Swipe right toggles favourite (and springs back); swipe left deletes, with Undo. Every swipe action is also
 * in the overflow menu, which is what TalkBack and switch-access users get.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableConnectionRow(
    row: TreeRow.ConnectionRow,
    selected: Boolean,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onFavorite: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        when (swipe.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> {
                onFavorite(!row.connection.favorite)
                swipe.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.EndToStart -> {
                onDelete()
                // The swipe state is saveable: if Undo brings the row back, it must not return "dismissed" and
                // delete itself again (D5).
                swipe.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        backgroundContent = { SwipeBackground(swipe.dismissDirection, row.connection.favorite) },
    ) {
        Surface(color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
            ConnectionRowItem(row, onConnect, onEdit, onFavorite, onDuplicate, onMove, onDelete, onMenu)
        }
    }
}

@Composable
private fun SwipeBackground(direction: SwipeToDismissBoxValue, favorite: Boolean) {
    val (color, icon, alignment) = when (direction) {
        SwipeToDismissBoxValue.StartToEnd -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            if (favorite) Icons.Outlined.StarBorder else Icons.Filled.Star,
            Alignment.CenterStart,
        )
        SwipeToDismissBoxValue.EndToStart -> Triple(MaterialTheme.colorScheme.errorContainer, Icons.Outlined.Delete, Alignment.CenterEnd)
        SwipeToDismissBoxValue.Settled -> Triple(MaterialTheme.colorScheme.surface, null, Alignment.Center)
    }
    Box(Modifier.fillMaxSize().background(color).padding(horizontal = Spacing.xl), contentAlignment = alignment) {
        if (icon != null) Icon(icon, contentDescription = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionRowItem(
    row: TreeRow.ConnectionRow,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onFavorite: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = row.connection
    var menu by remember { mutableStateOf(false) }
    val openMenu = {
        onMenu()
        menu = true
    }
    ItemRow(
        title = c.name,
        icon = c.kind.icon,
        subtitle = c.endpointSummary,
        onClick = onConnect,
        onLongClick = openMenu,
        modifier = Modifier.indentGuides(row.depth).padding(start = INDENT * row.depth),
        leading = { ConnectionKindTile(c.kind, live = row.live) },
        meta = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                EnvironmentBadge(c.environment)
                if (row.live) {
                    StatusIndicator(StatusKind.ONLINE, stringResource(com.nexcontrol.core.ui.R.string.status_connected), compact = true)
                } else {
                    Text(
                        c.lastConnectedAt?.let { stringResource(R.string.connections_last_connected, relativeTime(it)) }
                            ?: stringResource(R.string.connections_never_connected),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                c.tags.take(MAX_TAGS).forEach { TagChip(it) }
                if (c.tags.size > MAX_TAGS) TagChip("+${c.tags.size - MAX_TAGS}")
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FavoriteToggle(c.favorite, onFavorite)
                Box {
                    IconButton(onClick = openMenu) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(com.nexcontrol.core.ui.R.string.ui_more_options))
                    }
                    NexDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_connect)) }, onClick = { menu = false; onConnect() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = { menu = false; onDuplicate() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_move)) }, onClick = { menu = false; onMove() })
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun TagChip(tag: String) {
    Surface(shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(
            tag,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = Spacing.xs + Spacing.xxs, vertical = 1.dp),
        )
    }
}

@Composable
private fun KindPickerSheet(onDismiss: () -> Unit, onPick: (ConnectionKind) -> Unit) {
    NexBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.connections_choose_kind)) {
        ConnectionKind.entries.forEach { kind ->
            SheetOption(
                title = kind.label(),
                supporting = stringResource(
                    when (kind) {
                        ConnectionKind.SSH -> R.string.kind_ssh_desc
                        ConnectionKind.RDP -> R.string.kind_rdp_desc
                        ConnectionKind.DATABASE -> R.string.kind_db_desc
                        ConnectionKind.IOT_HUB -> R.string.kind_hub_desc
                        ConnectionKind.WEB -> R.string.kind_web_desc
                    },
                ),
                leading = { ConnectionKindTile(kind) },
                onClick = { onPick(kind) },
            )
        }
    }
}

@Composable
private fun FolderNameDialog(folder: Folder, onDismiss: () -> Unit, onSave: (Folder) -> Unit) {
    var name by rememberSaveable { mutableStateOf(folder.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (folder.name.isEmpty()) R.string.action_new_folder else R.string.action_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_FOLDER_NAME) },
                label = { Text(stringResource(R.string.folder_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(folder.copy(name = name)) }, enabled = name.isNotBlank()) {
                Text(stringResource(com.nexcontrol.core.ui.R.string.ui_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) } },
    )
}

@Composable
private fun MoveToFolderSheet(folders: List<Folder>, current: FolderId?, onDismiss: () -> Unit, onMove: (FolderId?) -> Unit) {
    NexBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.action_move)) {
        val options: List<FolderId?> = listOf(null) + folders.map { it.id }
        LazyColumn {
            items(options) { id ->
                val label = id?.let { fid -> folders.firstOrNull { it.id == fid }?.let { folderPath(it, folders) } }
                    ?: stringResource(R.string.connections_unfiled)
                SheetOption(
                    title = label,
                    leading = { Icon(if (id == null) Icons.Outlined.FolderOff else Icons.Outlined.Folder, contentDescription = null) },
                    selected = id == current,
                    onClick = { onMove(id) },
                )
            }
        }
    }
}

private val INDENT = 20.dp
private val GUIDE_OFFSET = 12.dp
private const val MAX_FOLDER_NAME = 60
private const val MAX_TAGS = 3
private const val CHEVRON_MS = 200
private const val CROSSFADE_MS = 220
