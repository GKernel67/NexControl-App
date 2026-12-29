package com.nexcontrol.core.common

/**
 * Host/port parsing and validation shared by every connection form. Accepts DNS names, IPv4, and IPv6
 * (bare or bracketed, optionally with a zone such as `fe80::1%wlan0`).
 */
object HostAddress {

    const val MIN_PORT = 1
    const val MAX_PORT = 65_535
    private const val MAX_HOSTNAME_LENGTH = 253
    private const val MAX_LABEL_LENGTH = 63
    private const val IPV4_OCTETS = 4
    private const val IPV4_MAX_OCTET = 255
    private const val IPV6_GROUPS = 8
    private const val IPV6_MAX_GROUP_DIGITS = 4

    sealed interface Validation {
        data object Valid : Validation
        data object Empty : Validation
        data object InvalidCharacters : Validation
        data object TooLong : Validation
    }

    data class HostPort(val host: String, val port: Int?)

    fun validateHost(input: String): Validation {
        val host = input.trim().removeSurrounding("[", "]")
        return when {
            host.isEmpty() -> Validation.Empty
            isIpv4(host) || isIpv6(host) -> Validation.Valid
            host.length > MAX_HOSTNAME_LENGTH -> Validation.TooLong
            isHostname(host) -> Validation.Valid
            else -> Validation.InvalidCharacters
        }
    }

    fun isValidPort(port: Int?): Boolean = port != null && port in MIN_PORT..MAX_PORT

    /** Splits `host`, `host:port`, `[v6]:port` or a bare IPv6 literal. */
    fun parse(input: String): HostPort {
        val value = input.trim()
        if (value.startsWith('[')) {
            val end = value.indexOf(']')
            if (end > 0) {
                val host = value.substring(1, end)
                val port = value.substring(end + 1).removePrefix(":").toIntOrNull()
                return HostPort(host, port)
            }
        }
        val colons = value.count { it == ':' }
        if (colons == 1) {
            val host = value.substringBefore(':')
            val port = value.substringAfter(':').toIntOrNull()
            return HostPort(host, port)
        }
        return HostPort(value, null)
    }

    /** Formats for display and URLs, bracketing IPv6 literals. */
    fun format(host: String, port: Int? = null): String {
        val h = if (isIpv6(host)) "[$host]" else host
        return if (port == null) h else "$h:$port"
    }

    fun isIpv4(host: String): Boolean {
        val parts = host.split('.')
        return parts.size == IPV4_OCTETS && parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                part.toInt() <= IPV4_MAX_OCTET && !(part.length > 1 && part.startsWith('0'))
        }
    }

    fun isIpv6(host: String): Boolean {
        val address = host.substringBefore('%')
        if (address.isEmpty() || !address.contains(':')) return false
        if (address.count { it == ':' } < 2 && !address.contains("::")) return false
        val doubleColon = address.indexOf("::")
        if (doubleColon != -1 && address.indexOf("::", doubleColon + 1) != -1) return false
        val groups = address.split(':')
        var groupCount = 0
        groups.forEachIndexed { index, group ->
            when {
                group.isEmpty() -> Unit
                index == groups.lastIndex && group.contains('.') -> {
                    if (!isIpv4(group)) return false
                    groupCount += 2
                }
                group.length <= IPV6_MAX_GROUP_DIGITS && group.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' } ->
                    groupCount++
                else -> return false
            }
        }
        return if (doubleColon == -1) groupCount == IPV6_GROUPS else groupCount < IPV6_GROUPS
    }

    private fun isHostname(host: String): Boolean {
        val name = host.removeSuffix(".")
        if (name.isEmpty()) return false
        return name.split('.').all { label ->
            label.isNotEmpty() && label.length <= MAX_LABEL_LENGTH &&
                !label.startsWith('-') && !label.endsWith('-') &&
                // Letters (including IDN unicode letters), digits, hyphen and underscore (common in LANs).
                label.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        }
    }

    /**
     * True for loopback, RFC 1918, link-local, CGNAT (often VPNs like Tailscale), IPv6 ULA and mDNS
     * names. Used to decide whether plaintext protocols are acceptable without extra confirmation.
     */
    fun isLocalNetworkAddress(host: String): Boolean {
        val h = host.trim().removeSurrounding("[", "]").lowercase()
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        if (isIpv4(h)) {
            val o = h.split('.').map(String::toInt)
            return o[0] == 10 || o[0] == 127 ||
                (o[0] == 172 && o[1] in 16..31) ||
                (o[0] == 192 && o[1] == 168) ||
                (o[0] == 169 && o[1] == 254) ||
                (o[0] == 100 && o[1] in 64..127)
        }
        if (isIpv6(h)) {
            val a = h.substringBefore('%')
            return a == "::1" || a.startsWith("fe8") || a.startsWith("fe9") || a.startsWith("fea") ||
                a.startsWith("feb") || a.startsWith("fc") || a.startsWith("fd")
        }
        // Single-label names ("nas", "raspberrypi") only resolve on local networks.
        return !h.contains('.')
    }
}
