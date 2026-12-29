import com.nexcontrol.core.model.CredentialId
import com.nexcontrol.core.model.LockTimeout
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.AppLockController
import com.nexcontrol.core.security.BackupCrypto
import com.nexcontrol.core.security.EncryptedBlob
import com.nexcontrol.core.security.InMemorySecretStore
import com.nexcontrol.core.security.PinAttemptState
import com.nexcontrol.core.security.PinHasher
import com.nexcontrol.core.security.Secret
import com.nexcontrol.core.security.SecretRef
import com.nexcontrol.core.security.SecretSlot
import com.nexcontrol.core.security.SecretVault
import kotlinx.coroutines.test.runTest
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecretTest {
    @Test
    fun `secret never prints its value`() {
        val secret = Secret.of("p@ssw0rd")
        assertFalse(secret.toString().contains("p@ssw0rd"))
        assertFalse("$secret".contains("p@ssw0rd"))
        assertEquals("p@ssw0rd", secret.reveal())
    }

    @Test
    fun `wiped secret cannot be read`() {
        val secret = Secret.of("x")
        secret.wipe()
        assertFailsWith<IllegalStateException> { secret.reveal() }
    }

    @Test
    fun `utf8 roundtrip`() {
        assertEquals("pässwörd🔑", Secret.fromUtf8(Secret.of("pässwörd🔑").toUtf8Bytes()).reveal())
    }
}

class SecretVaultTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(AesGcmCipher.KEY_BITS) }.generateKey()
    private val store = InMemorySecretStore()
    private val vault = SecretVault(AesGcmCipher(key), store)
    private val id = CredentialId("cred-1")

    @Test
    fun `stores ciphertext only`() = runTest {
        val password = "correct horse battery staple"
        vault.put(SecretRef(id), Secret.of(password))
        val raw = store.rawCiphertexts().single()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("horse"))
        assertEquals(password, vault.get(SecretRef(id))?.reveal())
    }

    @Test
    fun `ciphertext is bound to its slot`() = runTest {
        vault.put(SecretRef(id, SecretSlot.PRIMARY), Secret.of("key"))
        val blob = store.get(SecretRef(id).storageKey)!!
        // Simulate an attacker copying a ciphertext into another row.
        store.put(SecretRef(CredentialId("other")).storageKey, blob)
        assertFailsWith<GeneralSecurityException> { vault.get(SecretRef(CredentialId("other"))) }
    }

    @Test
    fun `tampered ciphertext fails authentication`() = runTest {
        vault.put(SecretRef(id), Secret.of("value"))
        val blob = store.get(SecretRef(id).storageKey)!!
        val tampered = blob.ciphertext.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        store.put(SecretRef(id).storageKey, EncryptedBlob(blob.keyVersion, blob.iv, tampered))
        assertFailsWith<GeneralSecurityException> { vault.get(SecretRef(id)) }
    }

    @Test
    fun `delete removes every slot`() = runTest {
        vault.put(SecretRef(id, SecretSlot.PRIMARY), Secret.of("k"))
        vault.put(SecretRef(id, SecretSlot.PASSPHRASE), Secret.of("p"))
        vault.delete(id)
        assertNull(vault.get(SecretRef(id)))
        assertNull(vault.get(SecretRef(id, SecretSlot.PASSPHRASE)))
    }

    @Test
    fun `identical secrets produce different ciphertexts`() = runTest {
        vault.put(SecretRef(CredentialId("a")), Secret.of("same"))
        vault.put(SecretRef(CredentialId("b")), Secret.of("same"))
        val (x, y) = store.rawCiphertexts()
        assertFalse(x.contentEquals(y))
    }
}

class PinHasherTest {
    private val hasher = PinHasher(PinHasher.Params(memoryKiB = 1024, iterations = 1, parallelism = 1))

    @Test
    fun `verifies correct pin only`() {
        val encoded = hasher.hash(Secret.of("482913"))
        assertTrue(encoded.startsWith("\$argon2id\$v=19\$m=1024,t=1,p=1\$"))
        assertTrue(hasher.verify(Secret.of("482913"), encoded))
        assertFalse(hasher.verify(Secret.of("482914"), encoded))
        assertFalse(hasher.verify(Secret.of("482913"), "garbage"))
    }

    @Test
    fun `salts are random`() {
        assertFalse(hasher.hash(Secret.of("1234")) == hasher.hash(Secret.of("1234")))
    }
}

class AppLockTest {
    @Test
    fun `locks after timeout elapses in background`() {
        val lock = AppLockController(initiallyLocked = false)
        lock.onBackgrounded(0, enabled = true, LockTimeout.AFTER_1_MINUTE)
        assertFalse(lock.onForegrounded(59_000, enabled = true, LockTimeout.AFTER_1_MINUTE))
        lock.onBackgrounded(100_000, enabled = true, LockTimeout.AFTER_1_MINUTE)
        assertTrue(lock.onForegrounded(160_000, enabled = true, LockTimeout.AFTER_1_MINUTE))
    }

    @Test
    fun `immediate locks as soon as backgrounded`() {
        val lock = AppLockController(initiallyLocked = false)
        lock.onBackgrounded(0, enabled = true, LockTimeout.IMMEDIATELY)
        assertTrue(lock.isLocked)
    }

    @Test
    fun `never and disabled do not lock`() {
        val lock = AppLockController(initiallyLocked = false)
        lock.onBackgrounded(0, enabled = true, LockTimeout.NEVER)
        assertFalse(lock.onForegrounded(Long.MAX_VALUE / 2, enabled = true, LockTimeout.NEVER))
        lock.onBackgrounded(0, enabled = false, LockTimeout.IMMEDIATELY)
        assertFalse(lock.onForegrounded(1, enabled = false, LockTimeout.IMMEDIATELY))
    }

    @Test
    fun `clock moving backwards locks`() {
        val lock = AppLockController(initiallyLocked = false)
        lock.onBackgrounded(1_000_000, enabled = true, LockTimeout.AFTER_15_MINUTES)
        assertTrue(lock.onForegrounded(10, enabled = true, LockTimeout.AFTER_15_MINUTES))
    }

    @Test
    fun `pin lockout grows exponentially and caps`() {
        var state = PinAttemptState()
        repeat(4) { state = state.registerFailure(0) }
        assertEquals(0, state.remainingLockoutMillis(0))
        state = state.registerFailure(0)
        assertEquals(30_000, state.remainingLockoutMillis(0))
        state = state.registerFailure(0)
        assertEquals(60_000, state.remainingLockoutMillis(0))
        repeat(20) { state = state.registerFailure(0) }
        assertEquals(PinAttemptState.MAX_LOCKOUT_MILLIS, state.remainingLockoutMillis(0))
        assertEquals(PinAttemptState(), state.registerSuccess())
    }
}

class BackupCryptoTest {
    private val crypto = BackupCrypto(BackupCrypto.KdfParams(memoryKiB = 1024, iterations = 1, parallelism = 1))
    private val passphrase = Secret.of("a long backup passphrase")

    @Test
    fun `roundtrip`() {
        val data = "{\"connections\":[]}".toByteArray()
        val encrypted = crypto.encrypt(data, passphrase)
        assertContentEquals(BackupCrypto.MAGIC, encrypted.copyOfRange(0, 4))
        assertContentEquals(data, crypto.decrypt(encrypted, passphrase))
    }

    @Test
    fun `wrong passphrase is rejected`() {
        val encrypted = crypto.encrypt("x".toByteArray(), passphrase)
        assertFailsWith<BackupCrypto.InvalidBackupException> { crypto.decrypt(encrypted, Secret.of("another passphrase")) }
    }

    @Test
    fun `header tampering is detected`() {
        val encrypted = crypto.encrypt("x".toByteArray(), passphrase)
        // Flip a bit in the salt: header is authenticated, so decryption must fail.
        encrypted[17] = (encrypted[17].toInt() xor 1).toByte()
        assertFailsWith<BackupCrypto.InvalidBackupException> { crypto.decrypt(encrypted, passphrase) }
    }

    @Test
    fun `rejects foreign and truncated files`() {
        assertFailsWith<BackupCrypto.InvalidBackupException> { crypto.decrypt("PK\u0003\u0004zipdata".toByteArray(), passphrase) }
        assertFailsWith<BackupCrypto.InvalidBackupException> { crypto.decrypt(BackupCrypto.MAGIC, passphrase) }
    }

    @Test
    fun `plaintext does not appear in output`() {
        val encrypted = crypto.encrypt("TOPSECRETPASSWORD".toByteArray(), passphrase)
        assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("TOPSECRET"))
    }

    @Test
    fun `short passphrases are refused`() {
        assertFailsWith<IllegalArgumentException> { crypto.encrypt(byteArrayOf(1), Secret.of("short")) }
    }
}
