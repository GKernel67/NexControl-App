package com.nexcontrol.feature.connections.editor

import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionEnvironment
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.CredentialId
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.SshAuth
import com.nexcontrol.core.model.SshConfig
import com.nexcontrol.core.model.SslMode
import java.net.URLDecoder
import com.nexcontrol.core.model.WebConfig
import com.nexcontrol.protocol.ssh.GeneratedKey
import java.time.Instant

/**
 * How the connection's secret is provided. Existing secrets are only ever referenced ([Saved]); the
 * editor never decrypts them for display.
 */
sealed interface CredentialChoice {
    /** "Ask every time" (or no password at all, e.g. Redis without AUTH). */
    data object None : CredentialChoice
    data class Saved(val id: CredentialId) : CredentialChoice
    data class NewPassword(val password: String = "") : CredentialChoice
    data class NewKey(val privateKey: String = "", val passphrase: String = "") : CredentialChoice
    data class GeneratedKeyChoice(val key: GeneratedKey) : CredentialChoice
}

enum class SshAuthType { PASSWORD, PUBLIC_KEY, KEYBOARD_INTERACTIVE }

/** Everything the editor edits; numeric port kept as text so the field can be empty while typing. */
data class EditorForm(
    val id: ConnectionId,
    val isNew: Boolean,
    val name: String = "",
    val description: String = "",
    val folderId: FolderId? = null,
    val tagsText: String = "",
    val environment: ConnectionEnvironment = ConnectionEnvironment.NONE,
    val favorite: Boolean = false,
    val config: ConnectionConfig,
    val portText: String = config.port.takeIf { it > 0 }?.toString().orEmpty(),
    val sshAuthType: SshAuthType = SshAuthType.PASSWORD,
    val credential: CredentialChoice = CredentialChoice.None,
    val createdAt: Instant? = null,
    /** False until the user edits the name; until then it follows the host. */
    val nameTouched: Boolean = false,
) {
    val kind: ConnectionKind get() = config.kind
    val port: Int? get() = portText.toIntOrNull()

    /** The name to save: blank names fall back to the host. */
    val effectiveName: String get() = name.ifBlank { config.host }.trim()

    val username: String
        get() = when (val c = config) {
            is SshConfig -> c.username
            is RdpConfig -> c.username
            is DatabaseConfig -> c.username
            is IotHubConfig -> c.username
            is WebConfig -> c.username
        }

    fun tags(): Set<String> = tagsText.split(',').map(String::trim).filter(String::isNotEmpty).toSet()

    companion object {
        fun new(kind: ConnectionKind): EditorForm {
            val config: ConnectionConfig = when (kind) {
                ConnectionKind.SSH -> SshConfig(host = "", username = "")
                ConnectionKind.RDP -> RdpConfig(host = "")
                ConnectionKind.DATABASE -> DatabaseConfig(engine = DatabaseEngine.POSTGRESQL)
                // Home Assistant is the hub NexControl has a live adapter for; MQTT stays one tap away.
                ConnectionKind.IOT_HUB -> IotHubConfig(provider = IotHubType.HOME_ASSISTANT, host = "")
                ConnectionKind.WEB -> WebConfig()
            }
            // A Home Assistant hub cannot connect without its access token, so the token field is shown at once.
            val defaultCredential = if (kind == ConnectionKind.SSH || kind == ConnectionKind.RDP || kind == ConnectionKind.IOT_HUB) {
                CredentialChoice.NewPassword()
            } else {
                CredentialChoice.None
            }
            return EditorForm(id = ConnectionId.random(), isNew = true, config = config, credential = defaultCredential)
        }

        fun from(connection: Connection): EditorForm {
            val config = connection.config
            val (authType, credential) = when (config) {
                is SshConfig -> when (val auth = config.auth) {
                    is SshAuth.Password -> SshAuthType.PASSWORD to (auth.credentialId?.let(CredentialChoice::Saved) ?: CredentialChoice.None)
                    is SshAuth.PublicKey -> SshAuthType.PUBLIC_KEY to CredentialChoice.Saved(auth.keyCredentialId)
                    SshAuth.KeyboardInteractive -> SshAuthType.KEYBOARD_INTERACTIVE to CredentialChoice.None
                }
                else -> SshAuthType.PASSWORD to (config.credentialIds.firstOrNull()?.let(CredentialChoice::Saved) ?: CredentialChoice.None)
            }
            return EditorForm(
                id = connection.id,
                isNew = false,
                name = connection.name,
                description = connection.description,
                folderId = connection.folderId,
                tagsText = connection.tags.joinToString(", "),
                environment = connection.environment,
                favorite = connection.favorite,
                config = config,
                sshAuthType = authType,
                credential = credential,
                createdAt = connection.createdAt,
                nameTouched = true,
            )
        }
    }
}

/**
 * Host field input. While typing, the text is kept exactly as entered: rewriting it under an active IME
 * composition (Gboard commits several characters at once) lost characters and split half-typed hosts.
 * [split] is true for a paste into an empty field and when the user leaves the field; then
 * `user@host:port` is spread over username, host and port. The name follows the host until edited.
 */
fun EditorForm.withHostInput(input: String, split: Boolean): EditorForm {
    if (split && config is DatabaseConfig) parseDatabaseUri(input)?.let { return withDatabaseUri(it) }
    val parsed = if (split) parseEndpoint(input) else null
    val host = (parsed?.host ?: input).trim()
    var next = copy(config = config.withHost(host))
    if (parsed?.port != null) next = next.copy(portText = parsed.port.toString())
    val user = parsed?.username
    if (!user.isNullOrBlank() && kind != ConnectionKind.WEB) next = next.copy(config = next.config.withUsername(user))
    if (!next.nameTouched) next = next.copy(name = host)
    return next
}

/** A pasted connection URL, e.g. `postgresql://user:secret@host:5432/db?sslmode=require` (what Neon, Supabase … show). */
data class ParsedDatabaseUri(
    val engine: DatabaseEngine,
    val host: String,
    val port: Int?,
    val database: String,
    val username: String,
    val password: String?,
    val sslMode: SslMode?,
)

/**
 * Parses postgres(ql)://, mysql:// and mariadb:// URLs; null for anything else. User, password and database are
 * percent-decoded. `sslmode` (libpq) and `ssl-mode` / `sslMode` (MySQL) are understood; libpq's allow / prefer,
 * which may fall back to plain text, become `require` – NexControl never connects in clear text by surprise.
 */
fun parseDatabaseUri(input: String): ParsedDatabaseUri? {
    val text = input.trim()
    val scheme = text.substringBefore("://", "").lowercase()
    val engine = when (scheme) {
        "postgres", "postgresql" -> DatabaseEngine.POSTGRESQL
        "mysql" -> DatabaseEngine.MYSQL
        "mariadb" -> DatabaseEngine.MARIADB
        else -> return null
    }
    val rest = text.substringAfter("://")
    val at = rest.lastIndexOf('@')
    val userInfo = if (at >= 0) rest.substring(0, at) else ""
    val afterUser = if (at >= 0) rest.substring(at + 1) else rest
    val hostPort = afterUser.takeWhile { it != '/' && it != '?' }
    val path = afterUser.drop(hostPort.length).removePrefix("/").substringBefore('?')
    val query = afterUser.substringAfter('?', "")
    val (host, port) = if (hostPort.startsWith("[")) {
        hostPort.substringBefore(']').removePrefix("[") to hostPort.substringAfter("]:", "").toIntOrNull()
    } else {
        hostPort.substringBefore(':') to hostPort.substringAfter(':', "").toIntOrNull()
    }
    if (host.isBlank()) return null
    val params = query.split('&').filter { it.contains('=') }.associate { it.substringBefore('=').lowercase() to decode(it.substringAfter('=')) }
    val sslMode = when ((params["sslmode"] ?: params["ssl-mode"])?.lowercase()) {
        "disable", "disabled" -> SslMode.DISABLE
        "allow", "prefer", "preferred", "require", "required" -> SslMode.REQUIRE
        "verify-ca", "verify_ca" -> SslMode.VERIFY_CA
        "verify-full", "verify_identity" -> SslMode.VERIFY_FULL
        else -> null
    }
    return ParsedDatabaseUri(
        engine = engine,
        host = host,
        port = port,
        database = decode(path),
        username = decode(userInfo.substringBefore(':')),
        password = userInfo.substringAfter(':', "").takeIf { userInfo.contains(':') }?.let(::decode),
        sslMode = sslMode,
    )
}

private fun decode(value: String): String = runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)

private fun EditorForm.withDatabaseUri(uri: ParsedDatabaseUri): EditorForm {
    val current = config as DatabaseConfig
    val next = current.copy(
        engine = uri.engine,
        host = uri.host,
        database = uri.database,
        username = uri.username,
        sslMode = uri.sslMode ?: current.sslMode,
    )
    return copy(
        config = next,
        portText = (uri.port ?: uri.engine.defaultPort).toString(),
        credential = uri.password?.let { CredentialChoice.NewPassword(password = it) } ?: credential,
        name = if (nameTouched) name else uri.host,
    )
}

/** Result of splitting a pasted `user@host:port` string. */
data class ParsedEndpoint(val username: String?, val host: String, val port: Int?)

/**
 * Splits `user@host`, `host:port` or `user@host:port` (and `[ipv6]:port`). Returns null for plain hosts
 * and bare IPv6 addresses so normal typing is never rewritten.
 */
fun parseEndpoint(input: String): ParsedEndpoint? {
    val text = input.trim()
    if (text.isEmpty() || text.any(Char::isWhitespace)) return null
    val at = text.lastIndexOf('@')
    val user = if (at > 0) text.substring(0, at) else null
    val rest = if (at > 0) text.substring(at + 1) else text
    if (rest.isEmpty()) return null
    var host = rest
    var port: Int? = null
    if (rest.startsWith("[")) {
        val close = rest.indexOf(']')
        if (close < 0) return null
        host = rest.substring(0, close + 1)
        val tail = rest.substring(close + 1)
        if (tail.startsWith(":")) port = tail.drop(1).toIntOrNull() ?: return null else if (tail.isNotEmpty()) return null
    } else if (rest.count { it == ':' } == 1) {
        host = rest.substringBefore(':')
        port = rest.substringAfter(':').toIntOrNull() ?: return null
        if (host.isEmpty()) return null
    }
    if (user == null && port == null) return null
    return ParsedEndpoint(user, host, port)
}

fun ConnectionConfig.withHost(host: String): ConnectionConfig = when (this) {
    is SshConfig -> copy(host = host)
    is RdpConfig -> copy(host = host)
    is DatabaseConfig -> copy(host = host)
    is IotHubConfig -> copy(host = host)
    is WebConfig -> this
}

fun ConnectionConfig.withPort(port: Int): ConnectionConfig = when (this) {
    is SshConfig -> copy(port = port)
    is RdpConfig -> copy(port = port)
    is DatabaseConfig -> copy(port = port)
    is IotHubConfig -> copy(port = port)
    is WebConfig -> this
}

fun ConnectionConfig.withUsername(username: String): ConnectionConfig = when (this) {
    is SshConfig -> copy(username = username)
    is RdpConfig -> copy(username = username)
    is DatabaseConfig -> copy(username = username)
    is IotHubConfig -> copy(username = username)
    is WebConfig -> copy(username = username)
}

/** Applies the resolved credential (and SSH auth method) to the config. */
fun ConnectionConfig.withCredential(authType: SshAuthType, credentialId: CredentialId?): ConnectionConfig = when (this) {
    is SshConfig -> copy(
        auth = when (authType) {
            SshAuthType.PASSWORD -> SshAuth.Password(credentialId)
            SshAuthType.PUBLIC_KEY -> SshAuth.PublicKey(checkNotNull(credentialId) { "Key credential required" })
            SshAuthType.KEYBOARD_INTERACTIVE -> SshAuth.KeyboardInteractive
        },
    )
    is RdpConfig -> copy(credentialId = credentialId)
    is DatabaseConfig -> copy(credentialId = credentialId)
    is IotHubConfig -> copy(credentialId = credentialId)
    is WebConfig -> copy(credentialId = credentialId)
}
