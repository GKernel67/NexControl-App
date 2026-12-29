import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.BiometricToken
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BiometricTokenTest {
    private fun key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(AesGcmCipher.KEY_BITS) }.generateKey()

    /** Encrypts a new secret the way the Keystore-backed gate does after the enrolment prompt. */
    private fun enrol(key: SecretKey): BiometricToken {
        val secret = BiometricToken.newSecret()
        val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        return BiometricToken.create(secret, cipher.iv, cipher.doFinal(secret))
    }

    private fun decrypt(key: SecretKey, token: BiometricToken): ByteArray =
        Cipher.getInstance(AesGcmCipher.TRANSFORMATION)
            .apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmCipher.TAG_BITS, token.iv)) }
            .doFinal(token.ciphertext)

    @Test
    fun `the enrolled key decrypts the token to the stored secret`() {
        val key = key()
        val token = enrol(key)
        assertTrue(token.matches(decrypt(key, token)))
    }

    @Test
    fun `another key cannot unlock`() {
        val token = enrol(key())
        assertFailsWith<GeneralSecurityException> { decrypt(key(), token) }
    }

    @Test
    fun `a different secret does not match`() {
        val token = enrol(key())
        assertFalse(token.matches(BiometricToken.newSecret()))
        assertFalse(token.matches(ByteArray(0)))
    }

    @Test
    fun `the encoded form round-trips and never contains the secret`() {
        val key = key()
        val secret = BiometricToken.newSecret()
        val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        val token = BiometricToken.create(secret, cipher.iv, cipher.doFinal(secret))
        val decoded = assertNotNull(BiometricToken.decode(token.encode()))
        assertContentEquals(token.iv, decoded.iv)
        assertContentEquals(token.ciphertext, decoded.ciphertext)
        assertTrue(decoded.matches(decrypt(key, decoded)))
        val encodedSecret = java.util.Base64.getEncoder().withoutPadding().encodeToString(secret)
        assertFalse(token.encode().contains(encodedSecret))
    }

    @Test
    fun `garbage is not a token`() {
        listOf("", "v1", "v2:AA:AA:AA", "v1:!!:AA:AA", "v1:AA:AA:AA", "v1::AAAA:AAAA").forEach {
            assertNull(BiometricToken.decode(it), it)
        }
    }
}
