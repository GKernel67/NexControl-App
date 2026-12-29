package com.nexcontrol.core.model

import java.time.Instant

/** Nested folders for organising connections (e.g. Servers / Production). */
data class Folder(
    val id: FolderId,
    val name: String,
    val parentId: FolderId? = null,
    val sortOrder: Int = 0,
)

/** A trusted host key (SSH) or pinned TLS certificate (RDP) — trust on first use, warn on change. */
data class KnownHost(
    val host: String,
    val port: Int,
    val kind: KnownHostKind,
    val keyType: String,
    /** OpenSSH-style `SHA256:<base64>` fingerprint. */
    val fingerprint: String,
    val addedAt: Instant,
)

enum class KnownHostKind { SSH, RDP_TLS, WEB_TLS }

/** A reusable command, available in terminals and as an automation action. */
data class Snippet(
    val id: SnippetId,
    val name: String,
    val command: String,
    val description: String = "",
)

data class QueryHistoryEntry(
    val id: Long = 0,
    val connectionId: ConnectionId,
    val sql: String,
    val executedAt: Instant,
    val durationMillis: Long,
    val rowCount: Long?,
    val success: Boolean,
)
