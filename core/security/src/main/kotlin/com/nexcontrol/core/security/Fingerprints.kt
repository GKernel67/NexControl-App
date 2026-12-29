package com.nexcontrol.core.security

import java.security.MessageDigest
import java.util.Base64

object Fingerprints {
    /** OpenSSH-compatible `SHA256:<base64 without padding>` fingerprint of a public key blob. */
    fun sha256(blob: ByteArray): String =
        "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    /** Colon separated hex, as shown by certificate viewers. */
    fun sha256Hex(blob: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(blob).joinToString(":") { "%02X".format(it) }
}
