package com.nexcontrol.core.common

import java.io.EOFException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Maps JDK/network exceptions to [NexException]. Protocol modules call this as a fallback after
 * handling their library-specific exceptions.
 */
object ErrorClassifier {

    fun classify(throwable: Throwable, host: String? = null): NexException {
        if (throwable is NexException) return throwable
        val kind = kindOf(throwable)
        return NexException(kind, describe(throwable), host, throwable)
    }

    private fun kindOf(t: Throwable): ErrorKind {
        // Walk the cause chain: libraries frequently wrap the interesting socket exception.
        var current: Throwable? = t
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            directKind(current)?.let { return it }
            current = current.cause
            depth++
        }
        return ErrorKind.UNKNOWN
    }

    @Suppress("CyclomaticComplexMethod")
    private fun directKind(t: Throwable): ErrorKind? = when (t) {
        is NexException -> t.kind
        is CancellationException -> ErrorKind.CANCELLED
        is UnknownHostException -> ErrorKind.DNS_FAILURE
        is SocketTimeoutException, is TimeoutException -> ErrorKind.TIMEOUT
        is ConnectException -> connectKind(t)
        is NoRouteToHostException, is PortUnreachableException -> ErrorKind.HOST_UNREACHABLE
        is SSLPeerUnverifiedException -> ErrorKind.CERTIFICATE_UNTRUSTED
        is SSLHandshakeException ->
            if (t.cause is CertificateException || t.message.orEmpty().contains("certificate", true)) {
                ErrorKind.CERTIFICATE_UNTRUSTED
            } else {
                ErrorKind.TLS_FAILURE
            }
        is CertificateException -> ErrorKind.CERTIFICATE_UNTRUSTED
        is SSLException -> ErrorKind.TLS_FAILURE
        is EOFException -> ErrorKind.UNEXPECTED_DISCONNECT
        is InterruptedIOException -> ErrorKind.TIMEOUT
        is SocketException -> socketKind(t)
        is SecurityException -> ErrorKind.PERMISSION_DENIED
        else -> null
    }

    private fun connectKind(t: ConnectException): ErrorKind {
        val message = t.message.orEmpty()
        return when {
            message.contains("refused", ignoreCase = true) -> ErrorKind.CONNECTION_REFUSED
            message.contains("timed out", ignoreCase = true) -> ErrorKind.TIMEOUT
            message.contains("ENETUNREACH") || message.contains("Network is unreachable", true) ->
                ErrorKind.NETWORK_UNAVAILABLE
            message.contains("EHOSTUNREACH") || message.contains("No route", true) -> ErrorKind.HOST_UNREACHABLE
            else -> ErrorKind.CONNECTION_REFUSED
        }
    }

    private fun socketKind(t: SocketException): ErrorKind {
        val message = t.message.orEmpty()
        return when {
            message.contains("ENETUNREACH") || message.contains("Network is unreachable", true) ->
                ErrorKind.NETWORK_UNAVAILABLE
            message.contains("EHOSTUNREACH") || message.contains("No route", true) -> ErrorKind.HOST_UNREACHABLE
            message.contains("EACCES") || message.contains("Permission denied", true) -> ErrorKind.PERMISSION_DENIED
            else -> ErrorKind.UNEXPECTED_DISCONNECT
        }
    }

    private fun describe(t: Throwable): String = buildString {
        append(t.javaClass.simpleName)
        // Exception messages from network stacks contain hosts and ports but not credentials; they are
        // still passed through the log redactor before display.
        t.message?.let { append(": ").append(it.take(MAX_DETAIL_LENGTH)) }
    }

    private const val MAX_CAUSE_DEPTH = 8
    private const val MAX_DETAIL_LENGTH = 300
}

/** Runs [block], translating any failure (except cancellation) into a [NexException]. */
suspend inline fun <T> withErrorClassification(host: String? = null, block: () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw ErrorClassifier.classify(e, host)
    }
