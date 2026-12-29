package com.nexcontrol.feature.rdp.session

import com.nexcontrol.protocol.rdp.RdpCertificate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the user typed into the credentials prompt; [password] is wiped after use. */
class CredentialAnswer(val username: String, val domain: String, val password: CharArray)

/** A question the connecting RDP session needs answered. */
sealed interface RdpPrompt {
    /** [previousFingerprint] non-null means the server's certificate changed since it was trusted. */
    data class Certificate(
        val certificate: RdpCertificate,
        val previousFingerprint: String?,
        val answer: CompletableDeferred<Boolean>,
    ) : RdpPrompt

    data class Credentials(
        val target: String,
        val username: String,
        val domain: String,
        val gateway: Boolean,
        val answer: CompletableDeferred<CredentialAnswer?>,
    ) : RdpPrompt
}

/** Serialises prompts: the UI shows [pending] and completes it. */
class RdpPromptBroker {
    private val _pending = MutableStateFlow<RdpPrompt?>(null)
    val pending: StateFlow<RdpPrompt?> = _pending.asStateFlow()

    suspend fun confirmCertificate(certificate: RdpCertificate, previousFingerprint: String?): Boolean {
        val answer = CompletableDeferred<Boolean>()
        _pending.value = RdpPrompt.Certificate(certificate, previousFingerprint, answer)
        return try {
            answer.await()
        } finally {
            _pending.value = null
        }
    }

    suspend fun askCredentials(target: String, username: String, domain: String, gateway: Boolean): CredentialAnswer? {
        val answer = CompletableDeferred<CredentialAnswer?>()
        _pending.value = RdpPrompt.Credentials(target, username, domain, gateway, answer)
        return try {
            answer.await()
        } finally {
            _pending.value = null
        }
    }

    /** Answers any open prompt negatively (session closed while waiting). */
    fun cancel() {
        when (val p = _pending.value) {
            is RdpPrompt.Certificate -> p.answer.complete(false)
            is RdpPrompt.Credentials -> p.answer.complete(null)
            null -> Unit
        }
        _pending.value = null
    }
}
