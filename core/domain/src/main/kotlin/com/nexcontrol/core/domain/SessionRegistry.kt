package com.nexcontrol.core.domain

import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide view of live sessions across all protocols. Protocol session managers publish here; the
 * dashboard, notifications and the keep-alive service observe it.
 */
@Singleton
class SessionRegistry @Inject constructor() {
    private val _sessions = MutableStateFlow<List<SessionInfo>>(emptyList())
    val sessions: StateFlow<List<SessionInfo>> = _sessions.asStateFlow()

    fun upsert(info: SessionInfo) = _sessions.update { list ->
        val index = list.indexOfFirst { it.id == info.id }
        if (index == -1) list + info else list.toMutableList().also { it[index] = info }
    }

    fun remove(id: SessionId) = _sessions.update { list -> list.filterNot { it.id == id } }

    fun activeCount(kind: ConnectionKind): Int =
        _sessions.value.count { it.kind == kind && it.state.isLive }
}

val SessionState.isLive: Boolean
    get() = this == SessionState.CONNECTED || this == SessionState.CONNECTING ||
        this == SessionState.AUTHENTICATING || this == SessionState.RECONNECTING
