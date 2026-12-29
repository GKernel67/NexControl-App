package com.nexcontrol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

enum class ConnectionKind { SSH, RDP, DATABASE, IOT_HUB, WEB }

/** Deployment environment. Drives visual warnings (e.g. a red banner in production SQL workspaces). */
enum class ConnectionEnvironment { NONE, DEVELOPMENT, TESTING, STAGING, PRODUCTION }

/**
 * A saved endpoint the user can connect to. Common, searchable metadata lives here; protocol specific
 * settings live in [config]. Secrets are never part of this object: [config] only holds
 * [CredentialId] references that resolve through the encrypted vault.
 */
data class Connection(
    val id: ConnectionId,
    val name: String,
    val description: String = "",
    val folderId: FolderId? = null,
    val tags: Set<String> = emptySet(),
    val favorite: Boolean = false,
    val environment: ConnectionEnvironment = ConnectionEnvironment.NONE,
    val config: ConnectionConfig,
    val createdAt: Instant,
    val updatedAt: Instant,
    val lastConnectedAt: Instant? = null,
) {
    val kind: ConnectionKind get() = config.kind

    /** Short technical summary shown under the name, e.g. `SSH • admin@10.0.0.4:22`. */
    val endpointSummary: String get() = config.endpointSummary
}

@Serializable
sealed interface ConnectionConfig {
    val kind: ConnectionKind
    val host: String
    val port: Int
    val endpointSummary: String

    /** Credentials referenced by this config; used to cascade-delete vault entries. */
    val credentialIds: Set<CredentialId>
}

@Serializable
@SerialName("ssh")
data class SshConfig(
    override val host: String,
    override val port: Int = DEFAULT_PORT,
    val username: String,
    val auth: SshAuth = SshAuth.Password(null),
    val keepAliveSeconds: Int = DEFAULT_KEEPALIVE_SECONDS,
    val connectTimeoutSeconds: Int = DEFAULT_CONNECT_TIMEOUT_SECONDS,
    val compression: Boolean = false,
    val startupCommand: String = "",
    val terminal: TerminalPreferences = TerminalPreferences(),
) : ConnectionConfig {
    override val kind get() = ConnectionKind.SSH
    override val endpointSummary get() = formatEndpoint(username, host, port, DEFAULT_PORT)
    override val credentialIds: Set<CredentialId>
        get() = setOfNotNull(
            when (auth) {
                is SshAuth.Password -> auth.credentialId
                is SshAuth.PublicKey -> auth.keyCredentialId
                is SshAuth.KeyboardInteractive -> null
            },
        )

    companion object {
        const val DEFAULT_PORT = 22
        const val DEFAULT_KEEPALIVE_SECONDS = 30
        const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 15
    }
}

@Serializable
sealed interface SshAuth {
    /** [credentialId] null means "ask every time". */
    @Serializable
    @SerialName("password")
    data class Password(val credentialId: CredentialId?) : SshAuth

    /** Private key (and optional passphrase) are both stored inside the key credential. */
    @Serializable
    @SerialName("publickey")
    data class PublicKey(val keyCredentialId: CredentialId) : SshAuth

    @Serializable
    @SerialName("keyboard-interactive")
    data object KeyboardInteractive : SshAuth
}

@Serializable
data class TerminalPreferences(
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val colorScheme: String = TerminalColorSchemeIds.NEX_DARK,
    val scrollbackLines: Int = DEFAULT_SCROLLBACK,
    val terminalType: String = "xterm-256color",
    val suggestionsEnabled: Boolean = true,
    val backspaceSendsDelete: Boolean = true,
) {
    companion object {
        const val DEFAULT_FONT_SIZE_SP = 13
        const val MIN_FONT_SIZE_SP = 8
        const val MAX_FONT_SIZE_SP = 32
        const val DEFAULT_SCROLLBACK = 5_000
        const val MAX_SCROLLBACK = 50_000
    }
}

object TerminalColorSchemeIds {
    const val NEX_DARK = "nex-dark"
    const val NEX_LIGHT = "nex-light"
    const val SOLARIZED_DARK = "solarized-dark"
    const val HIGH_CONTRAST = "high-contrast"
    const val AMBER = "amber"
    val all = listOf(NEX_DARK, NEX_LIGHT, SOLARIZED_DARK, HIGH_CONTRAST, AMBER)
}

internal fun formatEndpoint(user: String?, host: String, port: Int, defaultPort: Int): String = buildString {
    if (!user.isNullOrBlank()) append(user).append('@')
    append(if (host.contains(':') && !host.startsWith('[')) "[$host]" else host)
    if (port != defaultPort) append(':').append(port)
}
