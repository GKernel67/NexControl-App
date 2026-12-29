package com.nexcontrol.core.data.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.EncryptedBlob
import com.nexcontrol.core.security.SecretCipher
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/** Where the vault key lives, shown on the Security settings screen. */
enum class KeyProtection { STRONGBOX, TRUSTED_ENVIRONMENT, SOFTWARE, UNKNOWN }

/**
 * AES-256-GCM with a non-exportable Android Keystore key. StrongBox is preferred, falling back to the
 * TEE. The key is intentionally *not* bound to user authentication: automations must be able to use
 * credentials while the device is locked. The app lock protects the UI; the Keystore protects the
 * data at rest (including from backups and other apps).
 */
class KeystoreSecretCipher(private val alias: String = DEFAULT_ALIAS) : SecretCipher {

    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }

    @Volatile
    private var cachedKey: SecretKey? = null

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): EncryptedBlob {
        val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(associatedData)
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedBlob(KEY_VERSION, cipher.iv, ciphertext)
    }

    override fun decrypt(blob: EncryptedBlob, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(AesGcmCipher.TAG_BITS, blob.iv))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(blob.ciphertext)
    }

    fun protection(): KeyProtection = runCatching {
        val key = key()
        val info = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java) as KeyInfo
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            when (info.securityLevel) {
                KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeyProtection.STRONGBOX
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeyProtection.TRUSTED_ENVIRONMENT
                KeyProperties.SECURITY_LEVEL_SOFTWARE -> KeyProtection.SOFTWARE
                else -> KeyProtection.UNKNOWN
            }
        } else {
            @Suppress("DEPRECATION")
            if (info.isInsideSecureHardware) KeyProtection.TRUSTED_ENVIRONMENT else KeyProtection.SOFTWARE
        }
    }.getOrDefault(KeyProtection.UNKNOWN)

    @Synchronized
    private fun key(): SecretKey {
        cachedKey?.let { return it }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        return (existing ?: generate()).also { cachedKey = it }
    }

    private fun generate(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generator.init(spec(strongBox = true))
                return generator.generateKey()
            } catch (e: StrongBoxUnavailableException) {
                NexLog.i(TAG) { "StrongBox unavailable, using TEE-backed key" }
            } catch (e: ProviderException) {
                NexLog.w(TAG, e) { "StrongBox key generation failed, using TEE-backed key" }
            }
        }
        generator.init(spec(strongBox = false))
        return generator.generateKey()
    }

    private fun spec(strongBox: Boolean): KeyGenParameterSpec =
        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AesGcmCipher.KEY_BITS)
            .setRandomizedEncryptionRequired(true)
            .apply { if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(true) }
            .build()

    companion object {
        const val DEFAULT_ALIAS = "nexcontrol.vault.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_VERSION = 1
        private const val TAG = "Keystore"
    }
}
