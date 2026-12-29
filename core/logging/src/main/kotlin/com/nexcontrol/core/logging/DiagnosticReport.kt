package com.nexcontrol.core.logging

import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Builds a plain-text troubleshooting report the user can review and share. Everything goes through the
 * [Redactor] (with addresses masked by default) and contains no connection names or credentials.
 */
class DiagnosticReport(
    private val environment: Map<String, String>,
    private val moduleStatus: Map<String, String>,
    private val entries: List<LogEntry>,
    private val generatedAt: Instant,
    private val maskAddresses: Boolean,
) {
    fun render(): String = buildString {
        appendLine("NexControl diagnostic report")
        appendLine("Generated: ${DateTimeFormatter.ISO_INSTANT.format(generatedAt)}")
        appendLine("Addresses masked: $maskAddresses")
        appendLine()
        appendLine("## Environment")
        environment.toSortedMap().forEach { (k, v) -> appendLine("$k: ${clean(v)}") }
        appendLine()
        appendLine("## Modules")
        moduleStatus.toSortedMap().forEach { (k, v) -> appendLine("$k: ${clean(v)}") }
        appendLine()
        appendLine("## Recent log (${entries.size} entries)")
        entries.forEach { e ->
            append(DateTimeFormatter.ISO_INSTANT.format(e.timestamp)).append(' ')
            append(e.level.name.first()).append('/').append(e.tag).append(": ").append(clean(e.message))
            e.throwableSummary?.let { append(" [").append(clean(it)).append(']') }
            appendLine()
        }
    }

    private fun clean(text: String) = Redactor.redact(text, maskAddresses)
}
