package com.nexcontrol.core.security

import com.nexcontrol.core.model.CredentialId
import java.nio.charset.StandardCharsets

/** Which piece of a credential: most have one, private keys also carry a passphrase. */
enum class SecretSlot(val key: String) { PRIMARY("primary"), PASSPHRASE("passphrase") }

data class SecretRef(val credentialId: CredentialId, val slot: SecretSlot = SecretSlot.PRIMARY) {
    val storageKey: String get() = "${credentialId.value}/${slot.key}"
}

/** Persistence for encrypted blobs only. Implementations never see plaintext. */
interface SecretStore {
    suspend fun put(key: String, blob: EncryptedBlob)
    suspend fun get(key: String): EncryptedBlob?
    suspend fun delete(key: String)
    suspend fun keys(): List<String>
}

/**
 * The only component that turns stored ciphertext into [Secret]s. Associated data binds each
 * ciphertext to its storage key, so swapping two rows in the database fails authentication instead of
 * silently returning the wrong password.
 */
class SecretVault(
    private val cipher: SecretCipher,
    private val store: SecretStore,
) {
    suspend fun put(ref: SecretRef, secret: Secret) {
        val plaintext = secret.toUtf8Bytes()
        try {
            store.put(ref.storageKey, cipher.encrypt(plaintext, aad(ref.storageKey)))
        } finally {
            plaintext.fill(0)
        }
    }

    suspend fun get(ref: SecretRef): Secret? {
        val blob = store.get(ref.storageKey) ?: return null
        val plaintext = cipher.decrypt(blob, aad(ref.storageKey))
        return try {
            Secret.fromUtf8(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    suspend fun contains(ref: SecretRef): Boolean = store.get(ref.storageKey) != null

    suspend fun delete(ref: SecretRef) = store.delete(ref.storageKey)

    suspend fun delete(credentialId: CredentialId) {
        SecretSlot.entries.forEach { store.delete(SecretRef(credentialId, it).storageKey) }
    }

    /** Decrypts everything for an encrypted backup. Callers must wipe the returned secrets. */
    suspend fun exportAll(): Map<String, Secret> =
        store.keys().mapNotNull { key ->
            val blob = store.get(key) ?: return@mapNotNull null
            val plaintext = cipher.decrypt(blob, aad(key))
            try {
                key to Secret.fromUtf8(plaintext)
            } finally {
                plaintext.fill(0)
            }
        }.toMap()

    suspend fun importRaw(storageKey: String, secret: Secret) {
        require(storageKey.matches(STORAGE_KEY_PATTERN)) { "Invalid secret key" }
        val plaintext = secret.toUtf8Bytes()
        try {
            store.put(storageKey, cipher.encrypt(plaintext, aad(storageKey)))
        } finally {
            plaintext.fill(0)
        }
    }

    private fun aad(storageKey: String) = (AAD_PREFIX + storageKey).toByteArray(StandardCharsets.UTF_8)

    private companion object {
        const val AAD_PREFIX = "nexcontrol:vault:v1:"
        val STORAGE_KEY_PATTERN = Regex("[A-Za-z0-9-]+/(primary|passphrase)")
    }
}

/** Non-persistent store for tests and previews. */
class InMemorySecretStore : SecretStore {
    private val blobs = linkedMapOf<String, EncryptedBlob>()
    override suspend fun put(key: String, blob: EncryptedBlob) { synchronized(blobs) { blobs[key] = blob } }
    override suspend fun get(key: String): EncryptedBlob? = synchronized(blobs) { blobs[key] }
    override suspend fun delete(key: String) { synchronized(blobs) { blobs.remove(key) } }
    override suspend fun keys(): List<String> = synchronized(blobs) { blobs.keys.toList() }

    /** Exposes raw ciphertext so tests can assert nothing is stored in plaintext. */
    fun rawCiphertexts(): List<ByteArray> = synchronized(blobs) { blobs.values.map { it.ciphertext } }
}
