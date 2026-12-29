package com.nexcontrol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Database engines. [support] is the single source of truth for what NexControl can actually talk to;
 * the UI shows unsupported engines as "planned" and refuses to connect.
 */
enum class DatabaseEngine(
    val displayName: String,
    val defaultPort: Int,
    val support: EngineSupport,
    val usesNetwork: Boolean = true,
) {
    POSTGRESQL("PostgreSQL", 5432, EngineSupport.SUPPORTED),
    MYSQL("MySQL", 3306, EngineSupport.SUPPORTED),
    MARIADB("MariaDB", 3306, EngineSupport.SUPPORTED),
    SQLITE("SQLite", 0, EngineSupport.SUPPORTED, usesNetwork = false),
    REDIS("Redis", 6379, EngineSupport.PLANNED),
    SQL_SERVER("Microsoft SQL Server", 1433, EngineSupport.PLANNED),
    ORACLE("Oracle Database", 1521, EngineSupport.PLANNED),
    MONGODB("MongoDB", 27017, EngineSupport.PLANNED),
}

enum class EngineSupport { SUPPORTED, PLANNED }

/** Mirrors libpq's sslmode semantics so DBAs see familiar choices. */
enum class SslMode {
    DISABLE,

    /** Encrypt, but do not verify the server certificate. Shown with an explicit warning. */
    REQUIRE,
    VERIFY_CA,
    VERIFY_FULL,
}

@Serializable
@SerialName("database")
data class DatabaseConfig(
    val engine: DatabaseEngine,
    override val host: String = "",
    override val port: Int = engine.defaultPort,
    val database: String = "",
    val username: String = "",
    /** Null: no password, or ask every time. */
    val credentialId: CredentialId? = null,
    val sslMode: SslMode = SslMode.VERIFY_FULL,
    /** Optional PEM CA bundle for private PKIs (not secret, stored with the config). */
    val caCertificatePem: String? = null,
    val connectTimeoutSeconds: Int = DEFAULT_CONNECT_TIMEOUT_SECONDS,
    val queryTimeoutSeconds: Int = DEFAULT_QUERY_TIMEOUT_SECONDS,
    /** For SQLite: a content:// URI or app-private path to the database file. */
    val filePath: String = "",
    /** Open the session read-only where the engine supports it. */
    val readOnly: Boolean = false,
    /** Require confirmation for destructive statements (on by default). */
    val safeMode: Boolean = true,
    /** Redis logical database index. */
    val redisDatabaseIndex: Int = 0,
) : ConnectionConfig {
    override val kind get() = ConnectionKind.DATABASE
    override val endpointSummary: String
        get() = when {
            !engine.usesNetwork -> filePath.substringAfterLast('/').ifBlank { engine.displayName }
            database.isNotBlank() -> formatEndpoint(username, host, port, engine.defaultPort) + "/" + database
            else -> formatEndpoint(username, host, port, engine.defaultPort)
        }
    override val credentialIds get() = setOfNotNull(credentialId)

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 15
        const val DEFAULT_QUERY_TIMEOUT_SECONDS = 60
    }
}
