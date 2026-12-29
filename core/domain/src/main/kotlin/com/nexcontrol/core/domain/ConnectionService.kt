package com.nexcontrol.core.domain

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.HostAddress
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.EngineSupport
import java.time.Clock
import javax.inject.Inject

/** Validation and lifecycle rules for saved connections shared by every connection editor. */
class ConnectionService @Inject constructor(
    private val connections: ConnectionRepository,
    private val credentialService: CredentialService,
    private val clock: Clock,
) {
    sealed interface ValidationError {
        data object NameRequired : ValidationError
        data object HostRequired : ValidationError
        data object HostInvalid : ValidationError
        data object PortInvalid : ValidationError
        data object UsernameRequired : ValidationError
        data object FileRequired : ValidationError
        data object EngineNotSupported : ValidationError
    }

    fun validate(name: String, config: ConnectionConfig): List<ValidationError> = buildList {
        if (name.isBlank()) add(ValidationError.NameRequired)
        if (config is com.nexcontrol.core.model.WebConfig) {
            if (config.url.isBlank() || config.url.trim() in setOf("http://", "https://")) {
                add(ValidationError.HostRequired)
            } else if (!config.isValid) {
                add(ValidationError.HostInvalid)
            }
            return@buildList
        }
        val needsNetwork = (config as? DatabaseConfig)?.engine?.usesNetwork ?: true
        if (config is DatabaseConfig && config.engine.support != EngineSupport.SUPPORTED) {
            add(ValidationError.EngineNotSupported)
        }
        if (needsNetwork) {
            when (HostAddress.validateHost(config.host)) {
                HostAddress.Validation.Empty -> add(ValidationError.HostRequired)
                HostAddress.Validation.Valid -> Unit
                else -> add(ValidationError.HostInvalid)
            }
            if (!HostAddress.isValidPort(config.port)) add(ValidationError.PortInvalid)
        } else if (config is DatabaseConfig && config.filePath.isBlank()) {
            add(ValidationError.FileRequired)
        }
        if (config is com.nexcontrol.core.model.SshConfig && config.username.isBlank()) {
            add(ValidationError.UsernameRequired)
        }
    }

    /** Saves after validation; trims user input and stamps timestamps. */
    suspend fun save(connection: Connection): Connection {
        val errors = validate(connection.name, connection.config)
        if (errors.isNotEmpty()) throw NexException(ErrorKind.INVALID_INPUT, errors.joinToString())
        val now = clock.instant()
        val existing = connections.get(connection.id)
        val saved = connection.copy(
            name = connection.name.trim(),
            description = connection.description.trim(),
            tags = connection.tags.map(String::trim).filter(String::isNotEmpty).toSet(),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            lastConnectedAt = existing?.lastConnectedAt ?: connection.lastConnectedAt,
        )
        connections.upsert(saved)
        // Credentials the edit no longer references are removed from the vault if nothing else uses them.
        existing?.config?.credentialIds?.minus(saved.config.credentialIds)?.forEach {
            credentialService.deleteIfUnused(it)
        }
        return saved
    }

    /** Copy with a fresh id; credentials are shared by reference, not duplicated. */
    suspend fun duplicate(id: ConnectionId, copySuffix: String): Connection? {
        val source = connections.get(id) ?: return null
        val now = clock.instant()
        val copy = source.copy(
            id = ConnectionId.random(),
            name = "${source.name} $copySuffix",
            favorite = false,
            createdAt = now,
            updatedAt = now,
            lastConnectedAt = null,
        )
        connections.upsert(copy)
        return copy
    }

    /** Deletes the connection and any credentials that become orphaned. */
    suspend fun delete(id: ConnectionId) {
        val existing = connections.get(id) ?: return
        connections.delete(id)
        existing.config.credentialIds.forEach { credentialService.deleteIfUnused(it) }
    }

    suspend fun markConnected(id: ConnectionId) = connections.markConnected(id, clock.instant())
}
