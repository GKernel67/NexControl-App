package com.nexcontrol.feature.ssh.session

import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.model.TerminalPreferences
import com.nexcontrol.protocol.ssh.HostKeyPrompt
import com.nexcontrol.protocol.ssh.PtySize
import com.nexcontrol.protocol.ssh.SshAuthentication
import com.nexcontrol.protocol.ssh.SshConnection
import com.nexcontrol.protocol.ssh.SshConnector
import com.nexcontrol.protocol.ssh.SshEndpoint
import com.nexcontrol.protocol.ssh.SshShell
import com.nexcontrol.protocol.terminal.TerminalEmulator
import com.nexcontrol.protocol.terminal.suggest.InputLineTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/**
 * One interactive SSH session: a connection, a PTY shell and the terminal emulator showing it. The
 * emulator outlives reconnects so scrollback is kept across connection drops.
 */
class TerminalSession internal constructor(
    val id: SessionId,
    val connection: Connection?,
    private val endpoint: SshEndpoint,
    val preferences: TerminalPreferences,
    private val startupCommand: String,
    private val scope: CoroutineScope,
    private val connector: SshConnector,
    private val authProvider: suspend (PromptBroker) -> SshAuthentication,
    private val onStateChanged: (TerminalSession) -> Unit,
    private val onCommandSubmitted: (String) -> Unit,
) {
    val prompts = PromptBroker()
    val emulator = TerminalEmulator(DEFAULT_COLUMNS, DEFAULT_ROWS, preferences.scrollbackLines) { reply -> send(reply) }
    val inputTracker = InputLineTracker()

    private val _state = MutableStateFlow(SessionState.CONNECTING)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _error = MutableStateFlow<NexException?>(null)
    val error: StateFlow<NexException?> = _error.asStateFlow()

    private val _title = MutableStateFlow(connection?.name ?: "${endpoint.username}@${endpoint.host}")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _latency = MutableStateFlow<Long?>(null)
    val latency: StateFlow<Long?> = _latency.asStateFlow()

    /** Bumped whenever the screen changes; the view redraws on change. */
    private val _screenVersion = MutableStateFlow(0L)
    val screenVersion: StateFlow<Long> = _screenVersion.asStateFlow()

    val startedAt: Instant = Instant.now()
    private var sshConnection: SshConnection? = null
    private var shell: SshShell? = null
    private var job: Job? = null
    private var userRenamed = false
    private var columns = DEFAULT_COLUMNS
    private var rows = DEFAULT_ROWS

    init {
        emulator.onTitleChanged = { t -> if (!userRenamed && t.isNotBlank()) _title.value = t }
    }

    val info: SessionInfo
        get() = SessionInfo(id, connection?.id, ConnectionKind.SSH, _title.value, _state.value, startedAt, _latency.value, _error.value?.kind?.name)

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    private suspend fun run() {
        _error.value = null
        setState(SessionState.CONNECTING)
        try {
            val auth = authProvider(prompts)
            val hostKeyPrompt = HostKeyPrompt { prompts.confirmHostKey(it) }
            val conn = connector.connect(endpoint, auth, hostKeyPrompt)
            sshConnection = conn
            val sh = conn.openShell(preferences.terminalType, PtySize(columns, rows))
            shell = sh
            setState(SessionState.CONNECTED)
            if (startupCommand.isNotBlank()) sh.write((startupCommand + "\r").toByteArray())
            val latencyJob = scope.launch { pollLatency(conn) }
            try {
                sh.readLoop { bytes, n ->
                    emulator.feed(bytes, 0, n)
                    _screenVersion.value = emulator.version
                }
            } finally {
                latencyJob.cancel()
            }
            // The remote shell exited (e.g. `exit`): a normal end of the session.
            emulator.feed("\r\n\u001b[2m[session ended]\u001b[0m\r\n")
            _screenVersion.value = emulator.version
            setState(SessionState.DISCONNECTED)
        } catch (e: CancellationException) {
            setState(SessionState.DISCONNECTED)
            throw e
        } catch (e: Throwable) {
            val error = ErrorClassifier.classify(e, endpoint.host)
            NexLog.w(TAG, e) { "SSH session to ${endpoint.host} failed: ${error.kind}" }
            _error.value = error
            if (_state.value == SessionState.CONNECTED) {
                emulator.feed("\r\n\u001b[33m[connection lost]\u001b[0m\r\n")
                _screenVersion.value = emulator.version
            }
            setState(if (error.kind == ErrorKind.CANCELLED) SessionState.DISCONNECTED else SessionState.FAILED)
        } finally {
            closeTransport()
        }
    }

    private suspend fun pollLatency(conn: SshConnection) {
        while (scope.isActive) {
            _latency.value = conn.measureLatency()
            onStateChanged(this)
            delay(LATENCY_INTERVAL_MS)
        }
    }

    fun send(bytes: ByteArray) {
        val sh = shell ?: return
        scope.launch {
            try {
                sh.write(bytes)
            } catch (e: NexException) {
                NexLog.d(TAG) { "Write failed: ${e.kind}" }
            }
        }
    }

    /** Local tracking of the typed command line for suggestions and history. */
    fun trackTyped(text: String) {
        for (ch in text) {
            when (ch) {
                '\r', '\n' -> inputTracker.submit()?.let(onCommandSubmitted)
                '\u007f', '\b' -> inputTracker.backspace()
                else -> inputTracker.typed(ch.toString())
            }
        }
    }

    fun cancelLine() = inputTracker.reset()

    fun markLineUnreliable() = inputTracker.unknownEdit()

    fun resize(newColumns: Int, newRows: Int) {
        if (newColumns == columns && newRows == rows) return
        columns = newColumns
        rows = newRows
        emulator.resize(newColumns, newRows)
        _screenVersion.value = emulator.version
        val sh = shell ?: return
        scope.launch { sh.resize(PtySize(newColumns, newRows)) }
    }

    fun rename(name: String) {
        if (name.isBlank()) return
        userRenamed = true
        _title.value = name.trim()
        onStateChanged(this)
    }

    fun reconnect() {
        if (_state.value == SessionState.CONNECTED || job?.isActive == true) return
        emulator.feed("\r\n\u001b[2m[reconnecting…]\u001b[0m\r\n")
        setState(SessionState.RECONNECTING)
        start()
    }

    fun disconnect() {
        prompts.cancel()
        job?.cancel()
        closeTransport()
        setState(SessionState.DISCONNECTED)
    }

    private fun closeTransport() {
        shell?.close()
        shell = null
        sshConnection?.close()
        sshConnection = null
        _latency.value = null
    }

    private fun setState(state: SessionState) {
        _state.value = state
        onStateChanged(this)
    }

    companion object {
        private const val TAG = "SshSession"
        private const val DEFAULT_COLUMNS = 80
        private const val DEFAULT_ROWS = 24
        private const val LATENCY_INTERVAL_MS = 15_000L
    }
}
