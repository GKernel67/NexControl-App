package com.nexcontrol.feature.rdp.session

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.NetworkProbe
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.protocol.rdp.RdpSessionOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the remote desktop sessions of the process. Sessions live here (not in a screen), so leaving the
 * screen or rotating the device keeps them running; [SessionRegistry] lets the keep-alive service and the
 * dashboard see them.
 */
@Singleton
class RdpSessionManager internal constructor(
    private val context: Context,
    private val connections: ConnectionRepository,
    private val connectionService: ConnectionService,
    private val credentials: CredentialService,
    private val knownHosts: KnownHostRepository,
    private val probe: NetworkProbe,
    private val registry: SessionRegistry,
    private val clock: Clock,
    private val engines: RdpEngineFactory,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        connections: ConnectionRepository,
        connectionService: ConnectionService,
        credentials: CredentialService,
        knownHosts: KnownHostRepository,
        probe: NetworkProbe,
        registry: SessionRegistry,
        clock: Clock,
    ) : this(context, connections, connectionService, credentials, knownHosts, probe, registry, clock, FreeRdpEngineFactory)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Null when remote desktop sessions can run on this device; otherwise a technical reason. */
    fun unavailableReason(): String? = engines.unavailableReason()

    private val _sessions = MutableStateFlow<List<RdpSession>>(emptyList())
    val sessions: StateFlow<List<RdpSession>> = _sessions.asStateFlow()

    /** A hardware H.264 decoder makes RDP GFX AVC420 cheap to decode (codec "Auto"). Sessions need Android 10+. */
    private val hardwareH264: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.isHardwareAccelerated && info.supportedTypes.any { it.equals(AVC, ignoreCase = true) }
            }
        }.getOrDefault(false).also { NexLog.i(TAG) { "Hardware H.264 decoder: $it" } }
    }

    /** Returns the running session for [connectionId], or starts a new one. */
    suspend fun open(connectionId: ConnectionId, widthPx: Int, heightPx: Int, lowBandwidth: Boolean = false): RdpSession {
        _sessions.value.firstOrNull { it.connection.id == connectionId && it.state.value.isActive }?.let { existing ->
            return existing
        }
        val connection = connections.get(connectionId) ?: throw NexException(ErrorKind.NOT_FOUND)
        val config = connection.config as? RdpConfig ?: throw NexException(ErrorKind.UNSUPPORTED)
        // Queries the codec list once (binder calls): not on the main thread.
        val hardwareDecoder = withContext(Dispatchers.IO) { hardwareH264 }
        connectionService.markConnected(connectionId)
        // A finished session for the same connection is replaced, not kept around.
        _sessions.value.filter { it.connection.id == connectionId }.forEach(::close)
        val session = RdpSession(
            id = SessionId.random(),
            connection = connection,
            config = config,
            options = RdpSessionOptions(hardwareH264 = hardwareDecoder, lowBandwidth = lowBandwidth),
            context = context,
            scope = scope,
            credentials = credentials,
            knownHosts = knownHosts,
            probe = probe,
            clock = clock,
            engines = engines,
            onStateChanged = { registry.upsert(it.info) },
            onInputModeChanged = ::rememberInputMode,
        )
        _sessions.update { it + session }
        registry.upsert(session.info)
        session.start(widthPx, heightPx)
        return session
    }

    /** Replaces [session] with a new one built from the current saved connection. */
    suspend fun reopen(session: RdpSession, lowBandwidth: Boolean = session.options.lowBandwidth): RdpSession {
        val viewState = session.viewState
        close(session)
        return open(session.connection.id, session.deviceWidthPx, session.deviceHeightPx, lowBandwidth).also { it.viewState = viewState }
    }

    fun find(id: SessionId): RdpSession? = _sessions.value.firstOrNull { it.id == id }

    fun close(session: RdpSession) {
        session.disconnect()
        _sessions.update { it - session }
        registry.remove(session.id)
    }

    /** The input mode is remembered per connection (RdpConfig.defaultInputMode). */
    private fun rememberInputMode(session: RdpSession, mode: RdpInputMode) {
        scope.launch {
            val current = connections.get(session.connection.id) ?: return@launch
            val config = current.config as? RdpConfig ?: return@launch
            if (config.defaultInputMode != mode) connections.upsert(current.copy(config = config.copy(defaultInputMode = mode)))
        }
    }

    private val SessionState.isActive: Boolean
        get() = this == SessionState.CONNECTING || this == SessionState.AUTHENTICATING ||
            this == SessionState.CONNECTED || this == SessionState.RECONNECTING

    private companion object {
        const val TAG = "RdpSessionManager"
        const val AVC = "video/avc"
    }
}
