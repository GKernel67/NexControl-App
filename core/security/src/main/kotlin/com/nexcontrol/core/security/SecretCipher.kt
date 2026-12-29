package com.nexcontrol.core.security

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ciphertext plus what is needed to decrypt it. [keyVersion] allows future key rotation. */
class EncryptedBlob(val keyVersion: Int, val iv: ByteArray, val ciphertext: ByteArray)

/**
 * Authenticated encryption for at-rest secrets. On Android the implementation keeps the key inside the
 * Keystore (hardware-backed where available) so it never enters app memory.
 */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): EncryptedBlob
    fun decrypt(blob: EncryptedBlob, associatedData: ByteArray): ByteArray
}

/** AES-256-GCM with a caller-provided key; used for tests and passphrase-derived keys. */
class AesGcmCipher(
    private val key: SecretKey,
    private val keyVersion: Int = 1,
    private val random: SecureRandom = SecureRandom(),
) : SecretCipher {

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): EncryptedBlob {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(associatedData)
        return EncryptedBlob(keyVersion, iv, cipher.doFinal(plaintext))
    }

    override fun decrypt(blob: EncryptedBlob, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, blob.iv))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(blob.ciphertext)
    }

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEY_BITS = 256
    }
}
