package com.nexcontrol.feature.web

import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.DateFormat
import java.util.Base64

/** What the trust dialog shows about the certificate the server presented. */
data class CertInfo(
    val subject: String,
    val issuer: String,
    val sans: List<String>,
    val notBefore: String,
    val notAfter: String,
    /** OpenSSH-style `SHA256:<base64>`, the same format used for SSH host keys. */
    val fingerprint: String,
)

enum class SslProblem { UNTRUSTED, HOSTNAME_MISMATCH, EXPIRED, NOT_YET_VALID, INVALID }

fun SslError.problem(): SslProblem = when (primaryError) {
    SslError.SSL_UNTRUSTED -> SslProblem.UNTRUSTED
    SslError.SSL_IDMISMATCH -> SslProblem.HOSTNAME_MISMATCH
    SslError.SSL_EXPIRED -> SslProblem.EXPIRED
    SslError.SSL_NOTYETVALID -> SslProblem.NOT_YET_VALID
    else -> SslProblem.INVALID
}

/** Extracts the leaf X.509 certificate from a WebView [SslCertificate]. */
fun SslCertificate.leaf(): X509Certificate? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return x509Certificate
    val bundle: Bundle = SslCertificate.saveState(this)
    val bytes = bundle.getByteArray("x509-certificate") ?: return null
    return runCatching {
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    }.getOrNull()
}

fun fingerprintOf(cert: X509Certificate): String =
    "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(cert.encoded))

fun X509Certificate.toInfo(): CertInfo {
    val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val names = runCatching { subjectAlternativeNames }.getOrNull().orEmpty()
        .mapNotNull { (it.getOrNull(1) as? String) }
    return CertInfo(
        subject = subjectX500Principal.name,
        issuer = issuerX500Principal.name,
        sans = names,
        notBefore = dates.format(notBefore),
        notAfter = dates.format(notAfter),
        fingerprint = fingerprintOf(this),
    )
}
