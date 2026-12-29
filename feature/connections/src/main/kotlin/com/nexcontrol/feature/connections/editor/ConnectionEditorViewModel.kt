package com.nexcontrol.feature.connections.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.NetworkProbe
import com.nexcontrol.core.domain.ProbeResult
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.CredentialRepository
import com.nexcontrol.core.domain.repository.FolderRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Credential
import com.nexcontrol.core.model.CredentialId
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.model.EngineSupport
import com.nexcontrol.protocol.sql.SqlClient
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.protocol.iot.homeassistant.HaEndpoint
import com.nexcontrol.protocol.iot.homeassistant.HaWebSocketClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import com.nexcontrol.protocol.rdp.RdpNegotiation
import com.nexcontrol.protocol.rdp.RdpNegotiationResult
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.security.Secret
import com.nexcontrol.protocol.ssh.SshKeys
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

data class EditorArgs(val connectionId: ConnectionId?, val kind: ConnectionKind)

/** Field-level problems shown under the relevant input. */
enum class FieldError { NAME_REQUIRED, HOST_REQUIRED, HOST_INVALID, PORT_INVALID, USERNAME_REQUIRED, FILE_REQUIRED, ENGINE_UNSUPPORTED, KEY_REQUIRED, KEY_INVALID, KEY_PASSPHRASE }

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Success(val latencyMillis: Long, val address: String) : TestState
    /** [databases]: what the server does have, when the configured database does not exist. */
    data class Failure(val error: NexException, val databases: List<String> = emptyList()) : TestState
}

data class EditorUiState(
    val loading: Boolean = true,
    val form: EditorForm? = null,
    val errors: Set<FieldError> = emptySet(),
    val saving: Boolean = false,
    val dirty: Boolean = false,
    val test: TestState = TestState.Idle,
    val saved: Boolean = false,
    val deleted: Boolean = false,
    val notFound: Boolean = false,
)

@HiltViewModel(assistedFactory = ConnectionEditorViewModel.Factory::class)
class ConnectionEditorViewModel @AssistedInject constructor(
    @Assisted private val args: EditorArgs,
    private val connections: ConnectionRepository,
    private val connectionService: ConnectionService,
    private val credentialService: CredentialService,
    credentialRepository: CredentialRepository,
    folderRepository: FolderRepository,
    private val probe: NetworkProbe,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(args: EditorArgs): ConnectionEditorViewModel
    }

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    val folders: StateFlow<List<Folder>> =
        folderRepository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    val credentials: StateFlow<List<Credential>> =
        credentialRepository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

    init {
        viewModelScope.launch {
            val form = args.connectionId?.let { id -> connections.get(id)?.let(EditorForm::from) }
            if (args.connectionId != null && form == null) {
                _state.update { it.copy(loading = false, notFound = true) }
            } else {
                _state.update { it.copy(loading = false, form = form ?: EditorForm.new(args.kind)) }
            }
        }
    }

    fun edit(transform: (EditorForm) -> EditorForm) = _state.update { s ->
        val form = s.form ?: return@update s
        s.copy(form = transform(form), dirty = true, errors = emptySet(), test = TestState.Idle)
    }

    fun updateConfig(transform: (ConnectionConfig) -> ConnectionConfig) = edit { it.copy(config = transform(it.config)) }

    fun generateKey() = viewModelScope.launch {
        val form = _state.value.form ?: return@launch
        val comment = "nexcontrol@" + form.name.ifBlank { "device" }.replace(Regex("[^A-Za-z0-9._-]"), "-")
        val key = withContext(Dispatchers.Default) { SshKeys.generateEd25519(comment) }
        edit { it.copy(credential = CredentialChoice.GeneratedKeyChoice(key), sshAuthType = SshAuthType.PUBLIC_KEY) }
    }

    /** Reads a private key file chosen with the system picker (size-limited). */
    fun importKeyFile(uri: Uri) = viewModelScope.launch {
        val text = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readNBytesCompat(MAX_KEY_FILE_BYTES)
                    String(bytes, Charsets.UTF_8)
                }
            }.getOrNull()
        }
        if (text.isNullOrBlank()) {
            _state.update { it.copy(errors = setOf(FieldError.KEY_INVALID)) }
        } else {
            edit { it.copy(credential = CredentialChoice.NewKey(privateKey = text.trim()), sshAuthType = SshAuthType.PUBLIC_KEY) }
        }
    }

    /**
     * SQLite needs a real file path, so the chosen document is copied into app-private storage.
     * The copy is what the SQL workspace opens.
     */
    fun importSqliteFile(uri: Uri) = viewModelScope.launch {
        val path = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, SQLITE_DIR).apply { mkdirs() }
                val target = File(dir, UUID.randomUUID().toString() + ".db")
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use(input::copyTo) }
                target.absolutePath
            }.getOrNull()
        }
        if (path != null) updateConfig { (it as? DatabaseConfig)?.copy(filePath = path) ?: it }
    }

    fun testConnection() = viewModelScope.launch {
        val form = _state.value.form ?: return@launch
        val port = form.port
        if (form.config.host.isBlank() || port == null) {
            _state.update { it.copy(errors = validate(form)) }
            return@launch
        }
        _state.update { it.copy(test = TestState.Running) }
        val host = form.config.host.trim()
        if (form.config is com.nexcontrol.core.model.RdpConfig) {
            // A real X.224 negotiation: proves an RDP server answers and reports the security it would use.
            val negotiated = withContext(Dispatchers.IO) { RdpNegotiation.negotiate(host, port, form.config.connectTimeoutSeconds * MILLIS) }
            _state.update {
                it.copy(
                    test = when (negotiated) {
                        is RdpNegotiationResult.Negotiated -> TestState.Success(negotiated.latencyMillis, "RDP · ${negotiated.protocol.label}")
                        is RdpNegotiationResult.Refused -> TestState.Failure(
                            NexException(ErrorKind.PROTOCOL_ERROR, RdpNegotiation.refusalReason(negotiated.code), host),
                        )
                        is RdpNegotiationResult.NotRdp -> TestState.Failure(
                            NexException(ErrorKind.PROTOCOL_ERROR, "not an RDP server: ${negotiated.detail}", host),
                        )
                        is RdpNegotiationResult.Failed -> TestState.Failure(negotiated.error)
                    },
                )
            }
            return@launch
        }
        val database = form.config as? DatabaseConfig
        if (database != null && database.engine.usesNetwork && database.engine.support == EngineSupport.SUPPORTED) {
            val config = database.copy(host = host, port = port)
            _state.update { it.copy(test = withContext(Dispatchers.IO) { testDatabase(config, form.credential) }) }
            return@launch
        }
        val hub = form.config as? IotHubConfig
        if (hub?.provider == IotHubType.HOME_ASSISTANT) {
            _state.update { it.copy(test = testHomeAssistant(hub.copy(host = host, port = port), form.credential)) }
            return@launch
        }
        val result = probe.probe(host, port)
        _state.update {
            it.copy(
                test = when (result) {
                    is ProbeResult.Reachable -> TestState.Success(result.latencyMillis, result.resolvedAddress)
                    is ProbeResult.Unreachable -> TestState.Failure(result.error)
                },
            )
        }
    }

    fun save() = viewModelScope.launch {
        val form = _state.value.form ?: return@launch
        val errors = validate(form)
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors) }
            return@launch
        }
        _state.update { it.copy(saving = true) }
        try {
            val credentialId = resolveCredential(form)
            val config = form.config
                .withHost(form.config.host.trim())
                .withPort(form.port ?: 0)
                .withUsername(form.username.trim())
                .withCredential(form.sshAuthType, credentialId)
            val now = Instant.now()
            connectionService.save(
                Connection(
                    id = form.id,
                    name = form.effectiveName,
                    description = form.description,
                    folderId = form.folderId,
                    tags = form.tags(),
                    favorite = form.favorite,
                    environment = form.environment,
                    config = config,
                    createdAt = form.createdAt ?: now,
                    updatedAt = now,
                ),
            )
            _state.update { it.copy(saving = false, saved = true, dirty = false) }
        } catch (e: NexException) {
            val fieldError = when (e.kind) {
                ErrorKind.AUTHENTICATION_FAILED -> FieldError.KEY_PASSPHRASE
                ErrorKind.INVALID_INPUT -> FieldError.KEY_INVALID
                else -> null
            }
            NexLog.w(TAG, e) { "Saving connection failed" }
            _state.update { it.copy(saving = false, errors = setOfNotNull(fieldError)) }
        }
    }

    fun delete() = viewModelScope.launch {
        val form = _state.value.form ?: return@launch
        connectionService.delete(form.id)
        _state.update { it.copy(deleted = true) }
    }

    /**
     * A real check for SQL servers: logs in and runs `SELECT 1`, so a wrong database name, password or TLS setting
     * shows up here, not later in the workspace. When the database does not exist, the ones that do are listed.
     */
    private suspend fun testDatabase(config: DatabaseConfig, credential: CredentialChoice): TestState {
        val password = when (credential) {
            is CredentialChoice.NewPassword -> credential.password.takeIf { it.isNotEmpty() }
            is CredentialChoice.Saved -> credentialService.secret(credential.id)?.reveal()
            else -> null
        }
        return try {
            val result = SqlClient.test(config, password)
            TestState.Success(result.latencyMillis, result.serverVersion)
        } catch (e: NexException) {
            val available = if (e.kind == ErrorKind.DATABASE_NOT_FOUND) {
                runCatching { SqlClient.listDatabases(config, password) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            TestState.Failure(e, available)
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            TestState.Failure(ErrorClassifier.classify(e, config.host))
        }
    }

    /**
     * A real check for Home Assistant: authenticates on the websocket API with the entered (or saved) token, so a
     * wrong token or a server that is not Home Assistant shows up before saving, not later on the hub screen.
     */
    private suspend fun testHomeAssistant(config: IotHubConfig, credential: CredentialChoice): TestState {
        if (!config.useTls && !config.allowInsecureRemote && !HostAddress.isLocalNetworkAddress(config.host)) {
            return TestState.Failure(NexException(ErrorKind.CLEARTEXT_BLOCKED, host = config.host))
        }
        val token = when (credential) {
            is CredentialChoice.NewPassword -> credential.password.takeIf { it.isNotEmpty() }
            is CredentialChoice.Saved -> credentialService.secret(credential.id)?.reveal()
            else -> null
        } ?: return TestState.Failure(NexException(ErrorKind.AUTHENTICATION_FAILED, "Enter the access token", config.host))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = HaWebSocketClient(HaEndpoint(config.host, config.port, config.useTls), { token }, scope)
        return try {
            withContext(Dispatchers.IO) {
                client.connect()
                val latency = client.ping()
                TestState.Success(latency, "Home Assistant ${client.version ?: ""}".trim())
            }
        } catch (e: NexException) {
            TestState.Failure(e)
        } finally {
            client.close()
            scope.cancel()
        }
    }

    /** Creates a vault credential for newly entered secrets; returns the id to reference. */
    private suspend fun resolveCredential(form: EditorForm): CredentialId? {
        val label = form.effectiveName
        return when (val choice = form.credential) {
            CredentialChoice.None -> null
            is CredentialChoice.Saved -> choice.id
            is CredentialChoice.NewPassword -> if (choice.password.isEmpty()) {
                null
            } else {
                val isToken = (form.config as? IotHubConfig)?.provider == IotHubType.HOME_ASSISTANT
                val kind = if (isToken) CredentialKind.TOKEN else CredentialKind.PASSWORD
                credentialService.create(kind, label, Secret.of(choice.password)).id
            }
            is CredentialChoice.NewKey -> {
                val passphrase = choice.passphrase.takeIf(String::isNotEmpty)?.let(Secret::of)
                val info = withContext(Dispatchers.Default) { SshKeys.inspect(Secret.of(choice.privateKey), passphrase?.copy()) }
                credentialService.create(
                    CredentialKind.PRIVATE_KEY,
                    label,
                    Secret.of(choice.privateKey),
                    passphrase,
                    publicInfo = info.publicKeyLine,
                ).id
            }
            is CredentialChoice.GeneratedKeyChoice -> credentialService.create(
                CredentialKind.PRIVATE_KEY,
                label,
                choice.key.privateKeyPem.copy(),
                null,
                publicInfo = choice.key.publicKeyLine,
            ).id
        }
    }

    private fun validate(form: EditorForm): Set<FieldError> {
        val config = form.config.withPort(form.port ?: 0)
        val errors = connectionService.validate(form.effectiveName, config).mapNotNull {
            when (it) {
                ConnectionService.ValidationError.NameRequired -> FieldError.NAME_REQUIRED
                ConnectionService.ValidationError.HostRequired -> FieldError.HOST_REQUIRED
                ConnectionService.ValidationError.HostInvalid -> FieldError.HOST_INVALID
                ConnectionService.ValidationError.PortInvalid -> FieldError.PORT_INVALID
                ConnectionService.ValidationError.UsernameRequired -> FieldError.USERNAME_REQUIRED
                ConnectionService.ValidationError.FileRequired -> FieldError.FILE_REQUIRED
                ConnectionService.ValidationError.EngineNotSupported -> FieldError.ENGINE_UNSUPPORTED
            }
        }.toMutableSet()
        if (form.kind == ConnectionKind.SSH && form.sshAuthType == SshAuthType.PUBLIC_KEY) {
            val ok = when (val c = form.credential) {
                is CredentialChoice.Saved, is CredentialChoice.GeneratedKeyChoice -> true
                is CredentialChoice.NewKey -> c.privateKey.isNotBlank()
                else -> false
            }
            if (!ok) errors += FieldError.KEY_REQUIRED
        }
        val db = form.config as? DatabaseConfig
        if (db != null && !db.engine.usesNetwork) {
            errors -= setOf(FieldError.HOST_REQUIRED, FieldError.PORT_INVALID, FieldError.HOST_INVALID)
        }
        return errors
    }

    private companion object {
        const val MILLIS = 1_000
        const val TAG = "ConnectionEditor"
        const val STOP_MS = 5_000L
        const val MAX_KEY_FILE_BYTES = 64 * 1024
        const val SQLITE_DIR = "sqlite"
    }
}

/** Reads at most [limit] bytes (InputStream.readNBytes needs API 33). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
