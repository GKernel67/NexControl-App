package com.nexcontrol.protocol.terminal.suggest

enum class SuggestionKind { COMMAND, SUBCOMMAND, OPTION, ARGUMENT, HISTORY }

/**
 * A completion for the current input. [insertText] is what must be typed after the current input
 * (the remote shell already has the characters typed so far).
 */
data class Suggestion(
    val display: String,
    val insertText: String,
    val description: String,
    val kind: SuggestionKind,
)

/**
 * Rule-based command completion: built-in command knowledge, the user's own history, and arguments
 * previously used with the same command (e.g. service names after `systemctl restart`). This is not
 * AI completion and never sends input anywhere; it runs locally.
 */
class SuggestionEngine(
    private val catalog: List<CommandSpec> = CommandCatalog.commands,
    private val maxResults: Int = DEFAULT_MAX_RESULTS,
) {
    private val history = ArrayDeque<String>()

    /** Seeds/extends history (most recent last). */
    @Synchronized
    fun addHistory(commands: Iterable<String>) = commands.forEach(::recordCommand)

    @Synchronized
    fun recordCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        history.remove(trimmed)
        history.addLast(trimmed)
        while (history.size > MAX_HISTORY) history.removeFirst()
    }

    @Synchronized
    fun suggest(input: String): List<Suggestion> {
        if (input.isBlank() || input.endsWith("\n")) return emptyList()
        val results = LinkedHashMap<String, Suggestion>()

        // 1. Whole-line history matches: most specific, shown first.
        history.asReversed().asSequence()
            .filter { it.length > input.length && it.startsWith(input) }
            .take(HISTORY_RESULTS)
            .forEach { line -> results[line] = Suggestion(line, line.substring(input.length), "History", SuggestionKind.HISTORY) }

        // 2. Structural completion of the current token.
        val segment = currentSegment(input)
        val tokens = tokenize(segment)
        val endsWithSpace = segment.isNotEmpty() && segment.last().isWhitespace()
        val current = if (endsWithSpace) "" else tokens.lastOrNull().orEmpty()
        val previous = if (endsWithSpace) tokens else tokens.dropLast(1)
        val words = previous.dropWhile { it == "sudo" || it.startsWith("-") && previous.firstOrNull() == "sudo" }

        if (words.isEmpty()) {
            if (current.isNotEmpty()) {
                catalog.filter { it.name.startsWith(current) && it.name != current }
                    .sortedBy { it.name.length }
                    .forEach { add(results, current, it.name, it.description, SuggestionKind.COMMAND) }
            }
        } else {
            val spec = resolve(words)
            if (spec != null) {
                if (current.startsWith("-") || (current.isEmpty() && spec.subcommands.isEmpty())) {
                    spec.options.filter { it.flag.startsWith(current) && it.flag != current && it.flag !in words }
                        .forEach { add(results, current, it.flag, it.description, SuggestionKind.OPTION) }
                }
                if (!current.startsWith("-")) {
                    spec.subcommands.filter { it.name.startsWith(current) && it.name != current }
                        .forEach { add(results, current, it.name, it.description, SuggestionKind.SUBCOMMAND) }
                }
            }
            if (!current.startsWith("-")) {
                learnedArguments(words).filter { it.startsWith(current) && it != current }
                    .forEach { add(results, current, it, "Used before", SuggestionKind.ARGUMENT) }
            }
        }
        return results.values.take(maxResults)
    }

    private fun add(into: MutableMap<String, Suggestion>, current: String, full: String, description: String, kind: SuggestionKind) {
        val key = "$kind:$full"
        if (key !in into) into[key] = Suggestion(full, full.substring(current.length) + " ", description, kind)
    }

    /** Walks subcommands as far as the typed words allow, skipping options and their arguments. */
    private fun resolve(words: List<String>): CommandSpec? {
        var spec = catalog.firstOrNull { it.name == words.first() } ?: return null
        for (word in words.drop(1)) {
            if (word.startsWith("-")) continue
            spec = spec.subcommands.firstOrNull { it.name == word } ?: return spec
        }
        return spec
    }

    /** Arguments that followed the same command path in history, most recent first. */
    private fun learnedArguments(words: List<String>): List<String> {
        val prefix = words.filterNot { it.startsWith("-") }
        if (prefix.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (line in history.asReversed()) {
            val tokens = tokenize(currentSegment(line)).dropWhile { it == "sudo" }.filterNot { it.startsWith("-") }
            if (tokens.size > prefix.size && tokens.subList(0, prefix.size) == prefix) {
                val candidate = tokens[prefix.size]
                if (catalog.none { it.name == candidate } && resolve(prefix)?.subcommands?.none { it.name == candidate } != false) {
                    seen += candidate
                }
            }
            if (seen.size >= LEARNED_RESULTS) break
        }
        return seen.toList()
    }

    /** The part after the last pipe/separator: `cat x | gr` completes `gr` as a command. */
    private fun currentSegment(input: String): String {
        var index = -1
        var quote: Char? = null
        input.forEachIndexed { i, c ->
            when {
                quote != null -> if (c == quote) quote = null
                c == '\'' || c == '"' -> quote = c
                c == '|' || c == ';' || c == '&' || c == '(' -> index = i
            }
        }
        return input.substring(index + 1).trimStart()
    }

    private fun tokenize(segment: String): List<String> = segment.trim().split(WHITESPACE).filter(String::isNotEmpty)

    private companion object {
        const val DEFAULT_MAX_RESULTS = 8
        const val HISTORY_RESULTS = 3
        const val LEARNED_RESULTS = 5
        const val MAX_HISTORY = 1_000
        val WHITESPACE = Regex("\\s+")
    }
}

/**
 * Tracks what the user has typed on the current command line from local key events. The remote shell
 * owns the real line (it may change it via history recall or tab completion), so once an editing key
 * the tracker cannot model is pressed, it reports [isReliable] = false until the next Enter.
 */
class InputLineTracker {
    private val buffer = StringBuilder()

    var isReliable = true
        private set

    val text: String get() = buffer.toString()

    fun typed(text: String) {
        if (text.contains('\r') || text.contains('\n')) {
            reset()
            return
        }
        buffer.append(text)
    }

    fun backspace() {
        if (buffer.isNotEmpty()) buffer.deleteCharAt(buffer.length - 1)
    }

    /** Arrow keys, Tab, Ctrl+R, … : the shell may now show a different line than we know. */
    fun unknownEdit() {
        isReliable = false
    }

    /** Enter, Ctrl+C, Ctrl+U, … */
    fun reset() {
        buffer.clear()
        isReliable = true
    }

    /** Returns the submitted line (on Enter) for history, then resets. */
    fun submit(): String? {
        val line = if (isReliable) buffer.toString().trim().takeIf(String::isNotEmpty) else null
        reset()
        return line
    }
}
