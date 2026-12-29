package com.nexcontrol.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * What biometric unlock has to reproduce: a random secret, encrypted with a Keystore key that can only
 * be used right after a strong biometric authentication. Only the ciphertext and a digest of the secret
 * are stored, so a cipher returned by the biometric prompt proves the authentication only if it
 * decrypts [ciphertext] back to the secret ([matches]).
 */
class BiometricToken private constructor(
    val iv: ByteArray,
    val ciphertext: ByteArray,
    private val digest: ByteArray,
) {
    /** True when [plaintext] (decrypted by the authenticated cipher) is the stored secret. Constant time. */
    fun matches(plaintext: ByteArray): Boolean = MessageDigest.isEqual(sha256(plaintext), digest)

    fun encode(): String {
        val enc = Base64.getEncoder().withoutPadding()
        return listOf(VERSION, enc.encodeToString(iv), enc.encodeToString(ciphertext), enc.encodeToString(digest))
            .joinToString(SEPARATOR)
    }

    companion object {
        const val SECRET_BYTES = 32
        private const val VERSION = "v1"
        private const val SEPARATOR = ":"
        private const val PARTS = 4

        fun newSecret(random: SecureRandom = SecureRandom()): ByteArray = ByteArray(SECRET_BYTES).also(random::nextBytes)

        /** The token for [secret], which the authenticated cipher encrypted to [ciphertext] with [iv]. */
        fun create(secret: ByteArray, iv: ByteArray, ciphertext: ByteArray): BiometricToken =
            BiometricToken(iv.copyOf(), ciphertext.copyOf(), sha256(secret))

        /** Null for anything that is not a token written by [encode]. */
        fun decode(encoded: String): BiometricToken? {
            val parts = encoded.split(SEPARATOR)
            if (parts.size != PARTS || parts[0] != VERSION) return null
            val dec = Base64.getDecoder()
            return runCatching { BiometricToken(dec.decode(parts[1]), dec.decode(parts[2]), dec.decode(parts[3])) }
                .getOrNull()
                ?.takeIf { it.iv.isNotEmpty() && it.ciphertext.isNotEmpty() && it.digest.size == DIGEST_BYTES }
        }

        private const val DIGEST_BYTES = 32

        private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}
