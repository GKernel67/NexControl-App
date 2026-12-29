package com.nexcontrol.core.domain.backup

import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.CredentialRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.FolderRepository
import com.nexcontrol.core.domain.repository.KnownHostRepository
import com.nexcontrol.core.domain.repository.RoomRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.domain.repository.SnippetRepository
import com.nexcontrol.core.security.BackupCrypto
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.security.SecretVault
import kotlinx.coroutines.flow.first
import com.nexcontrol.core.model.ModelJson
import kotlinx.serialization.json.Json
import java.time.Clock
import javax.inject.Inject

data class BackupSummary(
    val connections: Int,
    val devices: Int,
    val routines: Int,
    val snippets: Int,
    val credentialsWithSecrets: Int,
)

/**
 * Encrypted configuration export/import. The entire document, including metadata such as hostnames,
 * is encrypted; there is no plaintext export path. Secrets are only included when explicitly requested.
 */
class BackupService @Inject constructor(
    private val connections: ConnectionRepository,
    private val folders: FolderRepository,
    private val credentials: CredentialRepository,
    private val knownHosts: KnownHostRepository,
    private val rooms: RoomRepository,
    private val devices: DeviceRepository,
    private val routines: RoutineRepository,
    private val snippets: SnippetRepository,
    private val vault: SecretVault,
    private val crypto: BackupCrypto,
    private val clock: Clock,
) {
    suspend fun export(passphrase: Secret, includeSecrets: Boolean, appVersion: String): ByteArray {
        val secrets = if (includeSecrets) vault.exportAll() else emptyMap()
        val document = BackupDocument(
            createdAtEpochMillis = clock.millis(),
            appVersion = appVersion,
            connections = connections.observeAll().first().map { it.toDto() },
            folders = folders.observeAll().first().map { it.toDto() },
            credentials = credentials.observeAll().first().map { it.toDto() },
            knownHosts = knownHosts.observeAll().first().map { it.toDto() },
            rooms = rooms.observeAll().first().map { it.toDto() },
            devices = devices.observeAll().first().map { it.toDto() },
            routines = routines.observeAll().first().map { it.toDto() },
            snippets = snippets.observeAll().first().map { it.toDto() },
            secrets = secrets.mapValues { it.value.reveal() },
        )
        secrets.values.forEach(Secret::wipe)
        val json = BackupJson.encodeToString(BackupDocument.serializer(), document).toByteArray()
        return try {
            crypto.encrypt(json, passphrase)
        } finally {
            json.fill(0)
        }
    }

    /** Decrypts and parses without importing, so the UI can show what the backup contains. */
    fun inspect(data: ByteArray, passphrase: Secret): BackupSummary = summarize(decode(data, passphrase))

    /**
     * Imports by id: items with the same id are replaced, everything else is added. Nothing local is
     * deleted, so importing can never silently lose data.
     */
    suspend fun import(data: ByteArray, passphrase: Secret): BackupSummary {
        val document = decode(data, passphrase)
        document.folders.forEach { folders.upsert(it.toModel()) }
        document.credentials.forEach { credentials.upsert(it.toModel()) }
        document.secrets.forEach { (key, value) ->
            val secret = Secret.of(value)
            try {
                vault.importRaw(key, secret)
            } finally {
                secret.wipe()
            }
        }
        document.connections.forEach { connections.upsert(it.toModel()) }
        document.knownHosts.forEach { knownHosts.save(it.toModel()) }
        document.rooms.forEach { rooms.upsert(it.toModel()) }
        document.devices.forEach { devices.upsert(it.toModel()) }
        document.snippets.forEach { snippets.upsert(it.toModel()) }
        document.routines.forEach { routines.upsert(it.toModel()) }
        return summarize(document)
    }

    private fun decode(data: ByteArray, passphrase: Secret): BackupDocument {
        val json = crypto.decrypt(data, passphrase)
        try {
            val document = BackupJson.decodeFromString(BackupDocument.serializer(), json.decodeToString())
            if (document.formatVersion > BackupDocument.CURRENT_VERSION) {
                throw BackupCrypto.InvalidBackupException("Backup was created by a newer NexControl version")
            }
            return document
        } catch (e: kotlinx.serialization.SerializationException) {
            throw BackupCrypto.InvalidBackupException("Backup content is not valid")
        } finally {
            json.fill(0)
        }
    }

    private fun summarize(d: BackupDocument) = BackupSummary(
        connections = d.connections.size,
        devices = d.devices.size,
        routines = d.routines.size,
        snippets = d.snippets.size,
        credentialsWithSecrets = d.secrets.keys.map { it.substringBefore('/') }.distinct().size,
    )
}

/** Lenient on input (forward compatibility), stable on output. */
val BackupJson: Json = ModelJson
