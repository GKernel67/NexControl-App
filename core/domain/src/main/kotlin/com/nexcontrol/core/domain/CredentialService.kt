package com.nexcontrol.core.domain

import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.CredentialRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.model.Credential
import com.nexcontrol.core.model.CredentialId
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.model.RoutineAction
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.security.SecretRef
import com.nexcontrol.core.security.SecretSlot
import com.nexcontrol.core.security.SecretVault
import kotlinx.coroutines.flow.first
import java.time.Clock
import javax.inject.Inject

/**
 * Creates, reads and deletes credentials. Metadata goes to [CredentialRepository]; secret material only
 * ever goes to the encrypted [SecretVault].
 */
class CredentialService @Inject constructor(
    private val credentials: CredentialRepository,
    private val vault: SecretVault,
    private val connections: ConnectionRepository,
    private val devices: DeviceRepository,
    private val routines: RoutineRepository,
    private val clock: Clock,
) {
    suspend fun create(
        kind: CredentialKind,
        label: String,
        secret: Secret,
        passphrase: Secret? = null,
        publicInfo: String = "",
    ): Credential {
        val credential = Credential(CredentialId.random(), kind, label.trim(), publicInfo, clock.instant())
        vault.put(SecretRef(credential.id, SecretSlot.PRIMARY), secret)
        if (passphrase != null && !passphrase.isEmpty) {
            vault.put(SecretRef(credential.id, SecretSlot.PASSPHRASE), passphrase)
        }
        credentials.upsert(credential)
        return credential
    }

    /** Replaces the secret of an existing credential (e.g. password rotation). */
    suspend fun updateSecret(id: CredentialId, secret: Secret, passphrase: Secret? = null) {
        vault.put(SecretRef(id, SecretSlot.PRIMARY), secret)
        val passphraseRef = SecretRef(id, SecretSlot.PASSPHRASE)
        if (passphrase == null || passphrase.isEmpty) vault.delete(passphraseRef) else vault.put(passphraseRef, passphrase)
    }

    suspend fun secret(id: CredentialId): Secret? = vault.get(SecretRef(id, SecretSlot.PRIMARY))

    suspend fun passphrase(id: CredentialId): Secret? = vault.get(SecretRef(id, SecretSlot.PASSPHRASE))

    suspend fun hasSecret(id: CredentialId): Boolean = vault.contains(SecretRef(id, SecretSlot.PRIMARY))

    /** Deletes the credential unless something still references it. Returns true when deleted. */
    suspend fun deleteIfUnused(id: CredentialId): Boolean {
        if (isReferenced(id)) return false
        vault.delete(id)
        credentials.delete(id)
        return true
    }

    suspend fun isReferenced(id: CredentialId): Boolean {
        if (connections.observeAll().first().any { id in it.config.credentialIds }) return true
        if (devices.observeAll().first().any { it.credentialId == id }) return true
        return routines.observeAll().first().any { routine ->
            routine.definition.actions.any { it is RoutineAction.HttpRequest && it.tokenCredentialId == id }
        }
    }
}
