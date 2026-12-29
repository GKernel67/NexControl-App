package com.nexcontrol.core.security

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Hashes the app-lock PIN with Argon2id (memory-hard, so offline brute force of a short PIN taken from
 * a device backup is expensive). The encoded form follows the PHC string format.
 */
class PinHasher(
    private val params: Params = Params.DEFAULT,
    private val random: SecureRandom = SecureRandom(),
) {
    data class Params(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {
        companion object {
            /** OWASP 2023 minimum recommendation for Argon2id. */
            val DEFAULT = Params(memoryKiB = 19_456, iterations = 2, parallelism = 1)
        }
    }

    fun hash(pin: Secret): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val hash = derive(pin, salt, params)
        val enc = Base64.getEncoder().withoutPadding()
        return "\$argon2id\$v=19\$m=${params.memoryKiB},t=${params.iterations},p=${params.parallelism}" +
            "\$${enc.encodeToString(salt)}\$${enc.encodeToString(hash)}"
    }

    fun verify(pin: Secret, encoded: String): Boolean {
        val parts = encoded.split('$')
        if (parts.size != PHC_PARTS || parts[1] != "argon2id") return false
        val p = parts[3].split(',').associate { it.substringBefore('=') to it.substringAfter('=').toIntOrNull() }
        val params = Params(p["m"] ?: return false, p["t"] ?: return false, p["p"] ?: return false)
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[4]) }.getOrNull() ?: return false
        val expected = runCatching { dec.decode(parts[5]) }.getOrNull() ?: return false
        val actual = derive(pin, salt, params)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derive(pin: Secret, salt: ByteArray, params: Params): ByteArray {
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
        val out = ByteArray(HASH_BYTES)
        val password = pin.toUtf8Bytes()
        try {
            generator.generateBytes(password, out)
        } finally {
            password.fill(0)
        }
        return out
    }

    companion object {
        const val SALT_BYTES = 16
        const val HASH_BYTES = 32
        private const val PHC_PARTS = 6
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 12
    }
}
