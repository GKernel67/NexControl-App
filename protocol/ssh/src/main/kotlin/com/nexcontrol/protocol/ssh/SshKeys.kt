package com.nexcontrol.protocol.ssh

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.security.Fingerprints
import com.nexcontrol.core.security.Secret
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.password.PasswordFinder
import net.schmizz.sshj.userauth.password.Resource
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.Base64

data class GeneratedKey(val privateKeyPem: Secret, val publicKeyLine: String, val fingerprint: String)

data class KeyInfo(val type: String, val fingerprint: String, val publicKeyLine: String)

/** Key generation and inspection. Generated keys never leave the device except as public keys. */
object SshKeys {

    /** Generates an Ed25519 key in OpenSSH format (unencrypted: it is stored in the encrypted vault). */
    fun generateEd25519(comment: String, random: SecureRandom = SecureRandom()): GeneratedKey {
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(random))
        val pair = generator.generateKeyPair()
        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub = (pair.public as Ed25519PublicKeyParameters).encoded

        val publicBlob = sshBlob { string("ssh-ed25519"); bytes(pub) }
        val check = random.nextInt()
        val privateSection = sshBlob {
            int(check)
            int(check)
            string("ssh-ed25519")
            bytes(pub)
            bytes(priv.encoded + pub)
            string(comment)
        }.let { section ->
            // Pad to the cipher block size (8 for "none") with 1, 2, 3, ...
            val padding = (BLOCK - section.size % BLOCK) % BLOCK
            section + ByteArray(padding) { (it + 1).toByte() }
        }
        val body = ByteArrayOutputStream().apply {
            write(AUTH_MAGIC)
            write(sshBlob { string("none"); string("none"); bytes(ByteArray(0)); int(1); bytes(publicBlob); bytes(privateSection) })
        }.toByteArray()
        privateSection.fill(0)
        val pem = buildString {
            appendLine("-----BEGIN OPENSSH PRIVATE KEY-----")
            Base64.getEncoder().encodeToString(body).chunked(PEM_LINE).forEach(::appendLine)
            appendLine("-----END OPENSSH PRIVATE KEY-----")
        }
        body.fill(0)
        val line = "ssh-ed25519 " + Base64.getEncoder().encodeToString(publicBlob) + if (comment.isNotBlank()) " $comment" else ""
        return GeneratedKey(Secret.of(pem), line, Fingerprints.sha256(publicBlob))
    }

    /** Parses a private key (OpenSSH, PEM PKCS#1/#8, PuTTY) to show its type and fingerprint. */
    fun inspect(privateKey: Secret, passphrase: Secret?): KeyInfo {
        SshSecurity.install()
        return try {
            val finder = passphrase?.let { p ->
                object : PasswordFinder {
                    override fun reqPassword(resource: Resource<*>?) = p.useChars(CharArray::copyOf)
                    override fun shouldRetry(resource: Resource<*>?) = false
                }
            }
            val provider = SSHClient().loadKeys(privateKey.reveal(), null, finder)
            val public = provider.public
            val blob = Buffer.PlainBuffer().putPublicKey(public).compactData
            val type = KeyType.fromKey(public).toString()
            KeyInfo(type, Fingerprints.sha256(blob), "$type ${Base64.getEncoder().encodeToString(blob)}")
        } catch (e: Exception) {
            val encrypted = e.message.orEmpty().contains("passphrase", ignoreCase = true) ||
                e.message.orEmpty().contains("decrypt", ignoreCase = true) || e.message.orEmpty().contains("password", ignoreCase = true)
            throw NexException(
                if (encrypted) ErrorKind.AUTHENTICATION_FAILED else ErrorKind.INVALID_INPUT,
                if (encrypted) "Wrong or missing passphrase" else "Unrecognised private key format",
                cause = e,
            )
        }
    }

    private class BlobWriter {
        val bytes = ByteArrayOutputStream()
        private val out = DataOutputStream(bytes)
        fun int(v: Int) = out.writeInt(v)
        fun bytes(b: ByteArray) {
            out.writeInt(b.size)
            out.write(b)
        }
        fun string(s: String) = bytes(s.toByteArray(Charsets.UTF_8))
    }

    private fun sshBlob(block: BlobWriter.() -> Unit): ByteArray = BlobWriter().apply(block).bytes.toByteArray()

    private val AUTH_MAGIC = "openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII)
    private const val BLOCK = 8
    private const val PEM_LINE = 70
}
