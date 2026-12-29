package com.nexcontrol.protocol.rdp

import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

/** What FreeRDP reports about a server certificate it could not verify. */
data class RdpCertificate(
    val host: String,
    val port: Int,
    val commonName: String,
    val subject: String,
    val issuer: String,
    /** Normalised `aa:bb:…` SHA-256 fingerprint; this is what gets pinned. */
    val fingerprint: String,
    /** FreeRDP's VERIFY_CERT_FLAG_* bits. */
    val flags: Long,
) {
    val hostnameMismatch: Boolean get() = flags and FLAG_MISMATCH != 0L
    val viaGateway: Boolean get() = flags and FLAG_GATEWAY != 0L

    companion object {
        const val FLAG_GATEWAY = 0x20L
        const val FLAG_CHANGED = 0x40L
        const val FLAG_MISMATCH = 0x80L
        const val FLAG_FP_IS_PEM = 0x200L

        /** FreeRDP verification callback results. */
        const val REJECT = 0
        const val ACCEPT_FOR_SESSION = 2
    }
}

object RdpCertificates {
    private const val HEX_PAIR = 2

    /**
     * Normalises what FreeRDP passes as "fingerprint": either a hex fingerprint (any case, with or
     * without colons, optionally prefixed with the hash name) or, with [RdpCertificate.FLAG_FP_IS_PEM],
     * the PEM certificate itself, which is hashed here.
     */
    fun normalizeFingerprint(value: String, flags: Long): String {
        if (flags and RdpCertificate.FLAG_FP_IS_PEM != 0L || value.contains("BEGIN CERTIFICATE")) {
            val base64 = value.lineSequence()
                .filterNot { it.startsWith("-----") }
                .joinToString("") { it.trim() }
            val der = Base64.getMimeDecoder().decode(base64)
            return sha256(der)
        }
        val hex = value.substringAfter("sha256:", value).filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)
        return hex.chunked(HEX_PAIR).joinToString(":")
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02x".format(it) }
}
