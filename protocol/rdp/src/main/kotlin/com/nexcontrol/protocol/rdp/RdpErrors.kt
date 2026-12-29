package com.nexcontrol.protocol.rdp

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException

/**
 * Maps FreeRDP's last-error text (`freerdp_get_last_error_string`, see libfreerdp/core/errconnect.c)
 * to NexControl's error kinds, so every failure gets its own actionable message. The original text is
 * kept as technical detail.
 */
object RdpErrors {
    private val byText: Map<String, ErrorKind> = mapOf(
        "Wrong password supplied." to ErrorKind.AUTHENTICATION_FAILED,
        "Logon failed." to ErrorKind.AUTHENTICATION_FAILED,
        "An authentication failure aborted the connection." to ErrorKind.AUTHENTICATION_FAILED,
        "Credentials invalid or missing." to ErrorKind.AUTHENTICATION_FAILED,
        "Access denied." to ErrorKind.PERMISSION_DENIED,
        "Insufficient privileges to establish a connection." to ErrorKind.PERMISSION_DENIED,
        "Logon type not granted." to ErrorKind.PERMISSION_DENIED,
        "Account restriction." to ErrorKind.PERMISSION_DENIED,
        "Account locked out." to ErrorKind.PERMISSION_DENIED,
        "Account expired." to ErrorKind.PERMISSION_DENIED,
        "The account is disabled." to ErrorKind.PERMISSION_DENIED,
        "The password has expired and must be changed." to ErrorKind.AUTHENTICATION_FAILED,
        "The password has certainly expired and must be changed." to ErrorKind.AUTHENTICATION_FAILED,
        "The password must be changed." to ErrorKind.AUTHENTICATION_FAILED,
        "The DNS entry could not be resolved." to ErrorKind.DNS_FAILURE,
        "The DNS host name was not found." to ErrorKind.DNS_FAILURE,
        "The connection failed at TLS connect." to ErrorKind.TLS_FAILURE,
        "The connection failed at negotiating security settings." to ErrorKind.PROTOCOL_ERROR,
        "The server requires Network Level Authentication, but it is not enabled." to ErrorKind.PROTOCOL_ERROR,
        "The connection was cancelled." to ErrorKind.CANCELLED,
        "Timeout waiting for activation." to ErrorKind.TIMEOUT,
        "The connection transport layer failed." to ErrorKind.UNEXPECTED_DISCONNECT,
        "The connection failed." to ErrorKind.HOST_UNREACHABLE,
    )

    /** Kinds where FreeRDP's own text is clearer than our generic message (shown as the detail). */
    private val passwordProblems = setOf(
        "The password has expired and must be changed.",
        "The password has certainly expired and must be changed.",
        "The password must be changed.",
        "Account locked out.",
        "Account expired.",
        "The account is disabled.",
        "The server requires Network Level Authentication, but it is not enabled.",
    )

    fun classify(lastError: String?, host: String?, certificateRejected: Boolean = false): NexException {
        val text = lastError?.trim().orEmpty()
        if (certificateRejected) {
            return NexException(ErrorKind.CERTIFICATE_UNTRUSTED, "certificate not trusted by the user", host)
        }
        val kind = byText[text] ?: when {
            text.isEmpty() || text == "Success." -> ErrorKind.UNEXPECTED_DISCONNECT
            text.contains("password", ignoreCase = true) || text.contains("logon", ignoreCase = true) -> ErrorKind.AUTHENTICATION_FAILED
            text.contains("timeout", ignoreCase = true) || text.contains("timed out", ignoreCase = true) -> ErrorKind.TIMEOUT
            text.contains("TLS", ignoreCase = false) -> ErrorKind.TLS_FAILURE
            else -> ErrorKind.PROTOCOL_ERROR
        }
        return NexException(kind, text.ifEmpty { "connection closed" }, host)
    }

    /** True when FreeRDP's text carries information the generic message lacks (e.g. "Account locked out."). */
    fun isSpecific(lastError: String?): Boolean = lastError?.trim() in passwordProblems

    /**
     * True when the server ended the session on purpose (logoff, an administrator, another connection, a session
     * time limit — FreeRDP's ERRINFO texts): the session is over, nothing failed, and reconnecting would not help.
     */
    fun isServerEndedSession(lastError: String?): Boolean {
        val text = lastError?.trim() ?: return false
        return serverEndedSession.any { text.contains(it, ignoreCase = true) }
    }

    private val serverEndedSession = listOf(
        "The disconnection was initiated by",
        "forced logoff",
        "another user connected to the session",
        "idle session limit",
        "active session limit",
    )
}
