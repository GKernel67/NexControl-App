package com.nexcontrol.protocol.ssh

import com.nexcontrol.core.model.KnownHost

/** What the user is asked to decide when a host key is not already trusted. */
sealed interface HostKeyRequest {
    val host: String
    val port: Int
    val keyType: String
    val fingerprint: String

    /** First connection: trust on first use after the user compares the fingerprint. */
    data class Unknown(
        override val host: String,
        override val port: Int,
        override val keyType: String,
        override val fingerprint: String,
    ) : HostKeyRequest

    /** The stored key differs: possible man-in-the-middle. Never accepted silently. */
    data class Changed(
        override val host: String,
        override val port: Int,
        override val keyType: String,
        override val fingerprint: String,
        val previous: KnownHost,
    ) : HostKeyRequest
}

/** UI hook. Non-interactive callers (automations) use [HostKeyPrompt.RejectUnknown]. */
fun interface HostKeyPrompt {
    /** Returns true to trust (and remember) the presented key. */
    suspend fun confirm(request: HostKeyRequest): Boolean

    companion object {
        val RejectUnknown = HostKeyPrompt { false }
    }
}

/** Persistence for trusted keys (backed by the KnownHostRepository in the app). */
interface KnownHostStore {
    suspend fun find(host: String, port: Int): KnownHost?
    suspend fun save(host: String, port: Int, keyType: String, fingerprint: String)
}
