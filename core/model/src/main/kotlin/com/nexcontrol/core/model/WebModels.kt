package com.nexcontrol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI

/** A web page or web admin panel (router, NAS, dashboard) opened inside the app's WebView. */
@Serializable
@SerialName("web")
data class WebConfig(
    val url: String = "https://",
    /** Optional HTTP basic-auth user; the password lives in the vault under [credentialId]. */
    val username: String = "",
    val credentialId: CredentialId? = null,
    val javaScriptEnabled: Boolean = true,
    val desktopSite: Boolean = false,
    /** Explicit opt-in for plain HTTP to a non-local host. */
    val allowInsecureRemote: Boolean = false,
) : ConnectionConfig {
    override val kind get() = ConnectionKind.WEB
    override val host: String get() = parsed()?.host?.removeSurrounding("[", "]").orEmpty()
    override val port: Int
        get() = parsed()?.let { if (it.port > 0) it.port else if (it.scheme.equals("http", true)) 80 else 443 } ?: 0
    override val endpointSummary get() = url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
    override val credentialIds get() = setOfNotNull(credentialId)

    /** True for http(s) URLs with a host. */
    val isValid: Boolean
        get() = parsed()?.let { !it.host.isNullOrBlank() && it.scheme?.lowercase() in setOf("http", "https") } == true

    val isCleartext: Boolean get() = parsed()?.scheme.equals("http", ignoreCase = true)

    /** Plain HTTP is fine on the local network; anywhere else it needs [allowInsecureRemote]. */
    val cleartextAllowed: Boolean
        get() = !isCleartext || allowInsecureRemote || isLocalHost(host)

    /** True when the user typed `http://` or `https://`; otherwise HTTPS is tried first. */
    val hasExplicitScheme: Boolean get() = url.trim().contains("://")

    /** The URL to load: a missing scheme defaults to HTTPS. */
    val resolvedUrl: String get() = url.trim().let { if (it.contains("://") || it.isEmpty()) it else "https://$it" }

    /** The same address over plain HTTP, used only as a fallback when the server does not speak TLS. */
    val httpFallbackUrl: String get() = "http://" + resolvedUrl.substringAfter("://")

    private fun parsed(): URI? = runCatching { URI(resolvedUrl) }.getOrNull()

    companion object {
        fun isLocalHost(host: String): Boolean {
            val h = host.lowercase()
            if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || (!h.contains('.') && !h.contains(':'))) return true
            val p = h.split('.').mapNotNull(String::toIntOrNull)
            if (p.size == 4) {
                return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) ||
                    (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
            }
            return h == "::1" || h.startsWith("fe80") || h.startsWith("fd") || h.startsWith("fc")
        }
    }
}
