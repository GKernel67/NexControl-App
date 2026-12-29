package com.nexcontrol.core.logging

import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class LogEntry(
    val timestamp: Instant,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val throwableSummary: String?,
)

/** Destination for log entries (in-memory ring buffer, logcat in debug builds, …). */
fun interface LogSink {
    fun write(entry: LogEntry)
}

/**
 * Application logger. Every message is redacted before it reaches any sink, and stack traces are reduced
 * to exception type + redacted message so library internals cannot leak secrets either.
 *
 * Messages are lambdas so that disabled levels cost nothing.
 */
object NexLog {
    private val sinks = CopyOnWriteArrayList<LogSink>()

    @Volatile
    var minimumLevel: LogLevel = LogLevel.INFO

    @Volatile
    var clock: () -> Instant = Instant::now

    fun addSink(sink: LogSink) {
        sinks += sink
    }

    fun removeSink(sink: LogSink) {
        sinks -= sink
    }

    fun d(tag: String, message: () -> String) = log(LogLevel.DEBUG, tag, null, message)
    fun i(tag: String, message: () -> String) = log(LogLevel.INFO, tag, null, message)
    fun w(tag: String, throwable: Throwable? = null, message: () -> String) = log(LogLevel.WARN, tag, throwable, message)
    fun e(tag: String, throwable: Throwable? = null, message: () -> String) = log(LogLevel.ERROR, tag, throwable, message)

    fun log(level: LogLevel, tag: String, throwable: Throwable?, message: () -> String) {
        if (level < minimumLevel || sinks.isEmpty()) return
        val entry = LogEntry(
            timestamp = clock(),
            level = level,
            tag = tag,
            message = Redactor.redact(message()),
            throwableSummary = throwable?.let(::summarize),
        )
        sinks.forEach { it.write(entry) }
    }

    private fun summarize(t: Throwable): String {
        val parts = generateSequence(t) { it.cause }.take(MAX_CAUSES).map { cause ->
            cause.javaClass.simpleName + (cause.message?.let { ": " + Redactor.redact(it).take(MAX_MESSAGE) } ?: "")
        }
        return parts.joinToString(" ← ")
    }

    private const val MAX_CAUSES = 5
    private const val MAX_MESSAGE = 240
}

/** Fixed-capacity in-memory buffer backing the diagnostics screen. Nothing is written to disk. */
class RingBufferSink(private val capacity: Int = DEFAULT_CAPACITY) : LogSink {
    private val buffer = ArrayDeque<LogEntry>(capacity)

    @Synchronized
    override fun write(entry: LogEntry) {
        if (buffer.size == capacity) buffer.removeFirst()
        buffer.addLast(entry)
    }

    @Synchronized
    fun snapshot(): List<LogEntry> = buffer.toList()

    @Synchronized
    fun clear() = buffer.clear()

    companion object { const val DEFAULT_CAPACITY = 1_000 }
}
