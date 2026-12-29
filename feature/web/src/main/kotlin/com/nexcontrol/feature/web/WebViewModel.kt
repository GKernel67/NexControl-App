package com.nexcontrol.feature.web

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.KnownHost
import com.nexcontrol.core.model.KnownHostKind
import com.nexcontrol.core.model.WebConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

sealed interface WebUiState {
    data object Loading : WebUiState
    data object NotFound : WebUiState
    data object CleartextBlocked : WebUiState
    data class Ready(val name: String, val config: WebConfig, val password: String?) : WebUiState
}

@HiltViewModel
class WebViewModel @Inject constructor(
    private val connections: ConnectionRepository,
    private val credentials: CredentialService,
    private val knownHosts: KnownHostRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<WebUiState>(WebUiState.Loading)
    val state: StateFlow<WebUiState> = _state.asStateFlow()
    private var loaded: ConnectionId? = null

    fun load(id: ConnectionId) {
        if (loaded == id) return
        loaded = id
        viewModelScope.launch {
            val connection = connections.get(id)
            val config = connection?.config?.let(::asWebConfig)
            _state.value = when {
                connection == null || config == null || !config.isValid -> WebUiState.NotFound
                !config.cleartextAllowed -> WebUiState.CleartextBlocked
                else -> {
                    val password = config.credentialId?.let { credentials.secret(it)?.reveal() }
                    connections.markConnected(id, Instant.now())
                    WebUiState.Ready(connection.name, config, password)
                }
            }
        }
    }

    /**
     * A web page, or a Home Assistant hub's own dashboard at the hub's address (same host, port and TLS, so the
     * same pinned certificate and cleartext rules apply). Home Assistant asks for its own login in the page.
     */
    private fun asWebConfig(config: ConnectionConfig): WebConfig? = when (config) {
        is WebConfig -> config
        is IotHubConfig -> if (config.provider == IotHubType.HOME_ASSISTANT) {
            WebConfig(
                url = "${if (config.useTls) "https" else "http"}://${HostAddress.format(config.host, config.port)}/",
                allowInsecureRemote = config.allowInsecureRemote,
            )
        } else {
            null
        }
        else -> null
    }

    /** The pinned certificate fingerprint for [host]:[port], if the user trusted one before. */
    suspend fun pinnedFingerprint(host: String, port: Int): String? =
        knownHosts.find(host, port, KnownHostKind.WEB_TLS)?.fingerprint

    /** Pins (or replaces the pin for) the certificate the user just approved. */
    suspend fun pin(host: String, port: Int, fingerprint: String) {
        knownHosts.save(KnownHost(host, port, KnownHostKind.WEB_TLS, "x509", fingerprint, Instant.now()))
    }
}
