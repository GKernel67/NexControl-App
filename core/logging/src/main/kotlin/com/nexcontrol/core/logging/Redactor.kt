package com.nexcontrol.core.logging

/**
 * Removes secrets from free text before it is stored or shown. This is a safety net: code is expected
 * to never pass secrets to the logger in the first place (secrets travel as `Secret`, whose toString is
 * masked), but third-party exception messages can contain connection strings, URLs or headers.
 */
object Redactor {
    const val MASK = "‹redacted›"
    const val ADDRESS_MASK = "‹address›"

    private val rules: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        // PEM blocks: private keys, certificates with keys, OpenSSH keys.
        Regex("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z0-9 ]*PRIVATE KEY-----|$)") to { _ -> MASK },
        // Authorization headers and bearer tokens.
        Regex("(?i)(authorization\\s*[:=]\\s*)(bearer|basic|digest)?\\s*[^\\s,;]+") to { m -> m.groupValues[1] + MASK },
        Regex("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]{8,}") to { _ -> "Bearer $MASK" },
        // key=value / key: value pairs whose key looks secret.
        Regex(
            "(?i)\\b(pass(word|wd|phrase)?|pwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|" +
                "client[_-]?secret|auth|session[_-]?id|cookie)(\"?\\s*[:=]\\s*\"?)([^\\s\"&;,]+)",
        ) to { m -> m.groupValues[1] + m.groupValues[3] + MASK },
        // user:password@host in URLs (jdbc:, mqtt://, http://).
        Regex("(?i)([a-z][a-z0-9+.-]*://)([^/\\s:@]+):([^@\\s/]+)@") to { m -> m.groupValues[1] + m.groupValues[2] + ":" + MASK + "@" },
        // SQL: PASSWORD 'literal' / IDENTIFIED BY 'literal'.
        Regex("(?i)(password|identified\\s+by)\\s+('[^']*'|\"[^\"]*\")") to { m -> m.groupValues[1] + " '" + MASK + "'" },
        // JWTs.
        Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}") to { _ -> MASK },
    )

    private val ipv4 = Regex("\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b")
    private val ipv6 = Regex("\\b(?:[0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{0,4}\\b|::1\\b")
    private val email = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    fun redact(text: String, maskAddresses: Boolean = false): String {
        var result = text
        for ((regex, replacement) in rules) {
            result = regex.replace(result, replacement)
        }
        if (maskAddresses) {
            result = email.replace(result, ADDRESS_MASK)
            result = ipv4.replace(result, ADDRESS_MASK)
            result = ipv6.replace(result, ADDRESS_MASK)
        }
        return result
    }
}
