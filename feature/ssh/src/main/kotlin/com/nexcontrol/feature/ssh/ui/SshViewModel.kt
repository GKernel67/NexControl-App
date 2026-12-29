package com.nexcontrol.feature.ssh.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.domain.repository.SnippetRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.model.Snippet
import com.nexcontrol.core.model.SnippetId
import com.nexcontrol.feature.ssh.session.QuickConnect
import com.nexcontrol.feature.ssh.session.SshSessionManager
import com.nexcontrol.feature.ssh.session.TerminalSession
import com.nexcontrol.protocol.terminal.KeyModifiers
import com.nexcontrol.protocol.terminal.SearchMatch
import com.nexcontrol.protocol.terminal.suggest.Suggestion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchState(val query: String = "", val matches: List<SearchMatch> = emptyList(), val index: Int = -1) {
    val active: SearchMatch? get() = matches.getOrNull(index)
}

/** One-shot Ctrl/Alt from the on-screen keys; a long press locks the modifier. */
data class StickyModifiers(val ctrl: Boolean = false, val alt: Boolean = false, val ctrlLocked: Boolean = false, val altLocked: Boolean = false)

@HiltViewModel
class SshViewModel @Inject constructor(
    private val manager: SshSessionManager,
    connections: ConnectionRepository,
    private val snippetRepository: SnippetRepository,
    settings: SettingsRepository,
) : ViewModel() {

    val sessions: StateFlow<List<TerminalSession>> = manager.sessions

    private val _selected = MutableStateFlow<SessionId?>(null)
    val selected: StateFlow<SessionId?> = _selected.asStateFlow()

    val savedConnections: StateFlow<List<Connection>> = connections.observeAll()
        .map { list -> list.filter { it.kind == ConnectionKind.SSH } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    val snippets: StateFlow<List<Snippet>> =
        snippetRepository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    private val suggestionsEnabled = settings.settings.map { it.commandSuggestions }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _suggestions = MutableStateFlow<List<Suggestion>>(emptyList())
    val suggestions: StateFlow<List<Suggestion>> =
        combine(_suggestions, suggestionsEnabled) { list, on -> if (on) list else emptyList() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    private val _search = MutableStateFlow<SearchState?>(null)
    val search: StateFlow<SearchState?> = _search.asStateFlow()

    private val _sticky = MutableStateFlow(StickyModifiers())
    val sticky: StateFlow<StickyModifiers> = _sticky.asStateFlow()

    private val _openError = MutableStateFlow<NexException?>(null)
    val openError: StateFlow<NexException?> = _openError.asStateFlow()

    /** Attaches to an existing session for the connection, or opens a new one. */
    fun openConnection(id: ConnectionId) = viewModelScope.launch {
        val existing = manager.sessions.value.lastOrNull { it.connection?.id == id }
        if (existing != null) {
            _selected.value = existing.id
            if (existing.state.value == SessionState.FAILED || existing.state.value == SessionState.DISCONNECTED) existing.reconnect()
            return@launch
        }
        open { manager.open(id) }
    }

    fun newSession(id: ConnectionId) = viewModelScope.launch { open { manager.open(id) } }

    /** Parses `user@host[:port]`; returns false when the input is not usable. */
    fun quickConnect(target: String): Boolean {
        val user = target.substringBefore('@', "").trim()
        val hostPort = HostAddress.parse(target.substringAfter('@', ""))
        if (user.isEmpty() || HostAddress.validateHost(hostPort.host) != HostAddress.Validation.Valid) return false
        val port = hostPort.port ?: com.nexcontrol.core.model.SshConfig.DEFAULT_PORT
        if (!HostAddress.isValidPort(port)) return false
        viewModelScope.launch { open { manager.quickConnect(QuickConnect(hostPort.host, port, user)) } }
        return true
    }

    private suspend fun open(block: suspend () -> TerminalSession) {
        try {
            _selected.value = block().id
            _openError.value = null
        } catch (e: NexException) {
            NexLog.w(TAG, e) { "Could not open SSH session" }
            _openError.value = e
        }
    }

    fun select(id: SessionId) {
        _selected.value = id
        _search.value = null
        _suggestions.value = emptyList()
    }

    fun current(): TerminalSession? = manager.find(_selected.value ?: return manager.sessions.value.lastOrNull())
        ?: manager.sessions.value.lastOrNull()

    fun close(session: TerminalSession) {
        manager.close(session)
        if (_selected.value == session.id) _selected.value = manager.sessions.value.lastOrNull()?.id
    }

    fun closeAll() {
        manager.closeAll()
        _selected.value = null
    }

    fun duplicate(session: TerminalSession) = viewModelScope.launch { open { manager.duplicate(session) ?: session } }

    fun saveAsConnection(session: TerminalSession, name: String, onSaved: () -> Unit) = viewModelScope.launch {
        if (manager.saveAsConnection(session, name) != null) onSaved()
    }

    // Suggestions ---------------------------------------------------------------------------

    fun refreshSuggestions(session: TerminalSession) {
        val tracker = session.inputTracker
        _suggestions.value = if (tracker.isReliable && !session.emulator.isAlternateScreen) {
            manager.suggestions.suggest(tracker.text)
        } else {
            emptyList()
        }
    }

    fun dismissSuggestions() {
        _suggestions.value = emptyList()
    }

    fun accept(session: TerminalSession, suggestion: Suggestion) {
        session.send(suggestion.insertText.toByteArray(Charsets.UTF_8))
        session.trackTyped(suggestion.insertText)
        refreshSuggestions(session)
    }

    // Modifiers -----------------------------------------------------------------------------

    fun toggleCtrl(lock: Boolean = false) = _sticky.update {
        if (lock) it.copy(ctrl = !it.ctrlLocked, ctrlLocked = !it.ctrlLocked) else it.copy(ctrl = !it.ctrl, ctrlLocked = false)
    }

    fun toggleAlt(lock: Boolean = false) = _sticky.update {
        if (lock) it.copy(alt = !it.altLocked, altLocked = !it.altLocked) else it.copy(alt = !it.alt, altLocked = false)
    }

    fun takeSticky(): KeyModifiers {
        val s = _sticky.value
        _sticky.value = s.copy(ctrl = s.ctrlLocked, alt = s.altLocked)
        return KeyModifiers(ctrl = s.ctrl, alt = s.alt)
    }

    // Search --------------------------------------------------------------------------------

    fun openSearch() {
        _search.value = SearchState()
    }

    fun closeSearch() {
        _search.value = null
    }

    fun search(session: TerminalSession, query: String) {
        val matches = session.emulator.search(query)
        _search.value = SearchState(query, matches, if (matches.isEmpty()) -1 else matches.lastIndex)
    }

    fun moveSearch(delta: Int) = _search.update { s ->
        if (s == null || s.matches.isEmpty()) s else s.copy(index = (s.index + delta).mod(s.matches.size))
    }

    // Snippets ------------------------------------------------------------------------------

    fun saveSnippet(name: String, command: String) = viewModelScope.launch {
        snippetRepository.upsert(Snippet(SnippetId.random(), name.trim(), command))
    }

    fun deleteSnippet(snippet: Snippet) = viewModelScope.launch { snippetRepository.delete(snippet.id) }

    private companion object {
        const val TAG = "SshUi"
        const val STOP_MS = 5_000L
    }
}
