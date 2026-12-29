package com.nexcontrol.core.model

import java.time.Instant

enum class SessionState { CONNECTING, AUTHENTICATING, CONNECTED, RECONNECTING, DISCONNECTED, FAILED }

/** A live (in-memory) session with a remote endpoint. Sessions are never persisted. */
data class SessionInfo(
    val id: SessionId,
    val connectionId: ConnectionId?,
    val kind: ConnectionKind,
    val title: String,
    val state: SessionState,
    val startedAt: Instant,
    val latencyMillis: Long? = null,
    val errorMessage: String? = null,
)
