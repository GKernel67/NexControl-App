package com.nexcontrol.protocol.ssh

import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import net.schmizz.sshj.common.DisconnectReason
import net.schmizz.sshj.connection.ConnectionException
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.userauth.UserAuthException
import kotlin.coroutines.cancellation.CancellationException

internal object SshErrors {
    fun translate(t: Throwable, host: String, hostKeyChanged: Boolean = false): Throwable {
        if (t is CancellationException || t is NexException) return t
        if (hostKeyChanged) return NexException(ErrorKind.HOST_KEY_CHANGED, "Host key mismatch", host, t)
        return when (t) {
            is UserAuthException -> NexException(ErrorKind.AUTHENTICATION_FAILED, t.message.orEmpty(), host, t)
            is TransportException -> when (t.disconnectReason) {
                DisconnectReason.HOST_KEY_NOT_VERIFIABLE ->
                    NexException(ErrorKind.CERTIFICATE_UNTRUSTED, "Host key not trusted", host, t)
                DisconnectReason.NO_MORE_AUTH_METHODS_AVAILABLE, DisconnectReason.AUTH_CANCELLED_BY_USER ->
                    NexException(ErrorKind.AUTHENTICATION_FAILED, t.message.orEmpty(), host, t)
                DisconnectReason.PROTOCOL_ERROR, DisconnectReason.KEY_EXCHANGE_FAILED,
                DisconnectReason.PROTOCOL_VERSION_NOT_SUPPORTED, DisconnectReason.MAC_ERROR ->
                    NexException(ErrorKind.PROTOCOL_ERROR, t.message.orEmpty(), host, t)
                else -> ErrorClassifier.classify(t.cause ?: t, host).let {
                    if (it.kind == ErrorKind.UNKNOWN) NexException(ErrorKind.UNEXPECTED_DISCONNECT, t.message.orEmpty(), host, t) else it
                }
            }
            is ConnectionException -> ErrorClassifier.classify(t.cause ?: t, host).let {
                if (it.kind == ErrorKind.UNKNOWN) NexException(ErrorKind.PROTOCOL_ERROR, t.message.orEmpty(), host, t) else it
            }
            else -> ErrorClassifier.classify(t, host)
        }
    }
}
