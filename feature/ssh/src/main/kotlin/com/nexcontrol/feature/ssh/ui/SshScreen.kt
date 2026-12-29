package com.nexcontrol.feature.ssh.ui

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.ConnectionKindTile
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.ErrorPanel
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.components.LatencyChip
import com.nexcontrol.core.ui.components.NexBottomSheet
import com.nexcontrol.core.ui.components.NexDropdownMenu
import com.nexcontrol.core.ui.components.SessionStateIndicator
import com.nexcontrol.core.ui.components.SheetOption
import com.nexcontrol.core.ui.components.rememberHaptics
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.ssh.R
import com.nexcontrol.feature.ssh.session.TerminalSession
import com.nexcontrol.protocol.terminal.KeyEncoder
import kotlinx.coroutines.launch

@Composable
fun SshRoute(
    connectionId: ConnectionId?,
    onBack: () -> Unit,
    onAddConnection: () -> Unit,
    onHome: () -> Unit,
    viewModel: SshViewModel = hiltViewModel(),
) {
    LaunchedEffect(connectionId) { connectionId?.let(viewModel::openConnection) }
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val selectedId by viewModel.selected.collectAsStateWithLifecycle()
    val session = sessions.firstOrNull { it.id == selectedId } ?: sessions.lastOrNull()
    if (session == null) {
        NoSessions(viewModel, onBack, onHome, onAddConnection)
    } else {
        SessionsScreen(viewModel, sessions, session, onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoSessions(viewModel: SshViewModel, onBack: () -> Unit, onHome: () -> Unit, onAddConnection: () -> Unit) {
    val saved by viewModel.savedConnections.collectAsStateWithLifecycle()
    val error by viewModel.openError.collectAsStateWithLifecycle()
    var quick by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ssh_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) } },
                actions = {
                    OutlinedButton(onClick = { quick = true }) { Text(stringResource(R.string.ssh_quick_connect)) }
                    IconButton(onClick = onHome) { Icon(Icons.Filled.Home, stringResource(com.nexcontrol.core.ui.R.string.ui_home)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            error?.let { ErrorPanel(it, Modifier.padding(Spacing.lg)) }
            if (saved.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Terminal,
                    title = stringResource(R.string.ssh_no_connections_title),
                    message = stringResource(R.string.ssh_no_connections_message),
                    actionLabel = stringResource(R.string.ssh_add_connection),
                    onAction = onAddConnection,
                )
            } else {
                Text(
                    stringResource(R.string.ssh_saved_connections),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(Spacing.lg),
                )
                LazyColumn {
                    items(saved, key = { it.id.value }) { c ->
                        ItemRow(
                            title = c.name,
                            icon = Icons.Outlined.Terminal,
                            subtitle = c.endpointSummary,
                            leading = { ConnectionKindTile(ConnectionKind.SSH) },
                            onClick = { viewModel.openConnection(c.id) },
                        )
                    }
                }
            }
        }
    }
    if (quick) QuickConnectDialog(viewModel) { quick = false }
}

@Composable
private fun QuickConnectDialog(viewModel: SshViewModel, onDismiss: () -> Unit) {
    var invalid by remember { mutableStateOf(false) }
    TextInputDialog(
        title = stringResource(R.string.ssh_quick_connect),
        label = stringResource(R.string.ssh_quick_connect_hint),
        initial = "",
        monospace = true,
        error = if (invalid) stringResource(R.string.ssh_quick_connect_invalid) else null,
        onDismiss = onDismiss,
        onConfirm = { target -> if (viewModel.quickConnect(target.trim())) onDismiss() else invalid = true },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SessionsScreen(viewModel: SshViewModel, sessions: List<TerminalSession>, session: TerminalSession, onBack: () -> Unit) {
    val state by session.state.collectAsStateWithLifecycle()
    val title by session.title.collectAsStateWithLifecycle()
    val latency by session.latency.collectAsStateWithLifecycle()
    val error by session.error.collectAsStateWithLifecycle()
    val prompt by session.prompts.pending.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val sticky by viewModel.sticky.collectAsStateWithLifecycle()
    val snippets by viewModel.snippets.collectAsStateWithLifecycle()
    val controller = remember { TerminalController() }
    var fontSize by rememberSaveable(session.id.value) { mutableFloatStateOf(session.preferences.fontSizeSp.toFloat()) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val copiedText = stringResource(R.string.ssh_copied)
    val savedText = stringResource(R.string.ssh_saved)
    val reduced = LocalReducedMotion.current

    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<TerminalSession?>(null) }
    var saveAs by remember { mutableStateOf<TerminalSession?>(null) }
    var closeAll by remember { mutableStateOf(false) }
    var showSnippets by remember { mutableStateOf(false) }
    var newSessionPicker by remember { mutableStateOf(false) }
    var pendingPaste by remember { mutableStateOf<String?>(null) }
    var immersive by rememberSaveable { mutableStateOf(false) }
    // A short window with the keyboard up (a phone in landscape) leaves no room for the terminal under the app
    // bar and tabs: the chrome folds away until the keyboard closes (D8).
    val imeVisible = WindowInsets.isImeVisible
    val shortWindow = LocalConfiguration.current.screenHeightDp < COMPACT_HEIGHT_DP
    val hideChrome = immersive || (imeVisible && shortWindow)

    fun paste() = scope.launch {
        val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: return@launch
        if (KeyEncoder.isRiskyPaste(text, session.emulator.bracketedPaste)) {
            pendingPaste = text
        } else {
            session.send(KeyEncoder.encodePaste(text, session.emulator.bracketedPaste))
        }
    }

    // Session-level actions live on each session's tab (long-press, or TalkBack actions) and at the end of the
    // overflow for the current session; the bar itself keeps only what applies to the terminal in front of you.
    val sessionActions = SessionActions(
        onRename = { rename = it },
        onDuplicate = viewModel::duplicate,
        onSave = { saveAs = it },
        onDisconnect = { it.disconnect() },
        onReconnect = { it.reconnect() },
        onClose = viewModel::close,
        onCloseAll = { closeAll = true },
    )

    Scaffold(
        topBar = {
            AnimatedVisibility(
                visible = !hideChrome,
                enter = if (reduced) EnterTransition.None else expandVertically() + fadeIn(),
                exit = if (reduced) ExitTransition.None else shrinkVertically() + fadeOut(),
            ) {
                TopAppBar(
                    title = {
                        Column {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val ms = latency
                            if (state == SessionState.CONNECTED && ms != null) LatencyChip(ms.toInt()) else SessionStateIndicator(state)
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) } },
                    actions = {
                        IconButton(onClick = viewModel::openSearch) { Icon(Icons.Outlined.Search, stringResource(R.string.ssh_action_search)) }
                        IconButton(onClick = { showSnippets = true }) { Icon(Icons.Outlined.Code, stringResource(R.string.ssh_action_snippets)) }
                        IconButton(onClick = { paste() }) { Icon(Icons.Outlined.ContentPaste, stringResource(R.string.ssh_action_paste)) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.ssh_action_more)) }
                            NexDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                FontSizeStepper(size = fontSize, onChange = { fontSize = it }, modifier = Modifier.padding(horizontal = Spacing.sm))
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.ssh_full_screen)) },
                                    leadingIcon = { Icon(Icons.Outlined.Fullscreen, contentDescription = null) },
                                    onClick = { menu = false; immersive = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.ssh_action_copy_all)) },
                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        menu = false
                                        scope.launch {
                                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("terminal", session.emulator.transcript())))
                                            snackbar.showSnackbar(copiedText)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.ssh_action_clear)) },
                                    leadingIcon = { Icon(Icons.Outlined.ClearAll, contentDescription = null) },
                                    onClick = { menu = false; session.emulator.clearScreenAndScrollback(); controller.scrollToBottom() },
                                )
                                HorizontalDivider()
                                SessionMenuItems(session, state, sessionActions) { menu = false }
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Consumed, so the navigation bar is not added to the keyboard's height a second time.
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().imePadding()) {
            if (!hideChrome) {
                SessionTabs(sessions, session, sessionActions, onSelect = { viewModel.select(it.id) }, onNew = { newSessionPicker = true })
            }
            search?.let { s ->
                SearchBar(
                    state = s,
                    onQuery = { viewModel.search(session, it) },
                    onNext = { viewModel.moveSearch(1) },
                    onPrevious = { viewModel.moveSearch(-1) },
                    onClose = viewModel::closeSearch,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                TerminalPane(
                    session = session,
                    controller = controller,
                    fontSizeSp = fontSize,
                    searchMatches = search?.matches.orEmpty(),
                    activeMatch = search?.active,
                    onFontSizeChange = { fontSize = it },
                    onTyped = { viewModel.refreshSuggestions(session) },
                    onPasteRequested = { paste() },
                    onCopied = { scope.launch { snackbar.showSnackbar(copiedText) } },
                    takeSticky = viewModel::takeSticky,
                    modifier = Modifier.fillMaxSize(),
                )
                StatusOverlay(state, error, onReconnect = session::reconnect, onClose = { viewModel.close(session) })
                if (immersive) {
                    FilledTonalIconButton(
                        onClick = { immersive = false },
                        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(Spacing.sm),
                    ) { Icon(Icons.Outlined.FullscreenExit, stringResource(R.string.ssh_exit_full_screen)) }
                }
            }
            SuggestionBar(suggestions, onAccept = { viewModel.accept(session, it) }, onDismiss = viewModel::dismissSuggestions)
            ExtraKeysBar(controller, sticky, viewModel::toggleCtrl, viewModel::toggleAlt, viewModel::takeSticky, onPaste = { paste() })
        }
    }

    // Back leaves full screen first, then the screen (the session keeps running either way).
    BackHandler(enabled = immersive) { immersive = false }
    prompt?.let { SessionPromptDialog(it) }
    rename?.let { target ->
        val current by target.title.collectAsStateWithLifecycle()
        TextInputDialog(stringResource(R.string.ssh_rename_title), stringResource(R.string.ssh_session_name), current, { rename = null }, {
            target.rename(it)
            rename = null
        })
    }
    saveAs?.let { target ->
        val current by target.title.collectAsStateWithLifecycle()
        TextInputDialog(stringResource(R.string.ssh_action_save), stringResource(R.string.ssh_session_name), current, { saveAs = null }, { name ->
            saveAs = null
            viewModel.saveAsConnection(target, name) { scope.launch { snackbar.showSnackbar(savedText) } }
        })
    }
    if (closeAll) {
        ConfirmationDialog(
            title = stringResource(R.string.ssh_close_all_title),
            message = stringResource(R.string.ssh_close_all_message),
            confirmLabel = stringResource(R.string.ssh_action_close_all),
            onConfirm = {
                closeAll = false
                viewModel.closeAll()
            },
            onDismiss = { closeAll = false },
        )
    }
    pendingPaste?.let { text ->
        ConfirmationDialog(
            title = stringResource(R.string.ssh_paste_title),
            message = stringResource(R.string.ssh_paste_message),
            details = text.take(PASTE_PREVIEW),
            confirmLabel = stringResource(R.string.ssh_paste_confirm),
            onConfirm = {
                session.send(KeyEncoder.encodePaste(text, session.emulator.bracketedPaste))
                pendingPaste = null
            },
            onDismiss = { pendingPaste = null },
        )
    }
    if (showSnippets) {
        SnippetsSheet(
            snippets = snippets,
            onDismiss = { showSnippets = false },
            onInsert = {
                session.send(it.command.toByteArray())
                showSnippets = false
            },
            onRun = {
                session.send((it.command + "\r").toByteArray())
                showSnippets = false
            },
            onSave = viewModel::saveSnippet,
            onDelete = viewModel::deleteSnippet,
        )
    }
    if (newSessionPicker) NewSessionPicker(viewModel) { newSessionPicker = false }
}

/** What can be done to a whole session; offered on its tab and in the overflow for the current one. */
private class SessionActions(
    val onRename: (TerminalSession) -> Unit,
    val onDuplicate: (TerminalSession) -> Unit,
    val onSave: (TerminalSession) -> Unit,
    val onDisconnect: (TerminalSession) -> Unit,
    val onReconnect: (TerminalSession) -> Unit,
    val onClose: (TerminalSession) -> Unit,
    val onCloseAll: () -> Unit,
)

@Composable
private fun SessionMenuItems(session: TerminalSession, state: SessionState, actions: SessionActions, dismiss: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(R.string.ssh_action_rename)) }, onClick = { dismiss(); actions.onRename(session) })
    if (session.connection != null) {
        DropdownMenuItem(text = { Text(stringResource(R.string.ssh_action_duplicate)) }, onClick = { dismiss(); actions.onDuplicate(session) })
    } else {
        DropdownMenuItem(text = { Text(stringResource(R.string.ssh_action_save)) }, onClick = { dismiss(); actions.onSave(session) })
    }
    if (state == SessionState.CONNECTED) {
        DropdownMenuItem(text = { Text(stringResource(R.string.ssh_action_disconnect)) }, onClick = { dismiss(); actions.onDisconnect(session) })
    } else {
        DropdownMenuItem(text = { Text(stringResource(R.string.ssh_reconnect)) }, onClick = { dismiss(); actions.onReconnect(session) })
    }
    DropdownMenuItem(text = { Text(stringResource(R.string.ssh_close_session)) }, onClick = { dismiss(); actions.onClose(session) })
    DropdownMenuItem(
        text = { Text(stringResource(R.string.ssh_action_close_all), color = MaterialTheme.colorScheme.error) },
        onClick = { dismiss(); actions.onCloseAll() },
    )
}

/** A- 13 A+: stays open while adjusting and shows the size it sets. Pinch-to-zoom does the same on the terminal. */
@Composable
private fun FontSizeStepper(size: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = Spacing.touchTarget), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange((size - 1).coerceAtLeast(MIN_FONT)) }, enabled = size > MIN_FONT) {
            Icon(Icons.Outlined.TextDecrease, stringResource(R.string.ssh_action_font_smaller))
        }
        Text(
            stringResource(R.string.ssh_font_size, size.toInt()),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = Spacing.xs).semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = { onChange((size + 1).coerceAtMost(MAX_FONT)) }, enabled = size < MAX_FONT) {
            Icon(Icons.Outlined.TextIncrease, stringResource(R.string.ssh_action_font_bigger))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionTabs(
    sessions: List<TerminalSession>,
    current: TerminalSession,
    actions: SessionActions,
    onSelect: (TerminalSession) -> Unit,
    onNew: () -> Unit,
) {
    val index = sessions.indexOf(current).coerceAtLeast(0)
    val haptics = rememberHaptics()
    val menuLabel = stringResource(R.string.ssh_session_actions)
    PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = Spacing.sm) {
        sessions.forEach { s ->
            val t by s.title.collectAsStateWithLifecycle()
            val st by s.state.collectAsStateWithLifecycle()
            var menu by remember { mutableStateOf(false) }
            val isCurrent = s == current
            Box {
                Row(
                    Modifier
                        .heightIn(min = Spacing.touchTarget)
                        .combinedClickable(
                            role = Role.Tab,
                            onClick = { onSelect(s) },
                            onLongClickLabel = menuLabel,
                            onLongClick = {
                                haptics.longPress()
                                menu = true
                            },
                        )
                        .semantics {
                            selected = isCurrent
                            customActions = listOf(
                                CustomAccessibilityAction(menuLabel) {
                                    menu = true
                                    true
                                },
                            )
                        }
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        t,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (st != SessionState.CONNECTED) SessionStateIndicator(st)
                }
                NexDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    SessionMenuItems(s, st, actions) { menu = false }
                }
            }
        }
        Tab(selected = false, onClick = onNew, icon = { Icon(Icons.Filled.Add, stringResource(R.string.ssh_new_session)) })
    }
}

@Composable
private fun SearchBar(state: SearchState, onQuery: (String) -> Unit, onNext: () -> Unit, onPrevious: () -> Unit, onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.ssh_search_placeholder)) },
                singleLine = true,
                modifier = Modifier.weight(1f).padding(vertical = Spacing.xs),
            )
            Text(
                if (state.matches.isEmpty()) {
                    if (state.query.isEmpty()) "" else stringResource(R.string.ssh_search_none)
                } else {
                    stringResource(R.string.ssh_search_count, state.index + 1, state.matches.size)
                },
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = Spacing.sm),
            )
            IconButton(onClick = onPrevious, enabled = state.matches.isNotEmpty()) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.ssh_search_previous)) }
            IconButton(onClick = onNext, enabled = state.matches.isNotEmpty()) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.ssh_search_next)) }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ssh_search_close)) }
        }
    }
}

/**
 * Connecting / ended / failed: a centred card over the terminal with one clear primary action. It scrolls, so
 * its actions stay reachable when the keyboard leaves little room.
 */
@Composable
private fun BoxScope.StatusOverlay(state: SessionState, error: com.nexcontrol.core.common.NexException?, onReconnect: () -> Unit, onClose: () -> Unit) {
    if (state == SessionState.CONNECTED || (state == SessionState.FAILED && error == null)) return
    Box(
        Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(Spacing.lg).widthIn(max = 480.dp),
    ) {
        if (state == SessionState.FAILED && error != null) {
            // The error panel is already a card; it is not wrapped in a second one.
            ErrorPanel(error, onRetry = onReconnect, extraAction = { OutlinedButton(onClick = onClose) { Text(stringResource(R.string.ssh_close_session)) } })
            return@Box
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = OVERLAY_ALPHA),
            shape = MaterialTheme.shapes.extraLarge,
            shadowElevation = 6.dp,
        ) {
            if (state == SessionState.DISCONNECTED) {
                Column(
                    Modifier.padding(Spacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Icon(Icons.Outlined.LinkOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                    Text(stringResource(R.string.ssh_session_ended), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        OutlinedButton(onClick = onClose) { Text(stringResource(R.string.ssh_close_session)) }
                        Button(onClick = onReconnect) { Text(stringResource(R.string.ssh_reconnect)) }
                    }
                }
            } else {
                Row(
                    Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Text(stringResource(R.string.ssh_connecting), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun NewSessionPicker(viewModel: SshViewModel, onDismiss: () -> Unit) {
    val saved by viewModel.savedConnections.collectAsStateWithLifecycle()
    var quick by remember { mutableStateOf(false) }
    if (quick) {
        QuickConnectDialog(viewModel, onDismiss)
        return
    }
    NexBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ssh_new_session)) {
        SheetOption(
            title = stringResource(R.string.ssh_quick_connect),
            supporting = stringResource(R.string.ssh_quick_connect_hint),
            leading = { Icon(Icons.Outlined.Bolt, contentDescription = null) },
            onClick = { quick = true },
        )
        HorizontalDivider(Modifier.padding(horizontal = Spacing.xl), color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn {
            items(saved, key = { it.id.value }) { c ->
                SheetOption(
                    title = c.name,
                    supporting = c.endpointSummary,
                    leading = { ConnectionKindTile(ConnectionKind.SSH) },
                    onClick = {
                        viewModel.newSession(c.id)
                        onDismiss()
                    },
                )
            }
        }
    }
}

private const val PASTE_PREVIEW = 400
private const val MIN_FONT = 8f
private const val MAX_FONT = 32f
private const val OVERLAY_ALPHA = 0.94f
private const val COMPACT_HEIGHT_DP = 480
