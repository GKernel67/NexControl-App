package com.nexcontrol.core.security

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * NexControl encrypted backup container ("NXBK", documented in SECURITY.md):
 *
 * ```
 * offset size  field
 * 0      4     magic "NXBK"
 * 4      1     format version (1)
 * 5      1     KDF id (1 = Argon2id v1.3)
 * 6      4     memory KiB (big endian)
 * 10     4     iterations
 * 14     1     parallelism
 * 15     1     salt length S, then S bytes salt
 * ..     1     nonce length N, then N bytes nonce
 * ..     rest  AES-256-GCM ciphertext || 128-bit tag
 * ```
 * Every header byte is authenticated as GCM associated data, so tampering with KDF parameters is
 * detected. A wrong passphrase and a corrupted file are indistinguishable by design.
 */
class BackupCrypto(
    private val kdf: KdfParams = KdfParams.DEFAULT,
    private val random: SecureRandom = SecureRandom(),
) {
    data class KdfParams(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {
        companion object {
            val DEFAULT = KdfParams(memoryKiB = 65_536, iterations = 3, parallelism = 1)
            internal val MAX_MEMORY_KIB = 1_048_576
            internal val MAX_ITERATIONS = 64
        }
    }

    class InvalidBackupException(message: String) : Exception(message)

    fun encrypt(plaintext: ByteArray, passphrase: Secret): ByteArray {
        require(passphrase.useChars { it.size } >= MIN_PASSPHRASE_LENGTH) { "Passphrase too short" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).apply {
                write(MAGIC)
                writeByte(VERSION)
                writeByte(KDF_ARGON2ID)
                writeInt(kdf.memoryKiB)
                writeInt(kdf.iterations)
                writeByte(kdf.parallelism)
                writeByte(salt.size)
                write(salt)
                writeByte(nonce.size)
                write(nonce)
            }
        }.toByteArray()
        val key = deriveKey(passphrase, salt, kdf)
        try {
            val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(AesGcmCipher.TAG_BITS, nonce))
            cipher.updateAAD(header)
            return header + cipher.doFinal(plaintext)
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(data: ByteArray, passphrase: Secret): ByteArray {
        val input = DataInputStream(data.inputStream())
        val headerLength: Int
        val params: KdfParams
        val salt: ByteArray
        val nonce: ByteArray
        try {
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            if (!magic.contentEquals(MAGIC)) throw InvalidBackupException("Not a NexControl backup")
            val version = input.readUnsignedByte()
            if (version != VERSION) throw InvalidBackupException("Unsupported backup version $version")
            if (input.readUnsignedByte() != KDF_ARGON2ID) throw InvalidBackupException("Unsupported key derivation")
            params = KdfParams(input.readInt(), input.readInt(), input.readUnsignedByte())
            if (params.memoryKiB !in 8..KdfParams.MAX_MEMORY_KIB || params.iterations !in 1..KdfParams.MAX_ITERATIONS ||
                params.parallelism !in 1..16
            ) {
                throw InvalidBackupException("Backup uses unsupported key derivation parameters")
            }
            salt = ByteArray(input.readUnsignedByte()).also(input::readFully)
            nonce = ByteArray(input.readUnsignedByte()).also(input::readFully)
            headerLength = data.size - input.available()
        } catch (e: java.io.EOFException) {
            throw InvalidBackupException("Backup file is truncated")
        }
        val header = data.copyOfRange(0, headerLength)
        val ciphertext = data.copyOfRange(headerLength, data.size)
        val key = deriveKey(passphrase, salt, params)
        try {
            val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(AesGcmCipher.TAG_BITS, nonce))
            cipher.updateAAD(header)
            return cipher.doFinal(ciphertext)
        } catch (e: GeneralSecurityException) {
            throw InvalidBackupException("Wrong passphrase or damaged backup")
        } finally {
            key.fill(0)
        }
    }

    private fun deriveKey(passphrase: Secret, salt: ByteArray, params: KdfParams): ByteArray {
        val generator = Argon2BytesGenerator()
        generator.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt)
                .withMemoryAsKB(params.memoryKiB)
                .withIterations(params.iterations)
                .withParallelism(params.parallelism)
                .build(),
        )
        val key = ByteArray(KEY_BYTES)
        val password = passphrase.toUtf8Bytes()
        try {
            generator.generateBytes(password, key)
        } finally {
            password.fill(0)
        }
        return key
    }

    companion object {
        val MAGIC = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
        const val VERSION = 1
        const val KDF_ARGON2ID = 1
        const val SALT_BYTES = 16
        const val NONCE_BYTES = 12
        const val KEY_BYTES = 32
        const val MIN_PASSPHRASE_LENGTH = 10
    }
}
