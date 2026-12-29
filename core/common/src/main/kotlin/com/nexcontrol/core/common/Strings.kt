package com.nexcontrol.core.common

/** Case-insensitive fuzzy match used by global search: all query words must appear somewhere. */
fun matchesQuery(query: String, vararg fields: String?): Boolean {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (words.isEmpty()) return true
    val haystack = fields.filterNotNull().joinToString(" ").lowercase()
    return words.all(haystack::contains)
}
