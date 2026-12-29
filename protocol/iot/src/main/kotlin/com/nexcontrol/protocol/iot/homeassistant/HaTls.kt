package com.nexcontrol.protocol.iot.homeassistant

import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** OpenSSH-style `SHA256:<base64>` of a certificate; the same format the web feature pins (`KnownHostKind.WEB_TLS`). */
fun fingerprintOf(cert: X509Certificate): String =
    "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(cert.encoded))

/** The leaf certificate a server presented when it was not trusted, for the "trust this server?" prompt. */
data class PresentedCertificate(val fingerprint: String, val subject: String, val issuer: String)

/**
 * Trust = the platform's CA trust, or exactly the leaf certificate the user pinned earlier. Nothing else is
 * accepted: no "trust all", no hostname bypass except for the pinned certificate itself. When a certificate is
 * rejected, [presented] records it so the user can be asked.
 */
class PinningTrust(private val pinnedFingerprint: String?) {
    @Volatile
    var presented: PresentedCertificate? = null
        private set

    private val platform: X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }
        .trustManagers.filterIsInstance<X509TrustManager>().first()

    val trustManager: X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
            platform.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            val leaf = chain.firstOrNull() ?: throw CertificateException("Empty certificate chain")
            val fingerprint = fingerprintOf(leaf)
            if (pinnedFingerprint != null && fingerprint == pinnedFingerprint) return
            try {
                platform.checkServerTrusted(chain, authType)
            } catch (e: CertificateException) {
                presented = PresentedCertificate(fingerprint, leaf.subjectX500Principal.name, leaf.issuerX500Principal.name)
                throw e
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = platform.acceptedIssuers
    }

    /** Applies this trust to [builder]; the hostname check is waived only for the pinned certificate. */
    fun applyTo(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
        val defaultVerifier: HostnameVerifier = builder.build().hostnameVerifier
        return builder
            .sslSocketFactory(context.socketFactory, trustManager)
            .hostnameVerifier { host, session ->
                val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
                (pinnedFingerprint != null && leaf != null && fingerprintOf(leaf) == pinnedFingerprint) ||
                    defaultVerifier.verify(host, session)
            }
    }
}
