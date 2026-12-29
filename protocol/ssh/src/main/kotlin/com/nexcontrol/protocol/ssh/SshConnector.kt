package com.nexcontrol.protocol.ssh

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.security.Fingerprints
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.method.AuthKeyboardInteractive
import net.schmizz.sshj.userauth.method.ChallengeResponseProvider
import net.schmizz.sshj.userauth.password.PasswordFinder
import net.schmizz.sshj.userauth.password.Resource
import java.security.PublicKey

/**
 * Opens authenticated SSH connections. Host keys are verified against [knownHosts]: matching keys are
 * accepted, unknown keys require explicit user confirmation (trust on first use), and changed keys
 * are rejected unless the user explicitly replaces them after a strong warning. There is no setting
 * that disables verification.
 */
class SshConnector(
    private val knownHosts: KnownHostStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    init {
        SshSecurity.install()
    }

    suspend fun connect(endpoint: SshEndpoint, authentication: SshAuthentication, prompt: HostKeyPrompt): SshConnection =
        withContext(io) {
            val client = SSHClient(hardenedConfig(endpoint))
            val verifier = Verifier(endpoint.host, endpoint.port, prompt)
            client.addHostKeyVerifier(verifier)
            client.connectTimeout = endpoint.connectTimeoutMillis
            try {
                client.connect(endpoint.host, endpoint.port)
                if (endpoint.compression) runCatching { client.useCompression() }
                client.connection.keepAlive.keepAliveInterval = endpoint.keepAliveSeconds
                authenticate(client, endpoint, authentication)
                NexLog.i(TAG) { "Connected to ${endpoint.host}:${endpoint.port}" }
                SshConnection(client, endpoint, io)
            } catch (e: Throwable) {
                runCatching { client.disconnect() }
                throw SshErrors.translate(e, endpoint.host, verifier.rejectedChangedKey)
            } finally {
                authentication.wipe()
            }
        }

    private fun authenticate(client: SSHClient, endpoint: SshEndpoint, auth: SshAuthentication) {
        when (auth) {
            is SshAuthentication.Password -> auth.password.useChars { client.authPassword(endpoint.username, it.copyOf()) }
            is SshAuthentication.PrivateKey -> {
                val finder = auth.passphrase?.let { SecretPasswordFinder(it.useChars(CharArray::copyOf)) }
                val provider = client.loadKeys(auth.privateKey.reveal(), null, finder)
                client.authPublickey(endpoint.username, provider)
            }
            is SshAuthentication.KeyboardInteractive ->
                client.auth(endpoint.username, AuthKeyboardInteractive(InteractiveResponder(auth.respond)))
        }
    }

    private fun hardenedConfig(endpoint: SshEndpoint) = DefaultConfig().apply {
        keepAliveProvider = KeepAliveProvider.KEEP_ALIVE
        // Drop algorithms broken or deprecated by OpenSSH; everything modern stays available.
        keyExchangeFactories = keyExchangeFactories.filterNot { it.name in WEAK_KEX }
        keyAlgorithms = keyAlgorithms.filterNot { it.name in WEAK_HOST_KEYS }
        cipherFactories = cipherFactories.filterNot { it.name in WEAK_CIPHERS }
        if (!endpoint.compression) Unit
    }

    private inner class Verifier(
        private val expectedHost: String,
        private val expectedPort: Int,
        private val prompt: HostKeyPrompt,
    ) : HostKeyVerifier {
        @Volatile
        var rejectedChangedKey = false

        // sshj calls this synchronously on the connecting (IO) thread, so blocking for the user's
        // decision is acceptable here.
        override fun verify(hostname: String, port: Int, key: PublicKey): Boolean = runBlocking {
            val type = KeyType.fromKey(key).toString()
            val fingerprint = Fingerprints.sha256(Buffer.PlainBuffer().putPublicKey(key).compactData)
            val known = knownHosts.find(expectedHost, expectedPort)
            when {
                known != null && known.fingerprint == fingerprint -> true
                known != null -> {
                    val accepted = prompt.confirm(HostKeyRequest.Changed(expectedHost, expectedPort, type, fingerprint, known))
                    if (accepted) {
                        knownHosts.save(expectedHost, expectedPort, type, fingerprint)
                        NexLog.w(TAG) { "User replaced changed host key for $expectedHost:$expectedPort" }
                    } else {
                        rejectedChangedKey = true
                    }
                    accepted
                }
                else -> {
                    val accepted = prompt.confirm(HostKeyRequest.Unknown(expectedHost, expectedPort, type, fingerprint))
                    if (accepted) knownHosts.save(expectedHost, expectedPort, type, fingerprint)
                    accepted
                }
            }
        }

        override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
    }

    private class SecretPasswordFinder(private val passphrase: CharArray) : PasswordFinder {
        override fun reqPassword(resource: Resource<*>?): CharArray = passphrase.copyOf()
        override fun shouldRetry(resource: Resource<*>?): Boolean = false
    }

    private class InteractiveResponder(private val respond: suspend (String, Boolean) -> com.nexcontrol.core.security.Secret?) :
        ChallengeResponseProvider {
        private var rounds = 0
        override fun getSubmethods(): List<String> = emptyList()
        override fun init(resource: Resource<*>?, name: String?, instruction: String?) {
            rounds++
        }

        override fun getResponse(prompt: String, echo: Boolean): CharArray {
            val answer = runBlocking { respond(prompt, echo) }
                ?: throw NexException(ErrorKind.CANCELLED, "Authentication cancelled")
            return answer.useChars(CharArray::copyOf).also { answer.wipe() }
        }

        override fun shouldRetry(): Boolean = rounds < MAX_INTERACTIVE_ROUNDS
    }

    private companion object {
        const val TAG = "Ssh"
        const val MAX_INTERACTIVE_ROUNDS = 3
        val WEAK_KEX = setOf("diffie-hellman-group1-sha1", "diffie-hellman-group-exchange-sha1")
        val WEAK_HOST_KEYS = setOf("ssh-dss")
        val WEAK_CIPHERS = setOf("3des-cbc", "blowfish-cbc", "arcfour", "arcfour128", "arcfour256", "cast128-cbc", "idea-cbc")
    }
}
