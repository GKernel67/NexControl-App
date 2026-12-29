package com.nexcontrol.feature.ssh.session

import com.nexcontrol.core.security.Secret
import com.nexcontrol.protocol.ssh.HostKeyRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A question the connecting session needs the user to answer. */
sealed interface SessionPrompt {
    data class HostKey(val request: HostKeyRequest, val answer: CompletableDeferred<Boolean>) : SessionPrompt

    /** Password or keyboard-interactive challenge; [echo] false means mask input. */
    data class Secretive(val title: String, val prompt: String, val echo: Boolean, val answer: CompletableDeferred<Secret?>) : SessionPrompt
}

/** Serialises prompts: the UI shows [pending] and completes it. */
class PromptBroker {
    private val _pending = MutableStateFlow<SessionPrompt?>(null)
    val pending: StateFlow<SessionPrompt?> = _pending.asStateFlow()

    suspend fun confirmHostKey(request: HostKeyRequest): Boolean {
        val answer = CompletableDeferred<Boolean>()
        _pending.value = SessionPrompt.HostKey(request, answer)
        return try {
            answer.await()
        } finally {
            _pending.value = null
        }
    }

    suspend fun askSecret(title: String, prompt: String, echo: Boolean): Secret? {
        val answer = CompletableDeferred<Secret?>()
        _pending.value = SessionPrompt.Secretive(title, prompt, echo, answer)
        return try {
            answer.await()
        } finally {
            _pending.value = null
        }
    }

    /** Called when the session is closed while a prompt is open. */
    fun cancel() {
        when (val p = _pending.value) {
            is SessionPrompt.HostKey -> p.answer.complete(false)
            is SessionPrompt.Secretive -> p.answer.complete(null)
            null -> Unit
        }
        _pending.value = null
    }
}
