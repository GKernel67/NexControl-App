package com.nexcontrol.protocol.ssh

import com.nexcontrol.core.security.Secret

data class SshEndpoint(
    val host: String,
    val port: Int,
    val username: String,
    val connectTimeoutMillis: Int = DEFAULT_CONNECT_TIMEOUT_MILLIS,
    val keepAliveSeconds: Int = DEFAULT_KEEPALIVE_SECONDS,
    val compression: Boolean = false,
) {
    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MILLIS = 15_000
        const val DEFAULT_KEEPALIVE_SECONDS = 30
    }
}

/** Authentication material resolved from the vault just before connecting. Wiped after use. */
sealed interface SshAuthentication {
    class Password(val password: Secret) : SshAuthentication

    class PrivateKey(val privateKey: Secret, val passphrase: Secret?) : SshAuthentication

    /** Server-driven prompts (OTP, 2FA). [respond] receives each prompt and whether input may be echoed. */
    class KeyboardInteractive(val respond: suspend (prompt: String, echo: Boolean) -> Secret?) : SshAuthentication

    fun wipe() {
        when (this) {
            is Password -> password.wipe()
            is PrivateKey -> {
                privateKey.wipe()
                passphrase?.wipe()
            }
            is KeyboardInteractive -> Unit
        }
    }
}

data class ExecResult(val exitStatus: Int?, val stdout: String, val stderr: String, val truncated: Boolean)

data class PtySize(val columns: Int, val rows: Int, val widthPixels: Int = 0, val heightPixels: Int = 0)
