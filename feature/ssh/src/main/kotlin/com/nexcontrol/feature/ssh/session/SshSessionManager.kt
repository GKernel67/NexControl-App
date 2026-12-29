package com.nexcontrol.feature.ssh.session

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.repository.CommandHistoryRepository
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SshAuth
import com.nexcontrol.core.model.SshConfig
import com.nexcontrol.core.model.TerminalPreferences
import com.nexcontrol.protocol.ssh.KnownHostStore
import com.nexcontrol.protocol.ssh.SshAuthentication
import com.nexcontrol.protocol.ssh.SshConnector
import com.nexcontrol.protocol.ssh.SshEndpoint
import com.nexcontrol.protocol.terminal.suggest.SuggestionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Ad-hoc connection details for "quick connect" (not saved unless the user chooses to). */
data class QuickConnect(val host: String, val port: Int, val username: String)

/**
 * Owns all SSH sessions for the process. Sessions are independent: one dropping never affects the
 * others. Credentials are fetched from the vault only at connect time and wiped after
 * authentication.
 */
@Singleton
class SshSessionManager @Inject constructor(
    private val connections: ConnectionRepository,
    private val connectionService: ConnectionService,
    private val credentials: CredentialService,
    private val knownHosts: KnownHostRepository,
    private val commandHistory: CommandHistoryRepository,
    private val settings: SettingsRepository,
    private val registry: SessionRegistry,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // sshj's security set-up loads classes and service files from the APK (a few hundred ms): started here on
    // the IO scope, so opening the SSH screen never blocks the main thread (StrictMode, screen transition).
    private val connector = scope.async { SshConnector(KnownHostsAdapter()) }

    private val _sessions = MutableStateFlow<List<TerminalSession>>(emptyList())
    val sessions: StateFlow<List<TerminalSession>> = _sessions.asStateFlow()

    val suggestions = SuggestionEngine()
    private var historyLoaded = false

    suspend fun open(connectionId: ConnectionId): TerminalSession {
        val connection = connections.get(connectionId) ?: throw NexException(ErrorKind.NOT_FOUND)
        val config = connection.config as? SshConfig ?: throw NexException(ErrorKind.UNSUPPORTED)
        connectionService.markConnected(connectionId)
        return create(
            connection = connection,
            endpoint = SshEndpoint(
                host = config.host,
                port = config.port,
                username = config.username,
                connectTimeoutMillis = config.connectTimeoutSeconds * MILLIS,
                keepAliveSeconds = config.keepAliveSeconds,
                compression = config.compression,
            ),
            preferences = config.terminal,
            startupCommand = config.startupCommand,
            authProvider = { broker -> resolveAuth(config, broker) },
        )
    }

    suspend fun quickConnect(target: QuickConnect): TerminalSession = create(
        connection = null,
        endpoint = SshEndpoint(target.host, target.port, target.username),
        preferences = TerminalPreferences(),
        startupCommand = "",
        authProvider = { broker -> passwordPrompt(broker, "${target.username}@${target.host}") },
    )

    /** Opens another session to the same connection (e.g. a second shell). */
    suspend fun duplicate(session: TerminalSession): TerminalSession? = session.connection?.let { open(it.id) }

    private suspend fun create(
        connection: Connection?,
        endpoint: SshEndpoint,
        preferences: TerminalPreferences,
        startupCommand: String,
        authProvider: suspend (PromptBroker) -> SshAuthentication,
    ): TerminalSession {
        loadHistoryOnce()
        val session = TerminalSession(
            id = SessionId.random(),
            connection = connection,
            endpoint = endpoint,
            preferences = preferences,
            startupCommand = startupCommand,
            scope = scope,
            connector = connector.await(),
            authProvider = authProvider,
            onStateChanged = { registry.upsert(it.info) },
            onCommandSubmitted = { command -> recordCommand(connection?.id, command) },
        )
        _sessions.update { it + session }
        registry.upsert(session.info)
        session.start()
        return session
    }

    fun close(session: TerminalSession) {
        session.disconnect()
        _sessions.update { it - session }
        registry.remove(session.id)
    }

    fun closeAll() = _sessions.value.forEach(::close)

    fun find(id: SessionId): TerminalSession? = _sessions.value.firstOrNull { it.id == id }

    /** Saves a quick-connect session as a connection ("ask for password every time"). */
    suspend fun saveAsConnection(session: TerminalSession, name: String): Connection? {
        if (session.connection != null) return session.connection
        val parts = session.title.value.split('@')
        val user = parts.firstOrNull().orEmpty()
        val host = parts.getOrNull(1)?.substringBefore(':').orEmpty()
        val now = clock.instant()
        return connectionService.save(
            Connection(
                id = ConnectionId.random(),
                name = name,
                config = SshConfig(host = host, username = user),
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private suspend fun resolveAuth(config: SshConfig, broker: PromptBroker): SshAuthentication =
        when (val auth = config.auth) {
            is SshAuth.Password -> auth.credentialId?.let { id ->
                credentials.secret(id)?.let { SshAuthentication.Password(it) }
            } ?: passwordPrompt(broker, "${config.username}@${config.host}")
            is SshAuth.PublicKey -> {
                val key = credentials.secret(auth.keyCredentialId)
                    ?: throw NexException(ErrorKind.AUTHENTICATION_FAILED, "Private key missing from the vault")
                SshAuthentication.PrivateKey(key, credentials.passphrase(auth.keyCredentialId))
            }
            SshAuth.KeyboardInteractive -> SshAuthentication.KeyboardInteractive { prompt, echo ->
                broker.askSecret("${config.username}@${config.host}", prompt, echo)
            }
        }

    private suspend fun passwordPrompt(broker: PromptBroker, target: String): SshAuthentication {
        val secret = broker.askSecret(target, "Password", echo = false)
            ?: throw NexException(ErrorKind.CANCELLED, "Password entry cancelled")
        return SshAuthentication.Password(secret)
    }

    private suspend fun loadHistoryOnce() {
        if (historyLoaded) return
        historyLoaded = true
        if (settings.current().suggestionsFromHistory) {
            suggestions.addHistory(commandHistory.recent(null).asReversed())
        }
    }

    private fun recordCommand(connectionId: ConnectionId?, command: String) {
        scope.launch {
            if (!settings.current().suggestionsFromHistory) return@launch
            suggestions.recordCommand(command)
            commandHistory.add(connectionId, command)
        }
    }

    private inner class KnownHostsAdapter : KnownHostStore {
        override suspend fun find(host: String, port: Int): KnownHost? = knownHosts.find(host, port, KnownHostKind.SSH)
        override suspend fun save(host: String, port: Int, keyType: String, fingerprint: String) =
            knownHosts.save(KnownHost(host, port, KnownHostKind.SSH, keyType, fingerprint, clock.instant()))
    }

    private companion object { const val MILLIS = 1_000 }
}
