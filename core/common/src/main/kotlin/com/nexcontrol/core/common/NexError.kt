package com.nexcontrol.core.common

/**
 * Categories of failure the UI knows how to explain. Each maps to a localised title, explanation and a
 * checklist of things to verify. Raw exception text never reaches end users; it is kept in
 * [NexException.technicalDetail] (sanitised) for the diagnostics screen only.
 */
enum class ErrorKind {
    TIMEOUT,
    AUTHENTICATION_FAILED,
    DNS_FAILURE,
    NETWORK_UNAVAILABLE,
    CONNECTION_REFUSED,
    HOST_UNREACHABLE,
    TLS_FAILURE,
    CERTIFICATE_UNTRUSTED,
    HOST_KEY_CHANGED,
    PROTOCOL_ERROR,
    UNEXPECTED_DISCONNECT,
    PERMISSION_DENIED,
    NOT_FOUND,

    /** The server is reachable and the login works, but it has no database with the configured name. */
    DATABASE_NOT_FOUND,
    INVALID_INPUT,
    UNSUPPORTED,
    CLEARTEXT_BLOCKED,
    CANCELLED,
    UNKNOWN,
}

/**
 * The single exception type that crosses module boundaries. Protocol modules translate library
 * exceptions into this so features never depend on sshj, JDBC or socket exception types.
 */
class NexException(
    val kind: ErrorKind,
    /** Technical, sanitised detail for diagnostics. Never contains secrets. */
    val technicalDetail: String = "",
    /** Host the error relates to, when known, for messages such as "Could not resolve db.example". */
    val host: String? = null,
    cause: Throwable? = null,
) : Exception("$kind${if (technicalDetail.isNotEmpty()) ": $technicalDetail" else ""}", cause) {
    val isRetryable: Boolean
        get() = kind in RETRYABLE

    private companion object {
        val RETRYABLE = setOf(
            ErrorKind.TIMEOUT,
            ErrorKind.NETWORK_UNAVAILABLE,
            ErrorKind.CONNECTION_REFUSED,
            ErrorKind.HOST_UNREACHABLE,
            ErrorKind.UNEXPECTED_DISCONNECT,
            ErrorKind.DNS_FAILURE,
            ErrorKind.UNKNOWN,
        )
    }
}
